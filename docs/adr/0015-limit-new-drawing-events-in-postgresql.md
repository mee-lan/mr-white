# ADR 0015 — Limit new drawing events in PostgreSQL

**Status** — Adopted for the first P09-M01 slice following the owner's 15 December 2026 implementation go-ahead. Initial numeric limits are provisional, not measured capacity claims.

Use shared token buckets keyed by account and by board for new stroke, clear, shape edit, undo, and redo events. Check current authorization and existing idempotency keys first. Then spend one token from each bucket inside the event transaction, before replay validation and sequence allocation. Acquire user and then board budget rows consistently. Existing board locking still orders writes and membership changes. A failed second budget, invalid command, or rollback restores both budgets. A matching committed retry costs no additional token, while conflicting keys retain their 409 response.

PostgreSQL owns both budgets and history. Read its clock after acquiring each bucket lock, refill continuously up to the configured burst, and reject insufficient tokens with HTTP 429 plus Retry-After rounded up to whole seconds. Clock regression cannot add tokens or move the stored refill origin backward. Retry-After is guidance rather than a reservation. Keep policy configuration identical across instances. The initial rates are 20 events/second per account with burst 40, and 100 per board with burst 200. The local profile enables enforcement; other profiles explicitly opt in while operational rollout remains in progress.

This adds database round trips and serializes one account's concurrent writes across boards. Redis would reduce admission work on PostgreSQL but require a new outage guarantee: failing closed would stop durable saves when Redis is down, and failing open would abandon the shared limit. PostgreSQL preserves the existing durable availability model. The first implementation stores at most one budget row per participating account or board; lifecycle cleanup must accompany any future account or board deletion feature.

This limits committed drawing work, not arbitrary request volume. Invalid requests, retries, authentication, reads, management, forks, and connection admission require separate policies if used as abuse protection. Existing presence message and lease limits remain independent. Dashboards and structured diagnostics are included below. Additional endpoint policies remain a separate scope decision. The P09-M02 decisions and local capacity limits are recorded below.

[Phase plan](../phases/09-performance-and-resilience.md#p09-m01) · [Implementation](../../backend/src/main/java/dev/whiteboard/board/BoardWriteLimits.java) · [Two-instance checks](../../backend/src/test/java/dev/whiteboard/board/CrossInstanceBoardUpdatesTest.java)

## Operational signals

The authorized P09-M01 observability slice uses Micrometer with the dependency-managed Prometheus registry and a provisioned Grafana dashboard. Custom labels are limited to fixed operations/outcomes, write-budget scope, and connection transport. Timers publish fixed histogram boundaries for aggregate queries. Commit counts are recorded by the existing after-commit listener on the writer, separate from delivery success. Metrics reset on restart and do not replace durable accounting.

The optional `observability` profile puts management on loopback port 9091 and enables Logstash JSON console output. The local Linux monitoring stack also listens on loopback; deployment authentication and network policy remain Phase 10 work. Application failure diagnostics contain fixed category fields and omit raw exceptions and payloads. No event schema, ordering, retry, or recovery rules change. Local dispatch timing is explicitly separated from P09-M02 end-to-end visibility measurements. [Setup and metric boundaries](../../README.md#inspect-operational-metrics-locally)

## Measured replay disposition

On 15 December 2026 the owner chose to keep snapshot generation manual for this release. At 100,000 events / 1,000 visible objects, a snapshot at 99,000 reduced measured HTTP p95 from 419 ms to 21 ms; at 100,000 visible objects it increased p95 from 1.38 s to 1.75 s. Automatic scheduling is deferred until a representative trigger is established. Existing immutable cutoff validation and idempotent snapshot writes remain unchanged.

The owner approved provisional local HTTP load budgets of 500 ms for the 1,000-visible-object profile and 2 s for the 100,000-visible-object profile, both at 100,000 events. Seven warm samples per mode are evidence for these workload-specific test budgets, not service guarantees. [Detailed measurements](../phases/09-performance-and-resilience.md#p09-m02)


## Measured collaboration disposition

On 16 December 2026 the owner accepted a provisional shared-host profile of 200 offered drawing events/s, 1,000 SSE viewers, 64 presence sockets, and up to 1 s p95 commit-record-to-SSE delivery. The original 500-events/s and 100/200-ms goals remain unmet stretch goals. This accepts the measured bounded local workload, not a deployment or soak-test guarantee. Per-user/board token budgets remain unchanged: distributing work across 32 writers/boards does not establish capacity for a single hot board.

During measurement, repeated tab membership reads were replaced by one fresh board lookup per notice/idle pass. No membership cache, event schema, or recovery rule was introduced. The three-tab regression verifies both reduced query count and removal before delivery of the next notice. [Evidence and remaining integration work](../phases/09-performance-and-resilience.md#p09-m02)
