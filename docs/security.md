# Security design

Passwords use BCrypt. JWT bearer tokens use HS256, a configured secret of at least 32 bytes, issuer validation, and a one-hour lifetime. The API resolves enabled status and role from PostgreSQL for authenticated requests, so role changes take effect on subsequent requests. Registration assigns the developer role. Developers and viewers are scoped to their own tasks. Administration and worker inventory require the ADMIN role. The console keeps the token in memory.

Local Compose binds the console and Grafana to loopback. PostgreSQL, Redis, Kafka, and management ports are internal. The reverse proxy sets the client address forwarded to the API, caps request bodies, and proxies only approved endpoints. If deploying elsewhere, terminate TLS at a trusted ingress and restrict direct access to the API and management network. Use service authentication and encrypted connections for production infrastructure.

Redis rate limits registration and login for each client address with an atomic increment and expiration. Authentication requests fail closed if Redis is unavailable. Handler errors are sanitized before persistence, and downloads use task ownership checks and fixed filenames. Payloads remain visible to owners and administrators. Avoid putting credentials in them.

Enable the failure handler only in development. Review dependency scanning results before release. The Boot 4.1.3 candidate resolves both Spring MVC advisories through Spring Framework 7.0.11. The previous Boot 3.5 baseline requires commercial extended support for those fixes. Review the [release audit](release-audit.md) before publishing either branch.
