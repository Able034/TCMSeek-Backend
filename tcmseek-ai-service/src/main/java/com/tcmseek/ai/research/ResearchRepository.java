package com.tcmseek.ai.research;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.UUID;

import static com.tcmseek.ai.research.ResearchModels.*;
import static org.springframework.http.HttpStatus.CONFLICT;
import static org.springframework.http.HttpStatus.NOT_FOUND;

@Repository
class ResearchRepository {

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    ResearchRepository(JdbcTemplate jdbcTemplate, ObjectMapper json) {
        this.jdbc = jdbcTemplate;
        this.json = json;
    }

    ConversationPage list(String owner, int offset, int limit) {
        var rows = jdbc.query("""
                select id, title, agent_alias, updated_at
                from ai_research_conversation
                where user_id = ?
                order by updated_at desc, id desc
                limit ? offset ?
                """, (rs, row) -> conversation(rs), owner, limit + 1, offset);
        return new ConversationPage(rows.subList(0, Math.min(limit, rows.size())), rows.size() > limit);
    }

    History history(String owner, UUID id, int offset, int limit) {
        Conversation conversation = jdbc.query("""
                select id, title, agent_alias, updated_at from ai_research_conversation
                where id = ? and user_id = ?
                """, (rs, row) -> conversation(rs), id, owner).stream()
                .findFirst().orElseThrow(ResearchRepository::missing);
        var turns = jdbc.query("""
                select r.*, m.content as input, m.created_at as sent_at,
                    coalesce((select json_agg(json_build_object(
                        'name', a.name, 'position', a.position, 'sizeBytes', a.size_bytes
                    ) order by a.position) from ai_research_attachment a where a.run_id = r.id), '[]') as attachments
                from ai_research_run r
                join ai_research_message m on m.run_id = r.id and m.role = 'user'
                where r.conversation_id = ?
                order by r.created_at desc, r.id desc
                limit ? offset ?
                """, (rs, row) -> new Turn(rs.getString("input"), rs.getTimestamp("sent_at").toInstant(),
                decode(rs.getString("attachments"), new TypeReference<>() {}), run(rs)),
                id, limit + 1, offset);
        return new History(conversation, turns.subList(0, Math.min(limit, turns.size())), turns.size() > limit);
    }

    Run getRun(String owner, UUID id) {
        return jdbc.query("""
                select r.* from ai_research_run r
                join ai_research_conversation c on c.id = r.conversation_id
                where r.id = ? and c.user_id = ?
                """, (rs, row) -> run(rs), id, owner).stream()
                .findFirst().orElseThrow(ResearchRepository::missing);
    }

    @Transactional
    Run cancel(String owner, UUID id) {
        int updated = jdbc.update("""
                update ai_research_run r
                set state = 'cancelled', error = 'cancelled_by_user',
                    next_attempt_at = null, lease_id = null, lease_until = null,
                    updated_at = clock_timestamp(),
                    duration_ms = coalesce(duration_ms,
                        greatest(0, (extract(epoch from clock_timestamp() - r.created_at) * 1000)::bigint))
                from ai_research_conversation c
                where r.id = ? and c.id = r.conversation_id and c.user_id = ?
                  and r.state in ('submitting', 'queued', 'in_progress', 'waiting_approval')
                """, id, owner);
        return getRun(owner, id);
    }

    @Transactional
    public Turn submit(String owner, SubmitRequest request, List<Upload> uploads, String hash) {
        String title = request.input().strip().replaceAll("\\s+", " ");
        title = title.substring(0, title.offsetByCodePoints(0, Math.min(60, title.codePointCount(0, title.length()))));
        jdbc.update("""
                insert into ai_research_conversation (id, user_id, title, agent_alias)
                values (?, ?, ?, ?) on conflict (id) do nothing
                """, request.conversationId(), owner, title, request.agent());
        String agent = jdbc.query("""
                select agent_alias from ai_research_conversation where id = ? and user_id = ? for update
                """, (rs, row) -> rs.getString(1), request.conversationId(), owner).stream()
                .findFirst().orElseThrow(ResearchRepository::missing);
        if (!agent.equals(request.agent())) {
            throw new ResponseStatusException(CONFLICT, "该会话已绑定其他智能体，请开启新对话。");
        }
        var existing = jdbc.query("""
                select id, request_hash from ai_research_run where conversation_id = ? and request_id = ?
                """, (rs, row) -> new SavedRequest(rs.getObject("id", UUID.class), rs.getString("request_hash")),
                request.conversationId(), request.requestId()).stream().findFirst();
        UUID id;
        if (existing.isPresent()) {
            if (!hash.equals(existing.get().hash())) {
                throw new ResponseStatusException(CONFLICT, "该请求编号已用于不同的消息。");
            }
            id = existing.get().id();
        } else {
            Boolean busy = jdbc.queryForObject("""
                    select exists(select 1 from ai_research_run where conversation_id = ?
                        and next_attempt_at is not null)
                    """, Boolean.class, request.conversationId());
            if (Boolean.TRUE.equals(busy)) {
                throw new ResponseStatusException(CONFLICT, "本会话已有进行中的运行。");
            }
            id = UUID.randomUUID();
            jdbc.update("""
                    insert into ai_research_run (id, conversation_id, request_id, request_hash, state, next_attempt_at)
                    values (?, ?, ?, ?, 'submitting', now())
                    """, id, request.conversationId(), request.requestId(), hash);
            jdbc.update("insert into ai_research_message (run_id, role, content) values (?, 'user', ?)",
                    id, request.input());
            for (int index = 0; index < uploads.size(); index++) {
                Upload file = uploads.get(index);
                jdbc.update("""
                        insert into ai_research_attachment (run_id, position, name, size_bytes, pending_content)
                        values (?, ?, ?, ?, ?)
                        """, id, index + 1, file.name(), file.content().length, file.content());
            }
            jdbc.update("update ai_research_conversation set updated_at = now() where id = ?", request.conversationId());
        }
        List<Attachment> attachments = jdbc.query("""
                select position, name, size_bytes from ai_research_attachment where run_id = ? order by position
                """, (rs, row) -> new Attachment(rs.getInt(1), rs.getString(2), rs.getInt(3)), id);
        Run run = getRun(owner, id);
        var sentAt = jdbc.queryForObject("""
                select created_at from ai_research_message where run_id = ? and role = 'user'
                """, (rs, row) -> rs.getTimestamp(1).toInstant(), id);
        return new Turn(request.input(), sentAt, attachments, run);
    }

    @Transactional
    public Job claim() {
        UUID leaseId = UUID.randomUUID();
        var ids = jdbc.query("""
                with due as (
                    select id from ai_research_run
                    where next_attempt_at <= now() and (lease_until is null or lease_until <= now())
                    order by next_attempt_at, id
                    limit 1 for update skip locked
                )
                update ai_research_run r set lease_id = ?, lease_until = now() + interval '3 minutes'
                from due where r.id = due.id returning r.id
                """, (rs, row) -> rs.getObject(1, UUID.class), leaseId);
        if (ids.isEmpty()) {
            return null;
        }
        return jdbc.queryForObject("""
                select r.*, c.comai_conversation_id, c.agent_alias, m.content
                from ai_research_run r
                join ai_research_conversation c on c.id = r.conversation_id
                join ai_research_message m on m.run_id = r.id and m.role = 'user'
                where r.id = ?
                """, (rs, row) -> new Job(run(rs), leaseId, rs.getString("comai_run_id"),
                rs.getString("comai_conversation_id"), rs.getString("agent_alias"), rs.getString("content"),
                rs.getLong("last_event_id"), rs.getInt("failure_count")), ids.get(0));
    }

    void bindConversation(Job job, String remoteId) {
        requireLease(jdbc.update("""
                update ai_research_conversation c set comai_conversation_id = ?
                from ai_research_run r
                where c.id = r.conversation_id and r.id = ? and r.lease_id = ?
                """, remoteId, job.run().id(), job.leaseId()));
    }

    List<PendingAttachment> pendingAttachments(UUID id) {
        return jdbc.query("""
                select position, name, comai_file_id, pending_content
                from ai_research_attachment where run_id = ? order by position
                """, (rs, row) -> new PendingAttachment(rs.getInt(1), rs.getString(2),
                rs.getString(3), rs.getBytes(4)), id);
    }

    void bindAttachment(Job job, int position, String remoteId) {
        requireLease(jdbc.update("""
                update ai_research_attachment a set comai_file_id = ?, pending_content = null
                from ai_research_run r
                where r.id = a.run_id and r.id = ? and r.lease_id = ? and a.position = ?
                """, remoteId, job.run().id(), job.leaseId(), position));
    }

    void bindRun(Job job, String remoteId) {
        requireLease(jdbc.update("update ai_research_run set comai_run_id = ? where id = ? and lease_id = ?",
                remoteId, job.run().id(), job.leaseId()));
    }

    @Transactional
    public void save(Job job, Run snapshot, long cursor) {
        requireLease(jdbc.update("""
                update ai_research_run set state = ?, last_event_id = ?, reply = ?, activity = cast(? as jsonb),
                    artifacts = cast(? as jsonb), error = ?, token_usage = cast(? as jsonb), duration_ms = ?,
                    updated_at = clock_timestamp(),
                    next_attempt_at = case when ? then null else next_attempt_at end
                where id = ? and lease_id = ?
                """, snapshot.state(), cursor, snapshot.reply(), encode(snapshot.activity()),
                encode(snapshot.artifacts()), snapshot.error(), snapshot.usage() == null ? null : encode(snapshot.usage()),
                snapshot.durationMs(), isTerminal(snapshot.state()), snapshot.id(), job.leaseId()));
        if (isTerminal(snapshot.state())) {
            if (!snapshot.reply().isBlank()) {
                jdbc.update("""
                        insert into ai_research_message (run_id, role, content) values (?, 'assistant', ?)
                        on conflict (run_id, role) do nothing
                        """, snapshot.id(), snapshot.reply());
            }
            jdbc.update("update ai_research_attachment set pending_content = null where run_id = ?", snapshot.id());
        }
    }

    void release(Job job, int nextSeconds, int failureCount) {
        jdbc.update("""
                update ai_research_run set lease_id = null, lease_until = null, failure_count = ?,
                   next_attempt_at = case when next_attempt_at is not null
                       then now() + make_interval(secs => ?) else null end
                where id = ? and lease_id = ?
                """, failureCount, nextSeconds, job.run().id(), job.leaseId());
    }

    private Conversation conversation(ResultSet rs) throws SQLException {
        return new Conversation(rs.getObject("id", UUID.class), rs.getString("agent_alias"),
                rs.getString("title"), rs.getTimestamp("updated_at").toInstant());
    }

    private Run run(ResultSet rs) throws SQLException {
        String usage = rs.getString("token_usage");
        return new Run(rs.getObject("id", UUID.class), rs.getObject("conversation_id", UUID.class),
                rs.getString("state"), rs.getString("reply"), decode(rs.getString("activity"), new TypeReference<>() {}),
                decode(rs.getString("artifacts"), new TypeReference<>() {}),
                rs.getString("error"), rs.getTimestamp("created_at").toInstant(),
                rs.getTimestamp("updated_at").toInstant(),
                usage == null ? null : decode(usage, new TypeReference<>() {}),
                rs.getObject("duration_ms", Long.class));
    }

    private <T> T decode(String value, TypeReference<T> type) {
        try {
            return json.readValue(value, type);
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("Cannot read research data", error);
        }
    }

    private String encode(Object value) {
        try {
            return json.writeValueAsString(value);
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("Cannot write research data", error);
        }
    }

    private void requireLease(int updated) {
        if (updated != 1) {
            throw new IllegalStateException("Research run lease expired");
        }
    }

    private static ResponseStatusException missing() {
        return new ResponseStatusException(NOT_FOUND, "科研会话或运行不存在。");
    }

    private record SavedRequest(UUID id, String hash) {}
}
