# Recruiter profile

**NexusQueue · Distributed background job scheduler**

Personal engineering project by Kaushaindra Kumar. [GitHub](https://github.com/kaushaindrakumar) · [LinkedIn](https://www.linkedin.com/in/kaushaindra-k-839601236)

## Resume

- Built a Java 21 and Spring Boot scheduler that delivers asynchronous jobs through Kafka and records results and attempt history in PostgreSQL.
- Implemented a transactional outbox, atomic worker claims, bounded retries, and lease recovery. Verified duplicate-delivery handling and recovery after stopping a worker during execution.
- Developed a React and TypeScript console for job submission, filtered task search, result inspection, and administration. Verified workflows against the running local stack with Playwright.

## LinkedIn project description

I built NexusQueue to explore what happens between accepting a background job and reliably recording its outcome. The Spring Boot API schedules jobs and writes execution events to a PostgreSQL outbox. Kafka delivers those events to a separate worker process. The worker claims each attempt in PostgreSQL and stores its outcome. The React console displays jobs and retries, and Redis limits authentication requests. I tested the system locally, including worker interruption and Kafka redelivery.

## Naukri project description

Personal Java 21, Spring Boot, React, and TypeScript project for scheduling and monitoring Kafka-backed background jobs. Implemented PostgreSQL task state and attempt history, transactional outbox publication, worker leases, bounded retry and replay, and Redis authentication throttling. Validated workflows with Java integration tests and Playwright.

## Interview introduction

NexusQueue let me practice designing for failures between a database, a broker, and workers. I can show a job being accepted, claimed, completed, and displayed in the console. I can also explain how a numbered attempt and a lease limit the effect of an interrupted worker. The verification was local. The benchmark was a smoke test, and the Compose deployment still needs an engine-backed check.
