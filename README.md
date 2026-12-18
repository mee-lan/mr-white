# Distributed Whiteboard

**An event-sourced collaborative whiteboard with cross-instance delivery, live collaboration, replay, edits and forks.**

<https://whiteboard.milangyawali.com.np>

[![Whiteboard architecture showing the build and release pipeline, AWS staging runtime, Terraform provisioning, and Prometheus and Grafana monitoring](docs/portfolio/combined-architecture.svg)](docs/portfolio/combined-architecture.svg)

## Features

- **Ordered, idempotent writes.** PostgreSQL transactions assign each board edit a sequence. Retrying a write with the same idempotency key returns its original result.
- **Cross-instance delivery.** NGINX load balances two Spring Boot instances. After an edit commits, Redis Pub/Sub fans out a notice and each instance forwards it to its connected viewers over server-sent events.
- **Reconnect recovery.** The browser tracks the last applied sequence and fetches missing events from PostgreSQL after reconnecting. A separate WebSocket carries live cursor and presence updates.
- **Replay and forks.** The application reconstructs a board at a selected sequence. Forking copies that point in history into an independently editable board.
- **Access control.** Board membership gates reads, writes, and live subscriptions. Owners can invite viewers and editors.

## Technologies and tools

| Area | Stack |
| --- | --- |
| Canvas and UI | React, TypeScript, Konva, Vite |
| API and authentication | Java 21, Spring Boot, Spring Security, JWT cookies |
| Storage and migrations | PostgreSQL, Flyway |
| Real-time collaboration | Redis Pub/Sub, server-sent events for board updates, WebSocket for presence |
| Build, testing, and release | Maven, Playwright with Chromium, GitHub Actions, Docker, Docker Hub |
| Proxy and local orchestration | NGINX, Docker Compose |
| AWS staging configuration | Terraform, EC2, EBS |
| Observability | Spring Boot Actuator, Micrometer, Prometheus, Grafana |

## Run locally

From the repository root, use Docker Engine with BuildKit, Docker Compose v2, and OpenSSL. The image targets Linux/amd64. Docker supplies the Java and Node build environments.

```sh
docker build --platform linux/amd64 -t whiteboard:local .
export WHITEBOARD_DB_PASSWORD="$(openssl rand -hex 24)"
export WHITEBOARD_AUTH_JWT_KEY="$(openssl rand -base64 32)"
docker compose -f compose.demo.yaml -p whiteboard-demo --profile quickstart up -d --wait
```

Open [the workspace](http://127.0.0.1:8080/register), create an account and a board, and draw two strokes. Open History, select the first version, and fork it. Draw on the fork, then reopen the original to compare their histories.

To stop the stack and retain the demo database, run `docker compose -f compose.demo.yaml -p whiteboard-demo --profile quickstart down`. Keep the generated credentials private and reuse them when restarting that project.

## Developer resources

- [Development guide](DEVELOPMENT.md)
- [Architecture and design decisions](docs/architecture.md)
- [Two-instance NGINX demo](DEVELOPMENT.md#run-the-nginx-load-balancing-demo)
- [Local development and verification](DEVELOPMENT.md#verify-locally)
- [Packaged image, Compose profiles, and release workflow](docs/release-artifact.md)
- [Private staging, Terraform, and recovery procedures](https://github.com/mee-lan/mr-white/blob/8a78188bc49e692c6f206e7d74d7434e0c17acde/docs/staging-operations.md)
- [API routes and authentication](docs/api.md)
- [Diagram asset sources](docs/portfolio/asset-sources.md)
- [MIT License](LICENSE)

### Development topics

- <a name="run-the-packaged-demo"></a>[Run the packaged demo](DEVELOPMENT.md#run-the-packaged-demo)
- <a name="run-the-nginx-load-balancing-demo"></a>[Run the Nginx load balancing demo](DEVELOPMENT.md#run-the-nginx-load-balancing-demo)
- <a name="verify-locally"></a>[Verify locally](DEVELOPMENT.md#verify-locally)
- <a name="run-with-local-postgresql"></a>[Run with local PostgreSQL](DEVELOPMENT.md#run-with-local-postgresql)
- <a name="run-two-instances-with-redis-notices"></a>[Run two instances with Redis notices](DEVELOPMENT.md#run-two-instances-with-redis-notices)
- <a name="configure-durable-drawing-write-budgets"></a>[Configure durable drawing write budgets](DEVELOPMENT.md#configure-durable-drawing-write-budgets)
- <a name="inspect-operational-metrics-locally"></a>[Inspect operational metrics locally](DEVELOPMENT.md#inspect-operational-metrics-locally)
- <a name="measure-recovery-and-replay-locally"></a>[Measure recovery and replay locally](DEVELOPMENT.md#measure-recovery-and-replay-locally)
- <a name="measure-a-seeded-three-instance-baseline"></a>[Measure a seeded three-instance baseline](DEVELOPMENT.md#measure-a-seeded-three-instance-baseline)
- <a name="measure-proxy-load-presence-and-large-replay"></a>[Measure proxy load, presence, and large replay](DEVELOPMENT.md#measure-proxy-load-presence-and-large-replay)
