# Database design

Flyway applies the shared PostgreSQL [migration](../backend/nexusqueue-common/src/main/resources/db/migration/V1__initial.sql). The database binds tasks to owners and attempts to workers. Tasks store JSONB payloads and results, UTC timestamps, a version, lease and request fingerprint. A unique owner and idempotency-key pair prevents duplicate accepted submissions. Attempt numbers are unique per task and increase across replay cycles.

Partial indexes support due tasks, expired leases and unpublished outbox rows. The owner and creation index serves the primary explorer sort. Reports store small JSON artifacts as PostgreSQL bytea, with a task foreign key and authorized download lookup. Audit entries record the actor, resource and action. Worker state is derived from the heartbeat and recorded running attempts.

Retention, archiving and object storage are future work. The current workload should keep task payloads and artifacts small.
