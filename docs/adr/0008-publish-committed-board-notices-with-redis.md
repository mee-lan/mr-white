# ADR 0008 — Publish committed board notices with Redis

**Status** — Accepted by the owner on 10 December 2026 for P05-M03-T01.

Two app instances share PostgreSQL but have separate SSE connections. After the board write commits, Redis mode publishes one notice with the board ID, sequence, event type, and payload on an environment-scoped channel. Every instance, including the publisher, forwards the received notice to its own SSE subscribers for that board. The local mode uses the same SSE broadcaster directly.

Carrying the payload preserves the SSE frame and avoids a database lookup for each notice. It sends the stroke data through Redis in addition to PostgreSQL. Redis Pub/Sub can lose messages when a subscriber disconnects. PostgreSQL keeps the event, and the client's periodic catch-up can retrieve it. The publisher bounds Redis connection and command waits and logs delivery failures after commit. [Redis Pub/Sub delivery semantics](https://redis.io/docs/latest/develop/pubsub/#delivery-semantics)

The P5-R1 test uses two Spring apps with one PostgreSQL and one Redis, confirms both Redis subscriptions and SSE ready frames, and saves once through A. Both streams receive sequence 1 with the existing stroke payload. The other board's stream stays quiet during the bounded observation. [Phase evidence](../phases/05-durable-recovery.md#p05-m03)
