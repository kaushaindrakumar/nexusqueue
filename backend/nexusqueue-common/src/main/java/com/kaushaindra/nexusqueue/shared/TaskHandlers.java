package com.kaushaindra.nexusqueue.shared;

import tools.jackson.databind.JsonNode;
import org.apache.commons.csv.CSVFormat;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.MathContext;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;

public final class TaskHandlers {
    private TaskHandlers() {}

    public record Output(Object result, byte[] artifact) {}
    public static class TransientFailure extends RuntimeException {
        public TransientFailure() { super("Development handler requested a retry"); }
    }

    public static void validate(String type, JsonNode payload, boolean demo) {
        if (payload == null || !payload.isObject() || payload.toString().getBytes(StandardCharsets.UTF_8).length > 65536) {
            throw new IllegalArgumentException("Payload must be a JSON object of at most 64 KiB");
        }
        switch (type) {
            case "CHECKSUM" -> requireText(payload, "content");
            case "CSV" -> requireText(payload, "csv");
            case "REPORT" -> {
                var data = payload.path("data");
                if (!data.isObject() && !data.isArray()) {
                    throw new IllegalArgumentException("Report data must be a JSON object or array");
                }
            }
            case "DEMO_FAILURE" -> {
                var count = payload.path("failures");
                var runMillis = payload.path("runMillis");
                if (!runMillis.isMissingNode() && (!runMillis.isIntegralNumber() || !runMillis.canConvertToInt()
                        || runMillis.asInt() < 0 || runMillis.asInt() > 3000)) {
                    throw new IllegalArgumentException("Development runtime must be between 0 and 3000 milliseconds");
                }
                if (!demo || !count.isIntegralNumber() || !count.canConvertToInt() || count.asInt() < 0 || count.asInt() > 10) {
                    throw new IllegalArgumentException("Development failure handler is unavailable or failures is outside 0–10");
                }
            }
            default -> throw new IllegalArgumentException("Unknown task type");
        }
    }

    private static void requireText(JsonNode payload, String field) {
        if (!payload.path(field).isTextual()) {
            throw new IllegalArgumentException("Expected a string for " + field);
        }
    }

    public static Output execute(String type, JsonNode payload, int cycleAttempt, boolean demo) throws IOException, InterruptedException {
        validate(type, payload, demo);
        long start = System.nanoTime();
        return switch (type) {
            case "CHECKSUM" -> new Output(Map.of("sha256", digest(payload.get("content").asText()),
                    "durationMs", (System.nanoTime() - start) / 1_000_000), null);
            case "CSV" -> new Output(summarize(payload.get("csv").asText()), null);
            case "REPORT" -> {
                byte[] artifact = payload.get("data").toPrettyString().getBytes(StandardCharsets.UTF_8);
                yield new Output(Map.of("filename", "report.json", "bytes", artifact.length), artifact);
            }
            case "DEMO_FAILURE" -> {
                Thread.sleep(payload.path("runMillis").asInt(0));
                if (cycleAttempt <= payload.get("failures").asInt()) throw new TransientFailure();
                yield new Output(Map.of("attempt", cycleAttempt), null);
            }
            default -> throw new IllegalArgumentException("Unknown task type");
        };
    }

    public static String digest(String input) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(input.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }

    private static Map<String, Object> summarize(String csv) throws IOException {
        try (var parser = CSVFormat.DEFAULT.parse(new java.io.StringReader(csv))) {
            var records = parser.getRecords();
            int columns = records.stream().mapToInt(row -> row.size()).max().orElse(0);
            if (columns > 256 || records.size() > 10000) throw new IllegalArgumentException("CSV exceeds 256 columns or 10,000 rows");
            long missing = 0;
            var summaries = new TreeMap<Integer, NumericSummary>();
            for (var row : records) {
                missing += columns - row.size();
                for (int i = 0; i < row.size(); i++) {
                    String value = row.get(i).strip();
                    if (value.isEmpty()) missing++;
                    else if (value.length() <= 64 && value.matches("[+-]?(?:[0-9]+(?:\\.[0-9]*)?|\\.[0-9]+)")) {
                        summaries.computeIfAbsent(i + 1, ignored -> new NumericSummary()).add(new BigDecimal(value));
                    }
                }
            }
            var numeric = new TreeMap<Integer, Object>();
            summaries.forEach((column, summary) -> numeric.put(column, summary.result()));
            return Map.of("rows", records.size(), "columns", columns, "missing", missing, "numeric", numeric);
        }
    }

    private static final class NumericSummary {
        private long count;
        private BigDecimal sum = BigDecimal.ZERO;
        private BigDecimal min;
        private BigDecimal max;

        void add(BigDecimal value) {
            min = count == 0 ? value : min.min(value);
            max = count == 0 ? value : max.max(value);
            count++;
            sum = sum.add(value);
        }

        Object result() {
            return Map.of("count", count, "min", min, "max", max,
                    "mean", sum.divide(BigDecimal.valueOf(count), MathContext.DECIMAL64));
        }
    }
}
