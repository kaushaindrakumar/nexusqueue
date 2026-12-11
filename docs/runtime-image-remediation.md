# Runtime image remediation

On December 10, 2026, Trivy 0.69.3 scanned the eight Linux/amd64 images used by the isolated Docker Compose candidate. The baseline is the recorded deployment at `d9caad3`. Counts are per image, deduplicated by advisory, package and installed version. The same advisory can count in several images or packages. Both scans include all severities and reported zero image secrets. The candidate also reported 149 medium, 30 low and 25 findings outside those four severity classes.

| Service | Before critical | Before high | After critical | After high |
| --- | ---: | ---: | ---: | ---: |
| PostgreSQL | 1 | 58 | 0 | 0 |
| Kafka | 6 | 71 | 0 | 0 |
| Redis | 4 | 66 | 0 | 0 |
| API | 0 | 3 | 0 | 0 |
| Worker | 0 | 3 | 0 | 0 |
| Frontend | 9 | 95 | 0 | 0 |
| Prometheus | 2 | 51 | 0 | 0 |
| Grafana | 2 | 67 | 0 | 3 |
| **Total** | **24** | **414** | **0** | **3** |

[Baseline scan and original image IDs](docker-image-scan-2026-12-10.json) · [Candidate scan and image IDs](docker-image-remediation-2026-12-10.json)

## Image changes

- Updated PostgreSQL to 16.16, Kafka to 4.3.2, Redis to 7.4.12, Nginx to 1.30.9, Prometheus LTS to 3.13.7 and Grafana to 12.4.17.
- Applied stable Alpine package updates in the Kafka, Redis, Nginx and Grafana images. Refreshed Ubuntu libc packages in the API and worker runtime images.
- PostgreSQL 16.16 still shipped gosu 1.20 built with Go 1.24.6. The derivative image builds the same gosu source revision from a checksum-verified archive using Go 1.26.10, carries its license and leaves the upstream entrypoint in place.

## Remaining Grafana findings

The three highs are in Grafana's compiled server binary. Both Grafana 12.4.17 and 13.3.3 declare the affected Tempo revision and OpenFGA 1.18.3. Patched versions of those libraries exist, but neither checked Grafana build incorporates them. The findings remain open in the scan. [Grafana 12.4.17 dependency manifest](https://github.com/grafana/grafana/blob/v12.4.17/go.mod) · [Grafana 13.3.3 dependency manifest](https://github.com/grafana/grafana/blob/v13.3.3/go.mod)

| Finding | Risk in the deployed configuration |
| --- | --- |
| CVE-2026-21728 | Crafted Tempo queries can consume excessive memory and degrade availability. NexusQueue provisions only Prometheus and runs no Tempo query service, so no affected query endpoint was identified in this deployment. [Vendor advisory](https://grafana.com/security/security-advisories/cve-2026-21728/) |
| CVE-2026-28377 | Tempo's status configuration endpoint can disclose an S3 server-side encryption customer key when that storage feature is configured. NexusQueue runs no Tempo server or S3 trace backend, so the advisory's exposure conditions are absent from the supplied configuration. [Vendor advisory](https://grafana.com/security/security-advisories/cve-2026-28377/) |
| CVE-2026-137181 | OpenFGA can produce incorrect authorization decisions under the advisory's evaluation timeout and caching conditions. The stack has no standalone OpenFGA service. Reachability through Grafana's embedded authorization code remains unverified. Grafana's loopback binding and login limit exposure while the dependency remains affected. [Upstream advisory](https://github.com/openfga/openfga/security/advisories/GHSA-637h-v79h-mvqf) |

The seven default runtime images pass the release image gate with zero critical findings, zero highs and zero image secret detections. The table includes optional Grafana for transparency. Keep its `monitoring` profile off public interfaces. Rescan a supported Grafana image after it incorporates upstream fixes and repeat the provisioning checks.

The default smoke test matched all seven running image IDs to the recorded scans. With Grafana stopped and its password unset, the frontend and Swagger loaded, the authenticated checksum task completed, and Prometheus directly reported both API and worker scrape targets up. The optional profile refused to start without a password. With the password set it bound to loopback and returned the provisioned dashboard and both live scrape targets. The isolated Grafana container was then stopped and its volume was retained.

## Targeted verification

- Testcontainers integration class `StackTest` passed with the new PostgreSQL, Kafka and Redis upstream tags after the first run timed out pulling PostgreSQL.
- All eight isolated Compose containers reached healthy status. Redis answered PING, PostgreSQL accepted connections, Kafka listed topics, and the frontend and API docs responded through Nginx. Registration and a synthetic checksum task exercised the live runtime path across the API, Redis, Kafka, worker and PostgreSQL.
- Grafana returned the provisioned dashboard and its Prometheus datasource reported both API and worker scrape targets up.
- The synthetic task record and Kafka offsets survived restarting candidate PostgreSQL and Kafka. The original stack and its named volumes were preserved. The persistence check covered the isolated candidate volumes.
- Recreating dependencies during iterative validation left the running API and worker with stale connection addresses and yielded an HTTP 503. Restarting both application containers restored the request path. When replacing dependency containers in an existing deployment, wait for them to become healthy, restart the API and worker, then verify authentication and task completion.
