package com.kaushaindra.nexusqueue.api;

import com.kaushaindra.nexusqueue.shared.ExecutionStore;
import org.apache.kafka.clients.admin.NewTopic;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaAdmin;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import java.util.concurrent.TimeUnit;

@SpringBootApplication(scanBasePackages = {"com.kaushaindra.nexusqueue.api", "com.kaushaindra.nexusqueue.shared"})
@EnableScheduling
@io.swagger.v3.oas.annotations.OpenAPIDefinition(
        info = @io.swagger.v3.oas.annotations.info.Info(title = "NexusQueue API", version = "1.0.0"),
        security = @io.swagger.v3.oas.annotations.security.SecurityRequirement(name = "bearerAuth"))
@io.swagger.v3.oas.annotations.security.SecurityScheme(name = "bearerAuth",
        type = io.swagger.v3.oas.annotations.enums.SecuritySchemeType.HTTP, scheme = "bearer", bearerFormat = "JWT")
public class ApiApplication {
    private final ExecutionStore store;
    private final KafkaTemplate<String, String> kafka;

    public ApiApplication(ExecutionStore store, KafkaTemplate<String, String> kafka) {
        this.store = store;
        this.kafka = kafka;
    }

    public static void main(String[] args) {
        SpringApplication.run(ApiApplication.class, args);
    }

    @Bean
    KafkaAdmin.NewTopics taskTopics(@Value("${nexus.partitions:3}") int partitions,
                                   @Value("${nexus.replication:1}") int replication) {
        NewTopic[] topics = java.util.stream.Stream.of("high", "normal", "low", "dead-letter")
                .map(priority -> TopicBuilder.name("nexusqueue.tasks." + priority)
                        .partitions(partitions).replicas(replication).build())
                .toArray(NewTopic[]::new);
        return new KafkaAdmin.NewTopics(topics);
    }

    @Scheduled(fixedDelayString = "${nexus.scheduler-delay:500}")
    void schedule() {
        store.recoverExpired();
        store.dispatchDue();
    }

    @Scheduled(fixedDelayString = "${nexus.publisher-delay:250}")
    void publish() {
        for (int index = 0; index < 32; index++) {
            if (!store.publishOne(event -> {
                try {
                    kafka.send(event.topic(), event.aggregateId().toString(), event.payload()).get(5, TimeUnit.SECONDS);
                    return true;
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    return false;
                } catch (java.util.concurrent.ExecutionException | java.util.concurrent.TimeoutException exception) {
                    LoggerFactory.getLogger(ApiApplication.class).warn("Outbox publication deferred. eventId={}", event.id());
                    return false;
                }
            }) || Thread.currentThread().isInterrupted()) break;
        }
    }
}
