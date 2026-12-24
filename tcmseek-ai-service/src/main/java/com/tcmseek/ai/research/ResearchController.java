package com.tcmseek.ai.research;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.ContentDisposition;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static com.tcmseek.ai.research.ResearchModels.*;
import static org.springframework.http.HttpStatus.*;

@RestController
@RequestMapping("/ai/research")
public class ResearchController {

    private static final String USER_HEADER = "X-User-Id";
    private static final long STREAM_UPDATE_INTERVAL_MS = 200;
    private static final long STREAM_HEARTBEAT_MS = 12_000;
    private final ResearchRepository repository;
    private final ComAiClient client;
    private final ScheduledExecutorService streamExecutor;
    private final ObjectMapper json;

    ResearchController(ResearchRepository repository, ComAiClient client,
                       @Qualifier("researchStreamExecutor") ScheduledExecutorService streamExecutor,
                       ObjectMapper json) {
        this.repository = repository;
        this.client = client;
        this.streamExecutor = streamExecutor;
        this.json = json;
    }

    @GetMapping("/agents")
    public List<Agent> agents(@RequestHeader(value = USER_HEADER, required = false) String userId) {
        owner(userId);
        return publishedAgents();
    }

    @GetMapping("/conversations")
    public ConversationPage conversations(@RequestHeader(value = USER_HEADER, required = false) String userId,
                                          @RequestParam(defaultValue = "0") int offset) {
        return repository.list(owner(userId), Math.max(0, offset), 30);
    }

    @GetMapping("/conversations/{id}")
    public HistoryView history(@RequestHeader(value = USER_HEADER, required = false) String userId,
                               @PathVariable UUID id, @RequestParam(defaultValue = "0") int offset) {
        History result = repository.history(owner(userId), id, Math.max(0, offset), 30);
        return new HistoryView(result.conversation(), result.turns().stream().map(TurnView::from).toList(),
                result.hasMore());
    }

    @PostMapping("/runs")
    public ResponseEntity<TurnView> submit(@RequestHeader(value = USER_HEADER, required = false) String userId,
                                           @Valid @RequestBody SubmitRequest request) throws IOException {
        String owner = owner(userId);
        if (publishedAgents().stream().noneMatch(agent -> agent.id().equals(request.agent()))) {
            throw new ResponseStatusException(BAD_REQUEST, "该科研智能体当前不可用，请重新选择。");
        }
        List<Upload> files = new ArrayList<>();
        long totalBytes = 0;
        for (FileInput input : request.files() == null ? List.<FileInput>of() : request.files()) {
            byte[] content;
            try {
                content = Base64.getDecoder().decode(input.contentBase64());
            } catch (IllegalArgumentException invalid) {
                throw new ResponseStatusException(BAD_REQUEST, "附件编码无效。");
            }
            if (content.length > MAX_FILE_BYTES) {
                throw new ResponseStatusException(PAYLOAD_TOO_LARGE, "单个附件最多 20 MiB。");
            }
            totalBytes += content.length;
            if (totalBytes > MAX_TOTAL_FILE_BYTES) {
                throw new ResponseStatusException(PAYLOAD_TOO_LARGE, "每轮附件总量最多 80 MiB。");
            }
            files.add(new Upload(input.name(), content));
        }
        Turn turn = repository.submit(owner, request, files, requestHash(request));
        return ResponseEntity.accepted().body(TurnView.from(turn));
    }

    private List<Agent> publishedAgents() {
        if (!client.configured()) {
            throw new ResponseStatusException(SERVICE_UNAVAILABLE, "科研模式尚未配置 ComAI 服务。");
        }
        try {
            return client.listAgents();
        } catch (IOException error) {
            throw new ResponseStatusException(BAD_GATEWAY, "暂时无法获取 ComAI 的智能体列表，请稍后重试。", error);
        }
    }

    @GetMapping("/runs/{id}")
    public RunView run(@RequestHeader(value = USER_HEADER, required = false) String userId, @PathVariable UUID id) {
        return RunView.from(repository.getRun(owner(userId), id));
    }

    @PostMapping("/runs/{id}/cancel")
    public RunView cancel(@RequestHeader(value = USER_HEADER, required = false) String userId,
                          @PathVariable UUID id) {
        return RunView.from(repository.cancel(owner(userId), id));
    }

    @GetMapping(value = "/runs/{id}/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public ResponseEntity<SseEmitter> events(@RequestHeader(value = USER_HEADER, required = false) String userId,
                                             @PathVariable UUID id) throws IOException {
        String owner = owner(userId);
        Run initial = repository.getRun(owner, id);
        SseEmitter emitter = new SseEmitter(45_000L);
        emitter.send(SseEmitter.event().name("run").data(RunView.from(initial)));
        if (isTerminal(initial.state())) {
            emitter.complete();
        } else {
            followRun(owner, id, initial, emitter);
        }
        return ResponseEntity.ok().header("Cache-Control", "no-store")
                .header("X-Accel-Buffering", "no").body(emitter);
    }

    private void followRun(String owner, UUID id, Run initial, SseEmitter emitter) {
        AtomicBoolean closed = new AtomicBoolean();
        AtomicReference<ScheduledFuture<?>> task = new AtomicReference<>();
        Runnable stop = () -> {
            closed.set(true);
            ScheduledFuture<?> future = task.get();
            if (future != null) {
                future.cancel(false);
            }
        };
        emitter.onCompletion(stop);
        emitter.onTimeout(() -> {
            stop.run();
            emitter.complete();
        });
        emitter.onError(error -> stop.run());
        task.set(streamExecutor.scheduleWithFixedDelay(new Runnable() {
            private Run last = initial;
            private long lastSent = System.nanoTime();

            @Override
            public void run() {
                if (closed.get()) {
                    return;
                }
                try {
                    Run latest = repository.getRun(owner, id);
                    if (!latest.equals(last)) {
                        emitter.send(SseEmitter.event().name("run").data(RunView.from(latest)));
                        last = latest;
                        lastSent = System.nanoTime();
                    } else if (System.nanoTime() - lastSent >= TimeUnit.MILLISECONDS.toNanos(STREAM_HEARTBEAT_MS)) {
                        emitter.send(SseEmitter.event().comment("keep-alive"));
                        lastSent = System.nanoTime();
                    }
                    if (isTerminal(latest.state())) {
                        stop.run();
                        emitter.complete();
                    }
                } catch (IOException | RuntimeException error) {
                    stop.run();
                    emitter.complete();
                }
            }
        }, STREAM_UPDATE_INTERVAL_MS, STREAM_UPDATE_INTERVAL_MS, TimeUnit.MILLISECONDS));
        if (closed.get()) {
            stop.run();
        }
    }

    @GetMapping("/runs/{id}/artifacts/{index}")
    public ResponseEntity<byte[]> artifact(@RequestHeader(value = USER_HEADER, required = false) String userId,
                                           @PathVariable UUID id, @PathVariable int index) {
        Run run = repository.getRun(owner(userId), id);
        if (index < 0 || index >= run.artifacts().size()) {
            throw new ResponseStatusException(NOT_FOUND, "科研产物不存在。");
        }
        Artifact artifact = run.artifacts().get(index);
        try {
            String name = artifact.name().replaceAll("[\\p{Cntrl}/\\\\]", "_");
            return ResponseEntity.ok().contentType(MediaType.APPLICATION_OCTET_STREAM)
                    .header("Content-Disposition", ContentDisposition.attachment()
                            .filename(name, StandardCharsets.UTF_8).build().toString())
                    .body(client.download(artifact.fileId()));
        } catch (IOException error) {
            throw new ResponseStatusException(BAD_GATEWAY, "暂时无法下载科研产物。");
        }
    }

    private String requestHash(SubmitRequest request) throws IOException {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json.writeValueAsBytes(request)));
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException(error);
        }
    }

    private String owner(String userId) {
        if (userId == null || userId.isBlank() || userId.length() > 64 || "anonymous".equals(userId)) {
            throw new ResponseStatusException(UNAUTHORIZED, "请先登录。");
        }
        return userId;
    }

    record HistoryView(Conversation conversation, List<TurnView> turns, boolean hasMore) {}

    record TurnView(String input, java.time.Instant createdAt, List<Attachment> attachments, RunView run) {
        static TurnView from(Turn turn) {
            return new TurnView(turn.input(), turn.createdAt(), turn.attachments(), RunView.from(turn.run()));
        }
    }

    record RunView(UUID id, UUID conversationId, String state, String reply, List<Activity> activity,
                   List<String> artifacts, String error, Instant createdAt, Instant updatedAt,
                   TokenUsage usage, Long durationMs) {
        static RunView from(Run run) {
            return new RunView(run.id(), run.conversationId(), run.state(), run.reply(), run.activity(),
                    run.artifacts().stream().map(Artifact::name).toList(), run.error(), run.createdAt(), run.updatedAt(),
                    run.usage(), run.durationMs());
        }
    }
}
