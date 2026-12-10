CREATE TABLE users (
    id uuid PRIMARY KEY,
    name varchar(100) NOT NULL,
    email varchar(254) NOT NULL UNIQUE,
    password_hash text NOT NULL,
    role text NOT NULL DEFAULT 'DEVELOPER' CHECK (role IN ('ADMIN','DEVELOPER','VIEWER')),
    enabled boolean NOT NULL DEFAULT true,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now()
);
CREATE TABLE tasks (
    id uuid PRIMARY KEY,
    owner_id uuid NOT NULL REFERENCES users(id),
    name varchar(150) NOT NULL,
    task_type text NOT NULL,
    payload jsonb NOT NULL,
    priority text NOT NULL CHECK (priority IN ('HIGH','NORMAL','LOW')),
    status text NOT NULL CHECK (status IN ('PENDING','SCHEDULED','QUEUED','RUNNING','RETRYING','COMPLETED','FAILED','CANCELLED','DEAD_LETTERED')),
    scheduled_at timestamptz NOT NULL,
    next_attempt_at timestamptz NOT NULL,
    attempt_count integer NOT NULL DEFAULT 0,
    cycle_attempts integer NOT NULL DEFAULT 0,
    replay_count integer NOT NULL DEFAULT 0,
    max_attempts integer NOT NULL CHECK (max_attempts BETWEEN 1 AND 10),
    timeout_seconds integer NOT NULL CHECK (timeout_seconds BETWEEN 1 AND 300),
    idempotency_key varchar(128),
    request_hash text NOT NULL,
    correlation_id uuid NOT NULL,
    lease_owner uuid,
    lease_expires_at timestamptz,
    result jsonb,
    error_message text,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    started_at timestamptz,
    completed_at timestamptz,
    version bigint NOT NULL DEFAULT 0,
    UNIQUE (owner_id, idempotency_key)
);
CREATE INDEX tasks_owner_created_idx ON tasks(owner_id, created_at DESC, id);
CREATE INDEX tasks_due_idx ON tasks(next_attempt_at) WHERE status IN ('PENDING','SCHEDULED','RETRYING');
CREATE INDEX tasks_lease_idx ON tasks(lease_expires_at) WHERE status = 'RUNNING';
CREATE INDEX tasks_status_idx ON tasks(status);
CREATE TABLE workers (
    id uuid PRIMARY KEY,
    instance_name text NOT NULL,
    concurrency integer NOT NULL CHECK (concurrency > 0),
    registered_at timestamptz NOT NULL DEFAULT now(),
    last_heartbeat_at timestamptz NOT NULL DEFAULT now()
);
CREATE TABLE task_attempts (
    id uuid PRIMARY KEY,
    task_id uuid NOT NULL REFERENCES tasks(id),
    attempt_number integer NOT NULL,
    worker_id uuid NOT NULL REFERENCES workers(id),
    status text NOT NULL CHECK (status IN ('RUNNING','COMPLETED','FAILED','TIMED_OUT','ABANDONED')),
    started_at timestamptz NOT NULL DEFAULT now(),
    completed_at timestamptz,
    duration_ms bigint,
    error_code text,
    error_message text,
    UNIQUE (task_id, attempt_number)
);
CREATE INDEX attempts_worker_idx ON task_attempts(worker_id, status);
CREATE TABLE outbox_events (
    id uuid PRIMARY KEY,
    aggregate_id uuid NOT NULL REFERENCES tasks(id),
    event_type text NOT NULL,
    topic text NOT NULL,
    payload jsonb NOT NULL,
    status text NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING','PUBLISHED')),
    created_at timestamptz NOT NULL DEFAULT now(),
    published_at timestamptz,
    attempt_count integer NOT NULL DEFAULT 0,
    next_publish_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX outbox_pending_idx ON outbox_events(next_publish_at) WHERE status = 'PENDING';
CREATE TABLE audit_logs (
    id uuid PRIMARY KEY,
    actor_id uuid REFERENCES users(id),
    action text NOT NULL,
    resource_type text NOT NULL,
    resource_id uuid NOT NULL,
    metadata jsonb NOT NULL DEFAULT '{}',
    created_at timestamptz NOT NULL DEFAULT now()
);
CREATE TABLE task_artifacts (
    id uuid PRIMARY KEY,
    task_id uuid NOT NULL REFERENCES tasks(id),
    filename text NOT NULL,
    content_type text NOT NULL,
    size_bytes integer NOT NULL,
    content bytea NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX artifacts_task_idx ON task_artifacts(task_id);
