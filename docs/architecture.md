# Architecture

The API handles authorization, validation, auditing, scheduling and outbox publication. Workers are separate JVM processes. PostgreSQL owns the state transitions, while Kafka transports versioned execution events. Redis holds short-lived authentication rate counters. Prometheus polls Actuator and Grafana reads Prometheus. The console uses the same authorization and data APIs that are available to programmatic clients.

```mermaid
sequenceDiagram
    participant Client
    participant API
    participant DB as PostgreSQL
    participant Kafka
    participant Worker
    Client->>API: Submit task with optional idempotency key
    API->>DB: Insert task and audit record
    API-->>Client: 202 with status URL
    API->>DB: Lock due rows and insert outbox events
    API->>Kafka: Publish events using the task ID as key
    Kafka-->>API: Acknowledge publication
    API->>DB: Mark the outbox event published
    Kafka->>Worker: Deliver execution event
    Worker->>DB: Claim task and insert attempt
    Worker->>Worker: Run approved handler in bounded pool
    Worker->>DB: Persist outcome and optional artifact
    Client->>API: Read state and attempts
```
