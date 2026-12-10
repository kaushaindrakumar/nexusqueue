# Reliability

```mermaid
stateDiagram-v2
    [*] --> PENDING
    [*] --> SCHEDULED
    PENDING --> QUEUED
    SCHEDULED --> QUEUED
    QUEUED --> RUNNING
    RUNNING --> COMPLETED
    RUNNING --> FAILED
    RUNNING --> RETRYING
    RUNNING --> DEAD_LETTERED
    RETRYING --> QUEUED
    PENDING --> CANCELLED
    SCHEDULED --> CANCELLED
    QUEUED --> CANCELLED
    RETRYING --> CANCELLED
    FAILED --> PENDING: Manual retry
    DEAD_LETTERED --> PENDING: Controlled replay
```

The scheduler uses `FOR UPDATE SKIP LOCKED` to transition due rows and insert outbox events in the same transaction. A failed or ambiguous publish can cause duplicates. An atomic claim requires the expected attempt number, correlation ID, and queued status. A completion must match the lease owner and attempt and arrive before the lease expires. Expired leases become abandoned attempts and follow the same bounded retry budget.

Retries use 5, 15, 45, 135 and then 300 seconds up to the configured attempt limit. Validation failures are terminal. Transient failures exhaust into the dead-letter topic. Manual retry and replay preserve numbered attempts and have a three-cycle per-task replay cap.

Each priority has dedicated listener capacity, with twice as many high-priority consumers by default. Effective capacity depends on partitions and replica count. Kafka provides order within a partition. Separate topics provide capacity isolation without global ordering. Handler threads and their queue are bounded. Shutdown drains Kafka listeners within the shutdown window, and the scheduler recovers abandoned leases. Future external side effects must deduplicate on a stable business operation key in the external system, because attempts can run again after a crash.
