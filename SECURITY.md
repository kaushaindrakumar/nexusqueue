# Security reporting

## Runtime images and optional Grafana

The seven default Compose runtime images had zero critical findings, zero highs and zero image secret detections in the verified Trivy 0.69.3 scan. Grafana is excluded from the default service set. Prometheus remains active.

The optional `monitoring` profile starts Grafana 12.4.17 with three high findings in compiled dependencies:

- **CVE-2026-21728 (Tempo)** can cause excessive memory use from trace queries. This stack runs no Tempo query service. [Grafana advisory](https://grafana.com/security/security-advisories/cve-2026-21728/)
- **CVE-2026-28377 (Tempo)** can expose an S3 encryption key under the affected trace-storage configuration. This stack uses no Tempo server or S3 trace backend. [Grafana advisory](https://grafana.com/security/security-advisories/cve-2026-28377/)
- **CVE-2026-137181 (OpenFGA)** can produce incorrect authorization decisions under certain timeout and caching conditions. Reachability through embedded Grafana authorization remains unverified. [OpenFGA advisory](https://github.com/openfga/openfga/security/advisories/GHSA-637h-v79h-mvqf)

Grafana binds to `127.0.0.1:3000`, requires a configured bootstrap password, and disables anonymous access and sign-ups. Use it only on a trusted development host. Keep the loopback binding and avoid public proxying or tunnels. These controls limit exposure while the advisories remain open. [Scan evidence and risk analysis](docs/runtime-image-remediation.md)

## Reporting a vulnerability

Send vulnerabilities privately to the project maintainer using the [GitHub profile](https://github.com/kaushaindrakumar) or private vulnerability reporting when enabled on the repository. Include affected versions, impact, and sanitized reproduction details. Keep real credentials and private payloads out of reports. See the [security design](docs/security.md) for deployment guidance.
