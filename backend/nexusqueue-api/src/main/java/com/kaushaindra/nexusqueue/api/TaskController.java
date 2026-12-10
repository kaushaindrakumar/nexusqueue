package com.kaushaindra.nexusqueue.api;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import com.kaushaindra.nexusqueue.shared.TaskHandlers;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.net.URI;
import java.time.*;
import java.util.*;

@RestController
@RequestMapping("/api/v1")
class TaskController {
    enum Priority { HIGH, NORMAL, LOW }
    enum State { PENDING, SCHEDULED, QUEUED, RUNNING, RETRYING, COMPLETED, FAILED, CANCELLED, DEAD_LETTERED }

    @com.fasterxml.jackson.annotation.JsonPropertyOrder({"name", "type", "payload", "priority", "scheduledAt", "maxAttempts", "timeoutSeconds"})
    record Submission(@NotBlank @Size(max = 150) String name, @NotBlank @Size(max = 32) String type,
                      @NotNull JsonNode payload, @NotNull Priority priority,
                      @com.fasterxml.jackson.annotation.JsonFormat(shape = com.fasterxml.jackson.annotation.JsonFormat.Shape.STRING) Instant scheduledAt,
                      @Min(1) @Max(10) int maxAttempts, @Min(1) @Max(300) int timeoutSeconds) {}
    record Receipt(UUID id, String status, String statusUrl) {}
    record Existing(UUID id, String status, String requestHash) {}
    record Artifact(String filename, String contentType, byte[] content) {}

    private static final String TASK_COLUMNS = """
        id, owner_id, name, task_type, priority, status, scheduled_at, next_attempt_at,
        attempt_count, max_attempts, timeout_seconds, replay_count, created_at, updated_at,
        started_at, completed_at, correlation_id, error_message
        """;

    private final JdbcClient db;
    private final ObjectMapper json;
    private final MeterRegistry metrics;
    private final boolean demo;

    TaskController(JdbcClient db, ObjectMapper json, MeterRegistry metrics,
                   @Value("${nexus.demo-enabled:false}") boolean demo) {
        this.db = db;
        this.json = json;
        this.metrics = metrics;
        this.demo = demo;
    }

    @PostMapping("/tasks")
    @Transactional
    ResponseEntity<Receipt> submit(@Valid @RequestBody Submission task, Authentication actor,
            @RequestHeader(value = "Idempotency-Key", required = false) String key, HttpServletRequest request)
            throws tools.jackson.core.JacksonException {
        TaskHandlers.validate(task.type(), task.payload(), demo);
        if (key != null && (key.isBlank() || key.length() > 128)) throw new IllegalArgumentException("Invalid idempotency key");
        UUID owner = owner(actor);
        String hash = TaskHandlers.digest(json.writeValueAsString(task));
        if (key != null) {
            var previous = db.sql("SELECT id, status, request_hash FROM tasks WHERE owner_id = ? AND idempotency_key = ?")
                    .params(owner, key).query(Existing.class).optional();
            if (previous.isPresent()) return fromExisting(previous.get(), hash);
        }
        Instant now = Instant.now();
        Instant scheduled = task.scheduledAt() == null ? now : task.scheduledAt();
        if (scheduled.isBefore(now.minusSeconds(60)) || scheduled.isAfter(now.plus(Duration.ofDays(365)))) {
            throw new IllegalArgumentException("Schedule must be within the next year");
        }
        UUID id = UUID.randomUUID();
        String status = scheduled.isAfter(now) ? "SCHEDULED" : "PENDING";
        var at = scheduled.atOffset(ZoneOffset.UTC);
        int inserted = db.sql("""
            INSERT INTO tasks (id, owner_id, name, task_type, payload, priority, status, scheduled_at,
                next_attempt_at, max_attempts, timeout_seconds, idempotency_key, request_hash, correlation_id)
            VALUES (?, ?, ?, ?, CAST(? AS jsonb), ?, ?, ?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT (owner_id, idempotency_key) DO NOTHING
            """).params(id, owner, task.name().strip(), task.type(), task.payload().toString(), task.priority().name(),
                status, at, at, task.maxAttempts(), task.timeoutSeconds(), key, hash, request.getAttribute("correlationId")).update();
        if (inserted == 0) {
            var existing = db.sql("SELECT id, status, request_hash FROM tasks WHERE owner_id = ? AND idempotency_key = ?")
                    .params(owner, key).query(Existing.class).single();
            return fromExisting(existing, hash);
        }
        audit(owner, "SUBMIT", id);
        metrics.counter("nexus.tasks.submitted").increment();
        return receipt(id, status);
    }

    private static ResponseEntity<Receipt> fromExisting(Existing existing, String hash) {
        if (!existing.requestHash().equals(hash)) throw conflict("Idempotency key already used for a different submission");
        return receipt(existing.id(), existing.status());
    }

    private static ResponseEntity<Receipt> receipt(UUID id, String status) {
        String url = "/api/v1/tasks/" + id;
        return ResponseEntity.accepted().location(URI.create(url)).body(new Receipt(id, status, url));
    }

    @GetMapping("/tasks")
    Object list(Authentication actor, @RequestParam(required = false) State status,
                @RequestParam(required = false) Priority priority, @RequestParam(defaultValue = "") String type,
                @RequestParam(defaultValue = "") String search, @RequestParam(defaultValue = "false") boolean ascending,
                @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "25") int size) {
        if (page < 0 || page > 100000 || size < 1 || size > 100 || search.length() > 150 || type.length() > 32) {
            throw new IllegalArgumentException("Invalid listing parameters");
        }
        String filter = """
            FROM tasks WHERE (owner_id = ? OR ?) AND (CAST(? AS text) IS NULL OR status = ?)
                AND (CAST(? AS text) IS NULL OR priority = ?) AND (? = '' OR task_type = ?)
                AND (strpos(lower(name), lower(?)) > 0 OR strpos(id::text, ?) > 0)
            """;
        var values = Arrays.asList(owner(actor), admin(actor), status == null ? null : status.name(),
                status == null ? null : status.name(), priority == null ? null : priority.name(),
                priority == null ? null : priority.name(), type, type, search, search);
        var rows = db.sql("SELECT " + TASK_COLUMNS + filter + " ORDER BY created_at " +
                        (ascending ? "ASC" : "DESC") + ", id LIMIT " + size + " OFFSET " + ((long) page * size))
                .params(values).query().listOfRows();
        var total = db.sql("SELECT count(*) " + filter).params(values).query(Long.class).single();
        return Map.of("items", rows, "total", total, "page", page, "size", size);
    }

    @GetMapping("/tasks/{id}")
    Object detail(@PathVariable UUID id, Authentication actor) {
        return db.sql("SELECT " + TASK_COLUMNS + ", payload, result FROM tasks WHERE id = ? AND (owner_id = ? OR ?)")
                .params(id, owner(actor), admin(actor)).query((rs, index) -> {
                    var row = new org.springframework.jdbc.core.ColumnMapRowMapper().mapRow(rs, index);
                    for (String key : List.of("payload", "result")) {
                        if (row.get(key) != null) {
                            try { row.put(key, json.readTree(row.get(key).toString())); }
                            catch (tools.jackson.core.JacksonException exception) { throw new IllegalStateException(exception); }
                        }
                    }
                    return row;
                }).optional().orElseThrow(TaskController::missing);
    }

    @GetMapping("/tasks/{id}/attempts")
    Object attempts(@PathVariable UUID id, Authentication actor) {
        checkOwner(id, actor);
        return db.sql("SELECT * FROM task_attempts WHERE task_id = ? ORDER BY attempt_number")
                .param(id).query().listOfRows();
    }

    @GetMapping("/tasks/{id}/artifacts")
    Object artifacts(@PathVariable UUID id, Authentication actor) {
        checkOwner(id, actor);
        return db.sql("SELECT id, filename, content_type, size_bytes, created_at FROM task_artifacts WHERE task_id = ?")
                .param(id).query().listOfRows();
    }

    @GetMapping("/tasks/{id}/artifacts/{artifactId}")
    ResponseEntity<byte[]> download(@PathVariable UUID id, @PathVariable UUID artifactId, Authentication actor) {
        checkOwner(id, actor);
        var artifact = db.sql("SELECT filename, content_type, content FROM task_artifacts WHERE task_id = ? AND id = ?")
                .params(id, artifactId).query(Artifact.class).optional().orElseThrow(TaskController::missing);
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(artifact.contentType()))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(artifact.filename()).build().toString())
                .header("X-Content-Type-Options", "nosniff").body(artifact.content());
    }

    @PostMapping("/tasks/{id}/cancel")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    void cancel(@PathVariable UUID id, Authentication actor) {
        checkOwner(id, actor);
        int changed = db.sql("""
            UPDATE tasks SET status = 'CANCELLED', completed_at = now(), updated_at = now(), version = version + 1
            WHERE id = ? AND status IN ('PENDING','SCHEDULED','QUEUED','RETRYING')
            """).param(id).update();
        if (changed == 0) throw conflict("Task has started or is already terminal");
        audit(owner(actor), "CANCEL", id);
    }

    @PostMapping("/tasks/{id}/retry")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    void retry(@PathVariable UUID id, Authentication actor) {
        replayTask(id, actor, "FAILED");
    }

    @GetMapping("/dead-letter")
    Object deadLetters(Authentication actor, @RequestParam(defaultValue = "0") int page) {
        return list(actor, State.DEAD_LETTERED, null, "", "", false, page, 25);
    }

    @PostMapping("/dead-letter/{id}/replay")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    void replay(@PathVariable UUID id, Authentication actor) {
        replayTask(id, actor, "DEAD_LETTERED");
    }

    private void replayTask(UUID id, Authentication actor, String state) {
        checkOwner(id, actor);
        int changed = db.sql("""
            UPDATE tasks SET status = 'PENDING', next_attempt_at = now(), updated_at = now(),
                completed_at = NULL, cycle_attempts = 0, replay_count = replay_count + 1, version = version + 1
            WHERE id = ? AND status = ? AND replay_count < 3
            """).params(id, state).update();
        if (changed == 0) throw conflict("Task is ineligible for replay or has reached the replay limit");
        audit(owner(actor), "REPLAY", id);
    }

    private void checkOwner(UUID id, Authentication actor) {
        if (db.sql("SELECT id FROM tasks WHERE id = ? AND (owner_id = ? OR ?)")
                .params(id, owner(actor), admin(actor)).query(UUID.class).optional().isEmpty()) throw missing();
    }

    void audit(UUID actor, String action, UUID resource) {
        db.sql("INSERT INTO audit_logs (id, actor_id, action, resource_type, resource_id) VALUES (?, ?, ?, 'TASK', ?)")
                .params(UUID.randomUUID(), actor, action, resource).update();
    }

    static UUID owner(Authentication actor) { return UUID.fromString(actor.getName()); }
    static boolean admin(Authentication actor) {
        return actor.getAuthorities().stream().anyMatch(role -> role.getAuthority().equals("ROLE_ADMIN"));
    }
    static ResponseStatusException missing() { return new ResponseStatusException(HttpStatus.NOT_FOUND, "Resource not found"); }
    static ResponseStatusException conflict(String detail) { return new ResponseStatusException(HttpStatus.CONFLICT, detail); }
}
