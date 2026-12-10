package com.kaushaindra.nexusqueue.shared;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.*;

@Component
public class ExecutionStore {
    public record Event(UUID eventId, UUID taskId, String eventType, int schemaVersion,
                        UUID correlationId, Instant timestamp, int attemptNumber) {
        public boolean canExecute() {
            return eventId != null && taskId != null && correlationId != null && timestamp != null
                    && schemaVersion == 1 && "EXECUTE".equals(eventType) && attemptNumber > 0;
        }
    }
    public record Outbox(UUID id, UUID aggregateId, String topic, String payload) {}
    public record Claim(UUID id, String taskType, String payload, int timeoutSeconds,
                        int attemptCount, int cycleAttempts) {}
    private record Dispatch(UUID id, String priority, UUID correlationId, int attemptCount) {}
    private record Running(UUID id, UUID leaseOwner, String priority, UUID correlationId,
                           int attemptCount, int cycleAttempts, int maxAttempts) {}

    private final JdbcClient db;
    private final ObjectMapper json;

    public ExecutionStore(JdbcClient db, ObjectMapper json) {
        this.db = db;
        this.json = json;
    }

    public String encode(Object value) {
        try {
            return json.writeValueAsString(value);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Could not encode task data", exception);
        }
    }

    public JsonNode decode(String value) throws JsonProcessingException {
        return json.readTree(value);
    }

    @Transactional
    public int dispatchDue() {
        var tasks = db.sql("""
            WITH due AS (
                SELECT id FROM tasks
                WHERE status IN ('PENDING','SCHEDULED','RETRYING') AND next_attempt_at <= now()
                ORDER BY next_attempt_at LIMIT 64 FOR UPDATE SKIP LOCKED
            )
            UPDATE tasks SET status = 'QUEUED', updated_at = now(), version = version + 1
            FROM due WHERE tasks.id = due.id
            RETURNING tasks.id, priority, correlation_id, attempt_count
            """).query(Dispatch.class).list();
        tasks.forEach(task -> outbox(task.id(), task.correlationId(), "EXECUTE", task.priority().toLowerCase(Locale.ROOT), task.attemptCount() + 1));
        return tasks.size();
    }

    private void outbox(UUID task, UUID correlation, String type, String topic, int attempt) {
        var event = new Event(UUID.randomUUID(), task, type, 1, correlation, Instant.now(), attempt);
        db.sql("""
            INSERT INTO outbox_events (id, aggregate_id, event_type, topic, payload)
            VALUES (?, ?, ?, ?, CAST(? AS jsonb))
            """).params(event.eventId(), task, type, "nexusqueue.tasks." + topic, encode(event)).update();
    }

    @Transactional
    public boolean publishOne(java.util.function.Predicate<Outbox> send) {
        var pending = db.sql("""
            SELECT id, aggregate_id, topic, payload::text AS payload FROM outbox_events
            WHERE status = 'PENDING' AND next_publish_at <= now()
            ORDER BY created_at LIMIT 1 FOR UPDATE SKIP LOCKED
            """).query(Outbox.class).optional();
        if (pending.isEmpty()) return false;
        var event = pending.get();
        if (send.test(event)) {
            db.sql("UPDATE outbox_events SET status = 'PUBLISHED', published_at = now() WHERE id = ?")
                    .param(event.id()).update();
        } else {
            db.sql("""
                UPDATE outbox_events SET attempt_count = attempt_count + 1,
                    next_publish_at = now() + LEAST(60, (1 << LEAST(attempt_count, 6))) * interval '1 second'
                WHERE id = ?
                """).param(event.id()).update();
        }
        return true;
    }

    @Transactional
    public Optional<Claim> claim(Event event, UUID worker) {
        var task = db.sql("""
            UPDATE tasks SET status = 'RUNNING', lease_owner = ?,
                lease_expires_at = now() + (timeout_seconds + 20) * interval '1 second',
                attempt_count = attempt_count + 1, cycle_attempts = cycle_attempts + 1,
                started_at = COALESCE(started_at, now()), updated_at = now(), version = version + 1
            WHERE id = ? AND status = 'QUEUED' AND attempt_count + 1 = ? AND correlation_id = ?
            RETURNING id, task_type, payload::text AS payload, timeout_seconds, attempt_count, cycle_attempts
            """).params(worker, event.taskId(), event.attemptNumber(), event.correlationId()).query(Claim.class).optional();
        task.ifPresent(claim -> db.sql("""
            INSERT INTO task_attempts (id, task_id, attempt_number, worker_id, status)
            VALUES (?, ?, ?, ?, 'RUNNING')
            """).params(UUID.randomUUID(), claim.id(), claim.attemptCount(), worker).update());
        return task;
    }

    @Transactional
    public String finish(Claim task, UUID worker, TaskHandlers.Output output, String error, String message, boolean retryable) {
        var current = db.sql("""
            SELECT id, lease_owner, priority, correlation_id, attempt_count, cycle_attempts, max_attempts
            FROM tasks WHERE id = ? AND status = 'RUNNING' AND lease_owner = ?
              AND attempt_count = ? AND lease_expires_at > now() FOR UPDATE
            """).params(task.id(), worker, task.attemptCount()).query(Running.class).optional();
        return current.map(running -> settle(running, output, error, message, retryable)).orElse("STALE");
    }

    @Transactional
    public int recoverExpired() {
        var expired = db.sql("""
            SELECT id, lease_owner, priority, correlation_id, attempt_count, cycle_attempts, max_attempts
            FROM tasks WHERE status = 'RUNNING' AND lease_expires_at <= now()
            ORDER BY lease_expires_at LIMIT 64 FOR UPDATE SKIP LOCKED
            """).query(Running.class).list();
        expired.forEach(task -> settle(task, null, "ABANDONED", "Worker execution lease expired", true));
        return expired.size();
    }

    static int retrySeconds(int attempt) {
        return (int) Math.min(300, 5 * Math.pow(3, attempt - 1));
    }

    private String settle(Running task, TaskHandlers.Output output, String error, String message, boolean retryable) {
        boolean completed = output != null;
        boolean retry = !completed && retryable && task.cycleAttempts() < task.maxAttempts();
        String state = completed ? "COMPLETED" : retry ? "RETRYING" : retryable ? "DEAD_LETTERED" : "FAILED";
        String attemptState = completed ? "COMPLETED" : switch (error) {
            case "ABANDONED", "TIMED_OUT" -> error;
            default -> "FAILED";
        };
        db.sql("""
            UPDATE task_attempts SET status = ?, completed_at = now(),
                duration_ms = (EXTRACT(EPOCH FROM now() - started_at) * 1000)::bigint,
                error_code = ?, error_message = ? WHERE task_id = ? AND attempt_number = ?
            """).params(attemptState, error, message, task.id(), task.attemptCount()).update();
        db.sql("""
            UPDATE tasks SET status = ?, result = CAST(? AS jsonb), error_message = ?,
                completed_at = CASE WHEN ? THEN NULL ELSE now() END,
                next_attempt_at = now() + ? * interval '1 second', updated_at = now(),
                lease_owner = NULL, lease_expires_at = NULL, version = version + 1 WHERE id = ?
            """).params(state, completed ? encode(output.result()) : null, message, retry,
                retry ? retrySeconds(task.cycleAttempts()) : 0, task.id()).update();
        if (completed && output.artifact() != null) {
            var bytes = output.artifact();
            db.sql("""
                INSERT INTO task_artifacts (id, task_id, filename, content_type, size_bytes, content)
                VALUES (?, ?, 'report.json', 'application/json', ?, ?)
                """).params(UUID.randomUUID(), task.id(), bytes.length, bytes).update();
        }
        if ("DEAD_LETTERED".equals(state)) {
            outbox(task.id(), task.correlationId(), "DEAD_LETTERED", "dead-letter", task.attemptCount());
        }
        return state;
    }
}
