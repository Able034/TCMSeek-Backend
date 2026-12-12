begin;

create table if not exists ai_research_conversation (
    id uuid primary key,
    user_id varchar(64) not null,
    title varchar(200) not null,
    agent_alias text not null,
    comai_conversation_id text unique,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now()
);

create index if not exists idx_ai_research_conversation_user_time
    on ai_research_conversation (user_id, updated_at desc, id desc);

create table if not exists ai_research_run (
    id uuid primary key,
    conversation_id uuid not null references ai_research_conversation (id),
    request_id uuid not null,
    request_hash char(64) not null,
    comai_run_id text unique,
    state text not null check (state in (
        'submitting', 'queued', 'in_progress', 'waiting_approval',
        'completed', 'cancelled', 'failed', 'incomplete'
    )),
    last_event_id bigint not null default 0,
    reply text not null default '',
    activity jsonb not null default '[]',
    artifacts jsonb not null default '[]',
    error text,
    next_attempt_at timestamptz,
    failure_count integer not null default 0,
    lease_id uuid,
    lease_until timestamptz,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now(),
    unique (conversation_id, request_id)
);

alter table ai_research_run
    add column if not exists token_usage jsonb,
    add column if not exists duration_ms bigint;

create unique index if not exists idx_ai_research_run_active
    on ai_research_run (conversation_id)
    where state in ('submitting', 'queued', 'in_progress', 'waiting_approval');

create index if not exists idx_ai_research_run_due
    on ai_research_run (next_attempt_at)
    where next_attempt_at is not null;

create index if not exists idx_ai_research_run_conversation_time
    on ai_research_run (conversation_id, created_at, id);

create table if not exists ai_research_message (
    run_id uuid not null references ai_research_run (id),
    role text not null check (role in ('user', 'assistant')),
    content text not null,
    created_at timestamptz not null default now(),
    primary key (run_id, role)
);

create table if not exists ai_research_attachment (
    run_id uuid not null references ai_research_run (id),
    position smallint not null check (position between 1 and 4),
    name varchar(128) not null,
    size_bytes integer not null check (size_bytes between 0 and 2097152),
    comai_file_id text unique,
    pending_content bytea,
    primary key (run_id, position)
);

commit;
