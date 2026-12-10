package com.kaushaindra.nexusqueue.shared;

import tools.jackson.databind.ObjectMapper;
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.*;

class ExecutionStoreTest {
    private static EmbeddedPostgres postgres;
    private static JdbcClient db;
    private static ExecutionStore store;
    private static TransactionTemplate tx;
    private static final UUID OWNER = UUID.randomUUID();
    private static final UUID WORKER = UUID.randomUUID();

    @BeforeAll static void setup() throws Exception {
        postgres = EmbeddedPostgres.start();
        var source = postgres.getPostgresDatabase();
        Flyway.configure().dataSource(source).load().migrate();
        db = JdbcClient.create(source);
        tx = new TransactionTemplate(new DataSourceTransactionManager(source));
        store = new ExecutionStore(db, tools.jackson.databind.json.JsonMapper.builder().findAndAddModules().build());
        db.sql("INSERT INTO users (id, name, email, password_hash) VALUES (?, 'Test user', 'test@example.invalid', 'unused')")
                .param(OWNER).update();
        db.sql("INSERT INTO workers (id, instance_name, concurrency) VALUES (?, 'test', 2)").param(WORKER).update();
    }

    @AfterAll static void shutdown() throws Exception {
        if (postgres != null) postgres.close();
    }

    @Test void dispatchesOnlyDueTasksAndRollsBackOutboxWithStateChange() {
        var task = task(1, "now()");
        var delayed = task(1, "now() + interval '1 day'");
        assertThatThrownBy(() -> tx.executeWithoutResult(transaction -> {
            store.dispatchDue();
            throw new IllegalStateException("abort");
        })).isInstanceOf(IllegalStateException.class);
        assertThat(status(task.taskId())).isEqualTo("PENDING");
        assertThat(db.sql("SELECT count(*) FROM outbox_events WHERE aggregate_id=?").param(task.taskId()).query(Long.class).single()).isZero();
        tx.executeWithoutResult(transaction -> store.dispatchDue());
        assertThat(status(task.taskId())).isEqualTo("QUEUED");
        assertThat(status(delayed.taskId())).isEqualTo("PENDING");
        var published = new ArrayList<ExecutionStore.Outbox>();
        while (Boolean.TRUE.equals(tx.execute(transaction -> store.publishOne(event -> { published.add(event); return true; })))) {
            // Drain pending test events.
        }
        assertThat(published).anyMatch(event -> event.aggregateId().equals(task.taskId()) && event.topic().endsWith(".normal"));
    }

    @Test void claimsOnlyOnceUnderConcurrencyAndRejectsRedeliveryAfterCompletion() throws Exception {
        var task = task(2, "now()");
        tx.executeWithoutResult(transaction -> store.dispatchDue());
        try (var threads = Executors.newFixedThreadPool(2)) {
            var start = new CountDownLatch(1);
            Callable<Optional<ExecutionStore.Claim>> claim = () -> {
                start.await();
                return tx.execute(transaction -> store.claim(task, WORKER));
            };
            var first = threads.submit(claim);
            var second = threads.submit(claim);
            start.countDown();
            var claimed = java.util.stream.Stream.of(first.get(), second.get()).flatMap(Optional::stream).toList();
            assertThat(claimed).hasSize(1);
            var result = new TaskHandlers.Output(Map.of("ok", true), "{}".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            String finished = tx.execute(transaction -> store.finish(claimed.getFirst(), WORKER, result, null, null, false));
            assertThat(finished).isEqualTo("COMPLETED");
            Optional<ExecutionStore.Claim> duplicate = tx.execute(transaction -> store.claim(task, WORKER));
            assertThat(duplicate).isEmpty();
            assertThat(db.sql("SELECT count(*) FROM task_artifacts WHERE task_id=?").param(task.taskId()).query(Long.class).single()).isOne();
        }
    }

    @Test void recoversExpiredLeaseAndFencesStaleCompletion() {
        var event = task(2, "now()");
        tx.executeWithoutResult(transaction -> store.dispatchDue());
        var first = tx.execute(transaction -> store.claim(event, WORKER)).orElseThrow();
        db.sql("UPDATE tasks SET lease_expires_at = now() - interval '1 second' WHERE id=?").param(event.taskId()).update();
        tx.executeWithoutResult(transaction -> store.recoverExpired());
        assertThat(status(event.taskId())).isEqualTo("RETRYING");
        String stale = tx.execute(transaction -> store.finish(first, WORKER, new TaskHandlers.Output(Map.of(), null), null, null, false));
        assertThat(stale).isEqualTo("STALE");
        db.sql("UPDATE tasks SET next_attempt_at = now() WHERE id=?").param(event.taskId()).update();
        tx.executeWithoutResult(transaction -> store.dispatchDue());
        var second = new ExecutionStore.Event(UUID.randomUUID(), event.taskId(), "EXECUTE", 1, event.correlationId(), Instant.now(), 2);
        var claim = tx.execute(transaction -> store.claim(second, WORKER)).orElseThrow();
        String terminal = tx.execute(transaction -> store.finish(claim, WORKER, null, "TRANSIENT", "Test", true));
        assertThat(terminal).isEqualTo("DEAD_LETTERED");
        assertThat(db.sql("SELECT topic FROM outbox_events WHERE aggregate_id=? AND event_type='DEAD_LETTERED'")
                .param(event.taskId()).query(String.class).single()).endsWith(".dead-letter");
    }

    private static ExecutionStore.Event task(int maxAttempts, String schedule) {
        UUID id = UUID.randomUUID();
        UUID correlation = UUID.randomUUID();
        db.sql("""
            INSERT INTO tasks (id, owner_id, name, task_type, payload, priority, status, scheduled_at,
                next_attempt_at, max_attempts, timeout_seconds, request_hash, correlation_id)
            VALUES (?, ?, 'Task', 'CHECKSUM', '{"content":"test"}', 'NORMAL', 'PENDING', %s, %s, ?, 30, 'hash', ?)
            """.formatted(schedule, schedule)).params(id, OWNER, maxAttempts, correlation).update();
        return new ExecutionStore.Event(UUID.randomUUID(), id, "EXECUTE", 1, correlation, Instant.now(), 1);
    }

    private static String status(UUID id) {
        return db.sql("SELECT status FROM tasks WHERE id=?").param(id).query(String.class).single();
    }
}
