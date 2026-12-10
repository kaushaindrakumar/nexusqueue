package com.kaushaindra.nexusqueue.shared;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.assertj.core.api.Assertions.*;

class TaskHandlersTest {
    private final ObjectMapper json = new ObjectMapper();

    @Test void hashesUtf8Content() throws Exception {
        var output = TaskHandlers.execute("CHECKSUM", json.readTree("""
            {"content":"abc"}
            """), 1, false);
        assertThat((Map<?, ?>) output.result()).hasSize(2);
        assertThat(json.valueToTree(output.result()).path("sha256").asText())
                .isEqualTo("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
    }

    @Test void processesQuotedCsvAndMissingValues() throws Exception {
        var input = json.createObjectNode().put("csv", "\"Los Angeles, CA\",2\nSeattle,4\nPortland,");
        var result = json.valueToTree(TaskHandlers.execute("CSV", input, 1, false).result());
        assertThat(result.path("rows").asInt()).isEqualTo(3);
        assertThat(result.path("columns").asInt()).isEqualTo(2);
        assertThat(result.path("missing").asInt()).isEqualTo(1);
        assertThat(result.path("numeric").path("2").path("mean").asInt()).isEqualTo(3);
    }

    @Test void createsDownloadableJson() throws Exception {
        var input = json.readTree("""
            {"data":[{"total":42}]}
            """);
        var bytes = TaskHandlers.execute("REPORT", input, 1, false).artifact();
        assertThat(json.readTree(new String(bytes, StandardCharsets.UTF_8))).isEqualTo(input.get("data"));
    }

    @Test void rejectsUnknownHandlerAndUnboundedPayload() {
        assertThatIllegalArgumentException().isThrownBy(() -> TaskHandlers.validate("SHELL", json.createObjectNode(), false));
        assertThatIllegalArgumentException().isThrownBy(() ->
                TaskHandlers.validate("CHECKSUM", json.createObjectNode().put("content", "a".repeat(65536)), false));
    }

    @Test void requiresDevelopmentModeAndTracksCycleAttempts() throws Exception {
        var input = json.createObjectNode().put("failures", 2);
        assertThatIllegalArgumentException().isThrownBy(() -> TaskHandlers.validate("DEMO_FAILURE", input, false));
        assertThatThrownBy(() -> TaskHandlers.execute("DEMO_FAILURE", input, 2, true))
                .isInstanceOf(TaskHandlers.TransientFailure.class);
        assertThat(TaskHandlers.execute("DEMO_FAILURE", input, 3, true).result()).isEqualTo(Map.of("attempt", 3));
    }

    @Test void capsExponentialBackoff() {
        assertThat(java.util.stream.IntStream.rangeClosed(1, 7).map(ExecutionStore::retrySeconds).toArray())
                .containsExactly(5, 15, 45, 135, 300, 300, 300);
    }
}
