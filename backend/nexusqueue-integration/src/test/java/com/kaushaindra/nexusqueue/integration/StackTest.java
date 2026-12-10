package com.kaushaindra.nexusqueue.integration;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import com.kaushaindra.nexusqueue.api.ApiApplication;

import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import org.junit.jupiter.api.*;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.test.EmbeddedKafkaKraftBroker;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.lifecycle.Startables;

import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

class StackTest {
    private static final String BASE = "/api/v1";
    private static final String PASSWORD = UUID.randomUUID().toString();
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private static ConfigurableApplicationContext api;
    private static Process worker;
    private static ProcessBuilder workerLauncher;
    private static EmbeddedPostgres nativeDb;
    private static EmbeddedKafkaKraftBroker nativeKafka;
    private static PostgreSQLContainer postgres;
    private static KafkaContainer kafka;
    private static GenericContainer<?> redis;
    private static String root;
    private static int apiMetricsPort;
    private static int workerMetricsPort;

    @BeforeAll static void start() throws Exception {
        String jdbc;
        String dbUser;
        String dbPassword;
        String broker;
        String redisHost;
        int redisPort;
        String nativeRedisPort = System.getenv("NEXUS_IT_REDIS_PORT");
        if (nativeRedisPort != null) {
            nativeDb = EmbeddedPostgres.start();
            nativeKafka = new EmbeddedKafkaKraftBroker(1, 3);
            nativeKafka.afterPropertiesSet();
            jdbc = nativeDb.getJdbcUrl("postgres", "postgres");
            dbUser = "postgres";
            dbPassword = "";
            broker = nativeKafka.getBrokersAsString();
            redisHost = "127.0.0.1";
            redisPort = Integer.parseInt(nativeRedisPort);
        } else {
            postgres = new PostgreSQLContainer("postgres:16.16-alpine");
            kafka = new KafkaContainer("apache/kafka:4.3.2");
            redis = new GenericContainer<>("redis:7.4.12-alpine").withExposedPorts(6379);
            Startables.deepStart(postgres, kafka, redis).join();
            jdbc = postgres.getJdbcUrl();
            dbUser = postgres.getUsername();
            dbPassword = postgres.getPassword();
            broker = kafka.getBootstrapServers();
            redisHost = redis.getHost();
            redisPort = redis.getMappedPort(6379);
        }
        String configuredPort = System.getenv().getOrDefault("NEXUS_IT_API_PORT", "0");
        Map<String, Object> common = new HashMap<>(Map.of(
                "spring.config.name", "nexus-integration", "spring.main.banner-mode", "off",
                "server.port", "0", "server.address", "127.0.0.1", "management.server.port", "0",
                "spring.datasource.url", jdbc, "spring.datasource.username", dbUser, "spring.datasource.password", dbPassword,
                "spring.kafka.bootstrap-servers", broker, "nexus.demo-enabled", "true"));
        common.put("spring.kafka.consumer.enable-auto-commit", "false");
        common.put("spring.kafka.consumer.auto-offset-reset", "earliest");
        common.put("spring.kafka.listener.ack-mode", "record");
        common.put("logging.level.org.apache.kafka", "WARN");
        common.put("logging.level.kafka", "WARN");

        apiMetricsPort = availablePort();
        do {
            workerMetricsPort = availablePort();
        } while (workerMetricsPort == apiMetricsPort);
        api = new SpringApplicationBuilder(ApiApplication.class).properties(common).run(
                "--server.port=" + configuredPort,
                "--management.server.port=" + apiMetricsPort,
                "--management.endpoints.web.exposure.include=health,prometheus",
                "--spring.mvc.problemdetails.enabled=true",
                "--spring.data.redis.host=" + redisHost,
                "--spring.data.redis.port=" + redisPort,
                "--nexus.jwt-secret=" + UUID.randomUUID(),
                "--nexus.admin-email=admin@example.invalid",
                "--nexus.admin-password=" + PASSWORD);
        int port = ((WebServerApplicationContext) api).getWebServer().getPort();
        root = "http://127.0.0.1:" + port + BASE;

        var javaBinary = java.nio.file.Path.of(System.getProperty("java.home"), "bin",
                System.getProperty("os.name").startsWith("Windows") ? "java.exe" : "java");
        var workerJar = java.nio.file.Path.of("..", "nexusqueue-worker", "target", "nexusqueue-worker-1.0.0-exec.jar");
        workerLauncher = new ProcessBuilder(javaBinary.toString(), "-jar", workerJar.toString(),
                "--server.port=0", "--management.server.port=" + workerMetricsPort, "--logging.level.org.apache.kafka=WARN",
                "--nexus.worker.group=integration-workers",
                "--spring.kafka.consumer.properties.session.timeout.ms=10000",
                "--spring.kafka.consumer.properties.heartbeat.interval.ms=2000").redirectErrorStream(true)
                .redirectOutput(ProcessBuilder.Redirect.appendTo(java.nio.file.Path.of("target", "worker-integration.log").toFile()));
        workerLauncher.environment().putAll(Map.of("NEXUS_DB_URL", jdbc, "NEXUS_DB_USER", dbUser,
                "NEXUS_DB_PASSWORD", dbPassword, "NEXUS_KAFKA", broker, "NEXUS_DEMO_ENABLED", "true"));
        worker = workerLauncher.start();
        await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> {
            assertThat(worker.isAlive()).isTrue();
            assertThat(api.getBean(JdbcClient.class).sql("SELECT count(*) FROM workers").query(Long.class).single()).isPositive();
        });
    }

    private static int availablePort() throws java.io.IOException {
        try (var socket = new java.net.ServerSocket(0, 1, java.net.InetAddress.getLoopbackAddress())) {
            return socket.getLocalPort();
        }
    }

    private static HttpResponse<String> get(String url) throws Exception {
        return HTTP.send(HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(5)).GET().build(),
                HttpResponse.BodyHandlers.ofString());
    }

    @AfterAll static void stop() throws Exception {
        if (worker != null && worker.isAlive()) {
            worker.destroy();
            if (!worker.waitFor(12, java.util.concurrent.TimeUnit.SECONDS)) worker.destroyForcibly();
        }
        if (api != null) api.close();
        if (nativeKafka != null) nativeKafka.destroy();
        if (nativeDb != null) nativeDb.close();
        if (redis != null) redis.close();
        if (kafka != null) kafka.close();
        if (postgres != null) postgres.close();
    }

    @Test void authenticatesSchedulesExecutesAndReplaysOverRealInfrastructure() throws Exception {
        var apiOrigin = root.substring(0, root.length() - BASE.length());
        var openApi = body(get(apiOrigin + "/v3/api-docs"), 200);
        assertThat(openApi.path("paths").has("/api/v1/tasks")).isTrue();
        assertThat(get(apiOrigin + "/swagger-ui/index.html").statusCode()).isEqualTo(200);
        for (int port : new int[]{apiMetricsPort, workerMetricsPort}) {
            await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> {
                var health = body(get("http://127.0.0.1:" + port + "/actuator/health"), 200);
                assertThat(health.path("status").asText()).isEqualTo("UP");
                var metrics = get("http://127.0.0.1:" + port + "/actuator/prometheus");
                assertThat(metrics.statusCode()).isEqualTo(200);
                assertThat(metrics.body()).contains("jvm_memory_used_bytes");
            });
        }
        var unauthorized = call("GET", "/tasks", "", null);
        assertThat(unauthorized.statusCode()).isEqualTo(401);
        assertThat(unauthorized.headers().firstValue("X-Correlation-ID")).isPresent();
        var first = user("first");
        var second = user("second");
        String firstToken = first.path("accessToken").asText();
        String otherToken = second.path("accessToken").asText();
        String userId = second.path("user").path("id").asText();
        assertThat(call("GET", "/workers", firstToken, null).statusCode()).isEqualTo(403);

        var admin = body(call("POST", "/auth/login", "", Map.of("email", "admin@example.invalid", "password", PASSWORD)), 200);
        String adminToken = admin.path("accessToken").asText();
        assertThat(body(call("GET", "/workers", adminToken, null), 200).get(0).path("status").asText()).isEqualTo("ONLINE");
        assertThat(call("PATCH", "/admin/users/" + userId + "/role", adminToken, Map.of("role", "VIEWER")).statusCode()).isEqualTo(204);
        assertThat(call("POST", "/tasks", otherToken, submission("CHECKSUM", Map.of("content", "abc"), 1)).statusCode()).isEqualTo(403);
        assertThat(call("POST", "/tasks", firstToken, submission("CHECKSUM", Map.of(), 1)).statusCode()).isEqualTo(400);

        var scheduled = new HashMap<>(submission("CHECKSUM", Map.of("content", "abc"), 1));
        scheduled.put("scheduledAt", java.time.Instant.now().plusSeconds(2).toString());
        var accepted = body(call("POST", "/tasks", firstToken, scheduled, "integration-task"), 202);
        String id = accepted.path("id").asText();
        assertThat(accepted.path("status").asText()).isEqualTo("SCHEDULED");
        String boot3Submission = """
                {"name":"CHECKSUM","type":"CHECKSUM","payload":{"content":"abc"},"priority":"NORMAL","scheduledAt":"%s","maxAttempts":1,"timeoutSeconds":10}
                """.strip().formatted(scheduled.get("scheduledAt"));
        assertThat(api.getBean(JdbcClient.class).sql("SELECT request_hash FROM tasks WHERE id = ?")
                .param(UUID.fromString(id)).query(String.class).single())
                .isEqualTo(com.kaushaindra.nexusqueue.shared.TaskHandlers.digest(boot3Submission));
        assertThat(body(call("POST", "/tasks", firstToken, scheduled, "integration-task"), 202).path("id").asText()).isEqualTo(id);
        assertThat(call("GET", "/tasks/" + id, otherToken, null).statusCode()).isEqualTo(404);

        awaitState(id, firstToken, "COMPLETED");
        var checksum = body(call("GET", "/tasks/" + id, firstToken, null), 200);
        assertThat(checksum.path("result").path("sha256").asText()).startsWith("ba7816bf");
        assertThat(body(call("GET", "/tasks/" + id + "/attempts", firstToken, null), 200).size()).isOne();

        var report = body(call("POST", "/tasks", firstToken, submission("REPORT", Map.of("data", Map.of("total", 42)), 1)), 202);
        String reportId = report.path("id").asText();
        awaitState(reportId, firstToken, "COMPLETED");
        String asset = body(call("GET", "/tasks/" + reportId + "/artifacts", firstToken, null), 200).get(0).path("id").asText();
        assertThat(body(call("GET", "/tasks/" + reportId + "/artifacts/" + asset, firstToken, null), 200).path("total").asInt()).isEqualTo(42);

        String retry = body(call("POST", "/tasks", firstToken, submission("DEMO_FAILURE", Map.of("failures", 1, "runMillis", 1200), 2)), 202).path("id").asText();
        awaitState(retry, firstToken, "RUNNING");
        awaitState(retry, firstToken, "RETRYING");
        awaitState(retry, firstToken, "COMPLETED");
        assertThat(body(call("GET", "/tasks/" + retry + "/attempts", firstToken, null), 200).size()).isEqualTo(2);

        String dead = body(call("POST", "/tasks", firstToken, submission("DEMO_FAILURE", Map.of("failures", 1), 1)), 202).path("id").asText();
        awaitState(dead, firstToken, "DEAD_LETTERED");
        assertThat(call("POST", "/dead-letter/" + dead + "/replay", firstToken, null).statusCode()).isEqualTo(204);
        awaitState(dead, firstToken, "DEAD_LETTERED");
        assertThat(body(call("GET", "/tasks/" + dead + "/attempts", firstToken, null), 200).size()).isEqualTo(2);
        assertThat(body(call("GET", "/dashboard/summary", firstToken, null), 200).path("completed").asInt()).isEqualTo(3);
        assertThat(body(call("GET", "/dashboard/throughput", firstToken, null), 200).size()).isEqualTo(24);

        var ledger = api.getBean(JdbcClient.class);
        String publishedEvent = ledger.sql("""
                SELECT payload::text FROM outbox_events WHERE aggregate_id = ? AND event_type = 'EXECUTE'
                """).param(UUID.fromString(id)).query(String.class).single();
        api.getBean(org.springframework.kafka.core.KafkaTemplate.class)
                .send("nexusqueue.tasks.normal", id, publishedEvent).get(10, java.util.concurrent.TimeUnit.SECONDS);
        await().during(Duration.ofSeconds(2)).atMost(Duration.ofSeconds(5)).untilAsserted(() ->
                assertThat(body(call("GET", "/tasks/" + id + "/attempts", firstToken, null), 200).size()).isOne());

        var interrupted = new HashMap<>(submission("DEMO_FAILURE", Map.of("failures", 0, "runMillis", 3000), 2));
        interrupted.put("timeoutSeconds", 4);
        String interruptedId = body(call("POST", "/tasks", firstToken, interrupted), 202).path("id").asText();
        awaitState(interruptedId, firstToken, "RUNNING");
        worker.destroyForcibly();
        assertThat(worker.waitFor(8, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
        worker = workerLauncher.start();
        awaitState(interruptedId, firstToken, "COMPLETED");
        var recovered = body(call("GET", "/tasks/" + interruptedId + "/attempts", firstToken, null), 200);
        assertThat(recovered.size()).isEqualTo(2);
        assertThat(recovered.get(0).path("status").asText()).isEqualTo("ABANDONED");
        assertThat(recovered.get(1).path("status").asText()).isEqualTo("COMPLETED");
        assertThat(ledger.sql("SELECT status FROM tasks WHERE id=?").param(UUID.fromString(id)).query(String.class).single()).isEqualTo("COMPLETED");

        if ("true".equals(System.getenv("NEXUS_IT_BROWSER"))) {
            runBrowserTests();
        }

        if ("true".equals(System.getenv("NEXUS_IT_BENCHMARK"))) {
            var project = java.nio.file.Path.of("..", "..").toAbsolutePath().normalize();
            var output = java.nio.file.Path.of("target", "benchmark.json").toAbsolutePath().normalize();
            var python = System.getenv().getOrDefault("NEXUS_BENCHMARK_PYTHON", "python");
            var benchmark = new ProcessBuilder(python, project.resolve("benchmarks/scripts/measure.py").toString(), "--url",
                    root.substring(0, root.length() - BASE.length()), "--count", "20", "--concurrency", "2")
                    .directory(project.toFile())
                    .redirectErrorStream(true)
                    .redirectOutput(output.toFile());
            benchmark.environment().put("NEXUS_TOKEN", firstToken);
            var process = benchmark.start();
            try {
                assertThat(process.waitFor(80, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
                assertThat(process.exitValue()).as(java.nio.file.Files.readString(output)).isZero();
            } finally {
                if (process.isAlive()) process.destroyForcibly();
            }
        }

        var cache = api.getBean(org.springframework.data.redis.core.StringRedisTemplate.class);
        cache.delete("nexusqueue:auth:register:" + com.kaushaindra.nexusqueue.shared.TaskHandlers.digest("127.0.0.1"));
        var rejected = Map.of("name", "Bounded", "email", "flood@example.invalid", "password", "界".repeat(30));
        for (int attempt = 0; attempt < 10; attempt++) {
            assertThat(call("POST", "/auth/register", "", rejected).statusCode()).isEqualTo(400);
        }
        assertThat(call("POST", "/auth/register", "", rejected).statusCode()).isEqualTo(429);
    }

    private static void runBrowserTests() throws Exception {
        var frontend = java.nio.file.Path.of("..", "..", "frontend").toAbsolutePath().normalize().toFile();
        boolean windows = System.getProperty("os.name").startsWith("Windows");
        var command = new ProcessBuilder(windows
                ? List.of("cmd.exe", "/d", "/c", "npm.cmd", "run", "test:e2e")
                : List.of("npm", "run", "test:e2e")).directory(frontend).redirectErrorStream(true);
        command.environment().put("NEXUS_E2E_ADMIN_PASSWORD", PASSWORD);
        var browserLog = java.nio.file.Path.of("target", "browser-integration.log");
        command.redirectOutput(browserLog.toFile());
        var process = command.start();
        try {
            assertThat(process.waitFor(180, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            assertThat(process.exitValue()).as(java.nio.file.Files.readString(browserLog)).isZero();
        } finally {
            if (process.isAlive()) process.destroyForcibly();
        }
    }

    private static JsonNode user(String name) throws Exception {
        return body(call("POST", "/auth/register", "", Map.of("name", name, "email", name + "@example.invalid", "password", PASSWORD)), 201);
    }

    private static Map<String, Object> submission(String type, Map<String, Object> payload, int maxAttempts) {
        return Map.of("name", type, "type", type, "payload", payload,
                "priority", "NORMAL", "maxAttempts", maxAttempts, "timeoutSeconds", 10);
    }

    private static void awaitState(String id, String token, String expected) {
        await().atMost(Duration.ofSeconds(50)).pollInterval(Duration.ofMillis(150)).untilAsserted(() ->
                assertThat(body(call("GET", "/tasks/" + id, token, null), 200).path("status").asText()).isEqualTo(expected));
    }

    private static JsonNode body(HttpResponse<String> response, int expected) throws Exception {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(expected);
        return JSON.readTree(response.body());
    }

    private static HttpResponse<String> call(String method, String path, String token, Object data) throws Exception {
        return call(method, path, token, data, null);
    }

    private static HttpResponse<String> call(String method, String path, String token, Object data, String key) throws Exception {
        var request = HttpRequest.newBuilder(URI.create(root + path)).timeout(Duration.ofSeconds(8));
        if (!token.isEmpty()) request.header("Authorization", "Bearer " + token);
        if (key != null) request.header("Idempotency-Key", key);
        if (data != null) request.header("Content-Type", "application/json");
        request.method(method, data == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(data)));
        return HTTP.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }
}
