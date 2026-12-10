package com.kaushaindra.nexusqueue.worker;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kaushaindra.nexusqueue.shared.ExecutionStore;
import com.kaushaindra.nexusqueue.shared.TaskHandlers;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.UUID;
import java.util.concurrent.*;

@Component
class WorkerRuntime {
    private static final Logger LOG = LoggerFactory.getLogger(WorkerRuntime.class);
    private final UUID id = UUID.randomUUID();
    private final ExecutionStore store;
    private final JdbcClient db;
    private final ObjectMapper json;
    private final MeterRegistry metrics;
    private final ExecutorService handlers;
    private final boolean demo;
    private final int concurrency;

    WorkerRuntime(ExecutionStore store, JdbcClient db, ObjectMapper json, MeterRegistry metrics,
                  @Value("${nexus.worker.high}") int high, @Value("${nexus.worker.normal}") int normal,
                  @Value("${nexus.worker.low}") int low, @Value("${nexus.demo-enabled}") boolean demo) {
        this.store = store;
        this.db = db;
        this.json = json;
        this.metrics = metrics;
        this.demo = demo;
        if (high < 1 || normal < 1 || low < 1 || high > 32 || normal > 32 || low > 32) {
            throw new IllegalArgumentException("Worker concurrency per priority must be between 1 and 32");
        }
        concurrency = high + normal + low;
        handlers = new ThreadPoolExecutor(concurrency, concurrency, 0, TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(concurrency));
    }

    @PostConstruct
    void register() {
        db.sql("INSERT INTO workers (id, instance_name, concurrency) VALUES (?, ?, ?)")
                .params(id, System.getenv().getOrDefault("HOSTNAME", "local-worker"), concurrency).update();
    }

    @Scheduled(fixedDelay = 5000)
    void heartbeat() {
        db.sql("UPDATE workers SET last_heartbeat_at = now() WHERE id = ?").param(id).update();
    }

    @KafkaListener(topics = "nexusqueue.tasks.high", groupId = "${nexus.worker.group}", concurrency = "${nexus.worker.high}")
    void high(String payload) { consume(payload); }
    @KafkaListener(topics = "nexusqueue.tasks.normal", groupId = "${nexus.worker.group}", concurrency = "${nexus.worker.normal}")
    void normal(String payload) { consume(payload); }
    @KafkaListener(topics = "nexusqueue.tasks.low", groupId = "${nexus.worker.group}", concurrency = "${nexus.worker.low}")
    void low(String payload) { consume(payload); }

    private void consume(String payload) {
        ExecutionStore.Event event;
        try {
            event = json.readValue(payload, ExecutionStore.Event.class);
        } catch (JsonProcessingException exception) {
            LOG.warn("Discarded malformed execution event");
            return;
        }
        if (event == null || !event.canExecute()) {
            LOG.warn("Discarded invalid execution event");
            return;
        }
        try (var ignored = MDC.putCloseable("correlationId", event.correlationId().toString())) {
            store.claim(event, id).ifPresent(this::execute);
        }
    }

    private void execute(ExecutionStore.Claim task) {
        long start = System.nanoTime();
        TaskHandlers.Output output = null;
        String error = null;
        String message = null;
        boolean retryable = false;
        try {
            var input = store.decode(task.payload());
            Future<TaskHandlers.Output> work = handlers.submit(() ->
                    TaskHandlers.execute(task.taskType(), input, task.cycleAttempts(), demo));
            try {
                output = work.get(task.timeoutSeconds(), TimeUnit.SECONDS);
            } catch (TimeoutException exception) {
                work.cancel(true);
                error = "TIMED_OUT";
                message = "Execution exceeded the configured timeout";
                retryable = true;
            } catch (InterruptedException exception) {
                work.cancel(true);
                Thread.currentThread().interrupt();
                return;
            }
        } catch (ExecutionException exception) {
            Throwable cause = exception.getCause();
            retryable = cause instanceof TaskHandlers.TransientFailure;
            error = retryable ? "TRANSIENT" : "HANDLER_ERROR";
            message = retryable ? "Development handler requested a retry" :
                    cause instanceof IllegalArgumentException || cause instanceof IOException
                            ? "Handler rejected the task payload" : "Handler execution failed";
        } catch (JsonProcessingException exception) {
            error = "INVALID_PAYLOAD";
            message = "Stored task payload could not be parsed";
        } catch (RejectedExecutionException exception) {
            error = "WORKER_CAPACITY";
            message = "Worker handler pool was unavailable";
            retryable = true;
        }
        String status = store.finish(task, id, output, error, message, retryable);
        metrics.counter("nexus.tasks.execution", "status", status).increment();
        metrics.timer("nexus.tasks.duration", "status", status)
                .record(System.nanoTime() - start, TimeUnit.NANOSECONDS);
        LOG.info("Task attempt finished. taskId={} attempt={} status={}", task.id(), task.attemptCount(), status);
    }

    @PreDestroy
    void shutdown() {
        handlers.shutdownNow();
        db.sql("UPDATE workers SET last_heartbeat_at = now() - interval '1 day' WHERE id = ?").param(id).update();
    }
}
