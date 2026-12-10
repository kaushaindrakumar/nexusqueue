# System design

An immediate submission becomes pending. A timestamp in the future becomes scheduled. Both use the same scheduler and outbox as a retry. Each process can scale independently subject to partition assignment, database connections, and worker concurrency.

The deployment is a single-host development topology with one PostgreSQL instance and one combined Kafka controller and broker. PostgreSQL, Kafka, Prometheus, and Grafana use local named volumes. Redis counters can reset after restart. Plan external backups and high-availability services before a production deployment.

Handler contracts are bounded and deterministic. Checksums hash UTF-8 strings. CSV treats each parsed record as a data row and emits numeric summaries using one-based column indexes. Report generation stores JSON data for download. The opt-in failure simulator supports deterministic retries and an optional short execution time for observation.
