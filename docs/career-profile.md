# Career profile

**ATS title**

NexusQueue · Distributed Java Task Scheduling and Event Processing Platform

**Resume**

- Built a Java 21 and Spring Boot platform for scheduling asynchronous tasks and transporting execution events through Kafka.
- Implemented PostgreSQL transactional outbox, atomic worker claims, retries and execution-lease recovery with database integration tests.
- Developed a React and TypeScript console for task submission, result inspection and operational visibility.

**LinkedIn**

NexusQueue is a personal developer infrastructure project for scheduling and monitoring asynchronous work. It uses Spring Boot API and worker processes, Kafka delivery, PostgreSQL persistence, Redis authentication rate limits, and a React console.

**Naukri**

Personal engineering project using Java 21, Spring Boot, Kafka, PostgreSQL, Redis, React, TypeScript, Flyway, Docker Compose, and automated testing.

**GitHub description**

Distributed background task scheduling and execution with a developer console, persistent attempts, and controlled recovery.

**Interview introduction**

I built NexusQueue to demonstrate how an API can accept asynchronous work and track its lifecycle across independently running workers. PostgreSQL provides the authoritative state and the transactional outbox, while Kafka delivers execution events. Workers use atomic claims and leases, and the console displays the resulting state and execution history.
