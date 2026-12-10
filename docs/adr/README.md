# Architecture decision records

## 1. Asynchronous execution

**Context.** Background work can take longer than a web request.

**Decision.** Accept a durable task and execute outside the request.

**Alternatives.** Run handlers synchronously or on untracked background threads.

**Consequences.** Clients monitor status separately and request latency excludes handler duration.

## 2. Kafka transport

**Context.** Worker replicas need durable, partitioned delivery.

**Decision.** Publish versioned events to priority topics.

**Alternatives.** Use a database-only queue or Redis streams.

**Consequences.** Kafka adds operational dependencies and controls ordering within each partition.

## 3. PostgreSQL state

**Context.** Task details, attempts and results must survive process failure.

**Decision.** Keep authoritative state and transitions in PostgreSQL.

**Alternatives.** Keep state in broker offsets or Redis.

**Consequences.** Querying and constraints become straightforward, and capacity depends on the database.

## 4. Redis rate limits

**Context.** Authentication requires a shared short-lived counter.

**Decision.** Use a Redis script and key expiration.

**Alternatives.** Keep per-instance counters or persist them in PostgreSQL.

**Consequences.** Instances share limits and Redis outages affect authentication availability.

## 5. Transactional outbox

**Context.** PostgreSQL and Kafka can fail independently.

**Decision.** Commit queued status and an outbox row together, then publish.

**Alternatives.** Publish directly before or after the state write.

**Consequences.** An outage delays publication and ambiguous acknowledgement can duplicate events.

## 6. Idempotent delivery

**Context.** Kafka can redeliver a previous event.

**Decision.** Compare expected attempt and state in a single database update.

**Alternatives.** Deduplicate only in memory or rely on Kafka transactions.

**Consequences.** Terminal tasks reject stale events and external effects still require external idempotency.

## 7. Modular monorepo

**Context.** The API and worker have different deployment and scaling needs.

**Decision.** Keep independently runnable modules and a shared persistence library.

**Alternatives.** Deploy one combined process or many finer-grained services.

**Consequences.** One reactor builds the project and the execution processes scale independently.

## 8. Worker concurrency

**Context.** Workers need bounded workloads and priority isolation.

**Decision.** Use dedicated consumers per priority with a bounded handler pool.

**Alternatives.** Use a single listener or an unbounded executor.

**Consequences.** Per-priority capacity is predictable, subject to assignment and spare capacity in other lanes.
