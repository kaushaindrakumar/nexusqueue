# NexusQueue interview guide

## Two-minute introduction

NexusQueue is a personal infrastructure project for submitting, scheduling, and monitoring background jobs. An authenticated client submits a JSON payload and receives a status URL. PostgreSQL commits the submission and tracks task lifecycle. When work becomes due, the scheduler atomically creates an outbox record and moves the task to queued. The publisher sends a versioned message to one of three Kafka priority topics.

A worker claims the expected attempt in PostgreSQL before running an approved handler. It records duration, result, and any sanitized failure. Retries use persisted exponential backoff, and leases provide recovery when a worker is interrupted. Developers can inspect attempts, download report artifacts, and replay exhausted tasks within a bounded budget. The React console reads real API data. The project uses local Compose infrastructure and has no commercial deployment claims.

## Modules

- `nexusqueue-common` owns the Flyway migration, event contract, bounded handlers and execution SQL.
- `nexusqueue-api` owns authentication, task management, orchestration, and dashboard endpoints.
- `nexusqueue-worker` owns Kafka listeners, thread capacity, heartbeats and per-attempt metrics.
- `nexusqueue-integration` exercises real services through HTTP with Testcontainers or native test processes.
- `frontend` renders the developer console, while `infrastructure` defines monitoring assets.

## Five-minute demonstration

1. Sign in and inspect the overview. Explain the time range and real task counts.
2. Submit a checksum task with the string `abc`. Open the details and compare the SHA-256 result and attempt.
3. Submit a JSON report. Download its artifact and show the persisted output.
4. Use development failure simulation with one failure and two attempts. Watch retrying and completion.
5. Use one allowed attempt to demonstrate dead lettering. Replay it and inspect how attempt history remains available.

## Questions and answers

1. **What problem does NexusQueue solve?**

   It moves asynchronous work outside the request path and retains observable execution history.
2. **What does the API return after submission?**

   HTTP 202, an ID, current state and a status URL.
3. **Where is task state authoritative?**

   PostgreSQL owns state, results, attempts, artifacts and audits.
4. **What responsibilities does the API have?**

   Authentication, validation, authorization, task management, scheduling and outbox publication.
5. **What responsibilities does a worker have?**

   Consume and validate execution events, claim eligible attempts, run handlers, and persist outcomes.
6. **Why keep a monorepo?**

   It keeps shared contracts and migration changes in one build while allowing independent deployments.
7. **What does Kafka transport?**

   Versioned execution and dead-letter events containing identifiers, timestamps and attempts.
8. **Why separate priority topics?**

   Dedicated listener capacity lets high-priority work progress independently of normal and low backlog.
9. **What ordering does Kafka offer here?**

   Records are ordered within a partition, and topics have independent order.
10. **What limits additional workers?**

   Partitions bound active Kafka consumers in each group, and PostgreSQL must have enough connection capacity.
11. **What triggers immediate work?**

   The scheduler finds the pending row due at its first eligible dispatch scan.
12. **How do delayed tasks become eligible?**

   Their next-attempt timestamp must be at or before database time.
13. **How are timezones handled?**

   PostgreSQL stores timestamps with timezone and the browser formats them for the user.
14. **Why use SKIP LOCKED?**

   Scheduler instances can skip rows already claimed by a concurrent transaction.
15. **Why use an outbox?**

   Queue state and the intent to publish commit atomically in one database transaction.
16. **What happens after an ambiguous Kafka acknowledgement?**

   An unpublished outbox row may send again, so the consumer enforces attempt idempotency.
17. **How do you prevent two workers claiming the same attempt?**

   One conditional UPDATE must change the queued row to running for the expected attempt number.
18. **How are request retries deduplicated?**

   A unique owner and key pair binds an API request to the accepted task.
19. **Is execution exactly once?**

   Delivery is at least once. Database guards reject duplicate claims and stale completions; external effects require their own idempotency.
20. **What is a lease?**

   A timeout-backed execution claim that a particular worker and attempt own until completion or expiry.
21. **What occurs when a worker disappears?**

   The scheduler marks the expired attempt abandoned and applies retry or dead-letter policy.
22. **Why have an attempt ledger?**

   It preserves workers, durations, outcomes and diagnostics across retries and replays.
23. **How does backoff work?**

   The delay triples from five seconds and is capped at 300 seconds.
24. **Why persist the retry time?**

   Retries survive restarts and avoid blocking Kafka consumers.
25. **How is replay bounded?**

   Each task allows at most three manual replay cycles and retains its historical attempt numbers.
26. **What can be cancelled?**

   Pending, scheduled, queued or retrying tasks can be cancelled before a worker claims a running attempt.
27. **How is worker concurrency controlled?**

   A fixed listener allocation by priority and a bounded handler executor control resource use.
28. **What are the available handlers?**

   UTF-8 SHA-256, CSV statistics, JSON report artifacts, and opt-in development failure simulation.
29. **Why whitelist task types?**

   The worker executes application-owned handler code against validated structured input.
30. **How does the CSV handler count data?**

   Every parsed CSV record counts as a row, and missing cells include blanks and absent trailing columns.
31. **Where do artifacts live?**

   Small generated report bytes live in PostgreSQL with a task foreign key.
32. **How are passwords stored?**

   BCrypt hashes are persisted, and JWTs are issued after authentication.
33. **Where do roles come from?**

   The API resolves the user's current enabled status and role from PostgreSQL for each authenticated request.
34. **How is cross-user access prevented?**

   Task queries and mutations check authenticated ownership except when an administrator has permission.
35. **How does rate limiting work?**

   Redis atomically increments a per-address scoped counter and sets its expiry.
36. **What happens if Redis is unavailable?**

   Registration and login fail closed, while PostgreSQL still retains task state.
37. **How do clients trace requests?**

   An API correlation UUID is returned and carried through the task, event and worker log.
38. **What operational metrics are available?**

   Prometheus collects Micrometer task outcomes, execution durations, queue backlog, workers and HTTP metrics.
39. **How is worker availability determined?**

   The API compares heartbeat freshness with current time and derives busy state from running attempts.
40. **What tests cover the riskiest concurrency paths?**

   Real PostgreSQL tests verify competing claims, redelivery, atomic outbox changes and stale leases.
41. **What does the browser workflow test cover?**

   It signs in, submits a checksum, displays the persisted result, and checks failure retry and replay through the same stack.
42. **How do you deploy locally?**

   Build and start the Compose stack after creating the environment configuration.
43. **What would change for production?**

   Add protected ingress, service authentication, delivery and database redundancy, backups, and retention policies.
44. **What is the trade-off in using JDBC for task state?**

   Explicit PostgreSQL queries make locking and fencing visible, with less ORM abstraction for task transitions.
