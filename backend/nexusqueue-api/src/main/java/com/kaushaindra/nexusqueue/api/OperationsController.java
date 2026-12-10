package com.kaushaindra.nexusqueue.api;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.*;

@RestController
@RequestMapping("/api/v1")
class OperationsController {
    enum Role { ADMIN, DEVELOPER, VIEWER }
    record RoleChange(@jakarta.validation.constraints.NotNull Role role) {}

    private static final String WORKERS = """
        SELECT w.*, CASE WHEN w.last_heartbeat_at < now() - ? * interval '1 second' THEN 'OFFLINE'
            WHEN count(a.id) FILTER (WHERE a.status = 'RUNNING') >= w.concurrency THEN 'BUSY'
            ELSE 'ONLINE' END AS status,
            count(a.id) FILTER (WHERE a.status = 'RUNNING') AS active_tasks,
            count(a.id) FILTER (WHERE a.status = 'COMPLETED') AS completed_tasks,
            count(a.id) FILTER (WHERE a.status IN ('FAILED','TIMED_OUT','ABANDONED')) AS failed_tasks
        FROM workers w LEFT JOIN task_attempts a ON a.worker_id = w.id
        """;

    private final JdbcClient db;
    private final int staleSeconds;

    OperationsController(JdbcClient db, MeterRegistry metrics,
                         @Value("${nexus.worker-stale-seconds:20}") int staleSeconds) {
        this.db = db;
        if (staleSeconds < 10) throw new IllegalArgumentException("Worker heartbeat threshold must be at least 10 seconds");
        this.staleSeconds = staleSeconds;
        Gauge.builder("nexus.queue.backlog", db, client -> client.sql("""
            SELECT count(*) FROM tasks WHERE status IN ('PENDING','QUEUED','RETRYING') AND next_attempt_at <= now()
            """).query(Long.class).single()).register(metrics);
        Gauge.builder("nexus.workers.active", db, client -> activeWorkers()).register(metrics);
    }

    @Bean ApplicationRunner bootstrap(PasswordEncoder encoder,
            @Value("${nexus.admin-email}") String email, @Value("${nexus.admin-password}") String password) {
        return args -> {
            if (email.isBlank() && password.isBlank()) return;
            if (email.isBlank() || password.length() < 12 || password.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 72) {
                throw new IllegalArgumentException("Configure both bootstrap administrator email and a 12–72 byte password");
            }
            db.sql("""
                INSERT INTO users (id, name, email, password_hash, role)
                VALUES (?, 'NexusQueue Administrator', ?, ?, 'ADMIN') ON CONFLICT (email) DO NOTHING
                """).params(UUID.randomUUID(), email.strip().toLowerCase(Locale.ROOT), encoder.encode(password)).update();
        };
    }

    @GetMapping("/dashboard/summary")
    Object summary(Authentication actor, @RequestParam(defaultValue = "24") int hours) {
        range(hours);
        var data = new LinkedHashMap<>(db.sql("""
            SELECT count(*) AS total, count(*) FILTER (WHERE status = 'COMPLETED') AS completed,
              count(*) FILTER (WHERE status IN ('PENDING','SCHEDULED','QUEUED')) AS pending,
              count(*) FILTER (WHERE status = 'RUNNING') AS running,
              count(*) FILTER (WHERE status IN ('FAILED','DEAD_LETTERED')) AS failed,
              count(*) FILTER (WHERE status = 'RETRYING') AS retrying,
              count(*) FILTER (WHERE status = 'CANCELLED') AS cancelled
            FROM tasks WHERE (owner_id = ? OR ?) AND created_at >= now() - ? * interval '1 hour'
            """).params(TaskController.owner(actor), TaskController.admin(actor), hours).query().singleRow());
        data.put("active_workers", activeWorkers());
        data.put("average_duration_ms", db.sql("""
            SELECT COALESCE(avg(a.duration_ms), 0) FROM task_attempts a JOIN tasks t ON t.id = a.task_id
            WHERE (t.owner_id = ? OR ?) AND a.completed_at >= now() - ? * interval '1 hour'
            """).params(TaskController.owner(actor), TaskController.admin(actor), hours)
                .query(java.math.BigDecimal.class).single());
        return data;
    }

    @GetMapping("/dashboard/throughput")
    Object throughput(Authentication actor, @RequestParam(defaultValue = "24") int hours) {
        range(hours);
        return db.sql("""
            WITH counts AS (
                SELECT date_trunc('hour', completed_at) AS hour,
                    count(*) FILTER (WHERE status = 'COMPLETED') AS completed,
                    count(*) FILTER (WHERE status IN ('FAILED','DEAD_LETTERED')) AS failed
                FROM tasks WHERE (owner_id = ? OR ?) AND completed_at >= date_trunc('hour', now()) - (? - 1) * interval '1 hour'
                GROUP BY 1
            )
            SELECT series.hour, COALESCE(counts.completed, 0) AS completed, COALESCE(counts.failed, 0) AS failed
            FROM generate_series(date_trunc('hour', now()) - (? - 1) * interval '1 hour',
                date_trunc('hour', now()), interval '1 hour') AS series(hour)
            LEFT JOIN counts USING (hour) ORDER BY series.hour
            """).params(TaskController.owner(actor), TaskController.admin(actor), hours, hours).query().listOfRows();
    }

    @GetMapping("/dashboard/failures")
    Object failures(Authentication actor, @RequestParam(defaultValue = "24") int hours) {
        range(hours);
        return db.sql("""
            SELECT task_type, count(*) AS count FROM tasks WHERE (owner_id = ? OR ?)
              AND status IN ('FAILED','DEAD_LETTERED') AND completed_at >= now() - ? * interval '1 hour'
            GROUP BY task_type ORDER BY count DESC
            """).params(TaskController.owner(actor), TaskController.admin(actor), hours).query().listOfRows();
    }

    private static void range(int hours) {
        if (hours < 1 || hours > 168) throw new IllegalArgumentException("Hours must be between 1 and 168");
    }

    private long activeWorkers() {
        return db.sql("SELECT count(*) FROM workers WHERE last_heartbeat_at >= now() - ? * interval '1 second'").param(staleSeconds)
                .query(Long.class).single();
    }

    @GetMapping("/workers")
    Object workers() {
        return db.sql(WORKERS + " GROUP BY w.id ORDER BY w.last_heartbeat_at DESC LIMIT 100").param(staleSeconds).query().listOfRows();
    }

    @GetMapping("/workers/{id}")
    Object worker(@PathVariable UUID id) {
        var rows = db.sql(WORKERS + " WHERE w.id = ? GROUP BY w.id").params(staleSeconds, id).query().listOfRows();
        if (rows.isEmpty()) throw TaskController.missing();
        return rows.getFirst();
    }

    @GetMapping("/admin/users")
    Object users(@RequestParam(defaultValue = "0") int page) {
        return db.sql("SELECT id, name, email, role, enabled, created_at FROM users ORDER BY created_at DESC, id LIMIT 50 OFFSET ?")
                .param(offset(page)).query().listOfRows();
    }

    @GetMapping("/admin/audit-logs")
    Object logs(@RequestParam(defaultValue = "0") int page) {
        return db.sql("SELECT id, actor_id, action, resource_type, resource_id, created_at FROM audit_logs ORDER BY created_at DESC, id LIMIT 50 OFFSET ?")
                .param(offset(page)).query().listOfRows();
    }

    private static long offset(int page) {
        if (page < 0 || page > 100000) throw new IllegalArgumentException("Invalid page");
        return page * 50L;
    }

    @PatchMapping("/admin/users/{id}/role")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    void role(@PathVariable UUID id, @jakarta.validation.Valid @RequestBody RoleChange body, Authentication actor) {
        UUID admin = TaskController.owner(actor);
        if (id.equals(admin)) throw TaskController.conflict("Administrators cannot change their own role");
        // Lock actor and target in a consistent order and recheck the actor after any concurrent change.
        var locked = db.sql("SELECT id FROM users WHERE id IN (?, ?) ORDER BY id FOR UPDATE")
                .params(admin, id).query(UUID.class).list();
        if (!locked.contains(id)) throw TaskController.missing();
        boolean authorized = db.sql("SELECT EXISTS (SELECT 1 FROM users WHERE id = ? AND enabled AND role = 'ADMIN')")
                .param(admin).query(Boolean.class).single();
        if (!authorized) throw new org.springframework.web.server.ResponseStatusException(HttpStatus.FORBIDDEN, "Administrator access required");
        if (db.sql("UPDATE users SET role = ?, updated_at = now() WHERE id = ?")
                .params(body.role().name(), id).update() == 0) throw TaskController.missing();
        db.sql("""
            INSERT INTO audit_logs (id, actor_id, action, resource_type, resource_id, metadata)
            VALUES (?, ?, 'CHANGE_ROLE', 'USER', ?, jsonb_build_object('role', CAST(? AS text)))
            """).params(UUID.randomUUID(), admin, id, body.role().name()).update();
    }
}
