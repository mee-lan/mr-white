# Phase 09 — Performance and resilience

[Roadmap](../../PLAN.md) · [Workflow and Definition of Done](../README.md)

## Objectives and prerequisites

Measure capacity and recovery honestly, add protective limits, and expose system behavior.

Prerequisites — P05 correctness and recovery. Final workloads include P06–P08 features.

## Execution

Task order below follows dependencies within this phase. Status is maintained here. Completed entries describe integrated evidence, and historical test results are explicitly labeled.

<a id="p09-m01"></a>

## P09-M01 — Limits and operational signals

Dependencies — P05-M04, P06-M02.

| Task | State | Work and deliverable |
| --- | --- | --- |
| P09-M01-T01 | review | Define per-user/board rate limits, retry treatment, rejection behavior, metrics, and diagnostic fields. |
| P09-M01-T02 | review | Implement limits, application metrics, structured diagnostics, and useful dashboards without sensitive payloads. |

**Technical approach and trade-offs.** Measure request rate, committed events, active connections, errors, fan-out latency, snapshot/replay cost, pool saturation, and JVM health. Distinguish accepted commits from transient notice failures.

**Acceptance and validation.** Limits are tested across instances and do not corrupt sequences or retries. Dashboards expose latency and errors under a known workload. Credentials and user content stay out of diagnostic labels/logs.

**Evidence or first check.** Use boundary and multi-instance tests plus a documented dashboard exercise.

### First slice — durable drawing budgets

On 15 December 2026 the first two-instance test expected `429` after the account budget was spent through A, but B returned `201`. The PostgreSQL admission implementation now rejects that second new save while returning the original receipt for a committed retry. Both bucket changes share the event transaction. The second regression checks rollback, board-wide rejection across users, refill, concurrent writers, and successful writes after Redis rejects publication. The generated OpenAPI contract includes `429` and `Retry-After` on all five drawing command routes. [ADR 0015](../adr/0015-limit-new-drawing-events-in-postgresql.md)

The focused Maven Wrapper `verify` run passed 35 tests, skipped one opt-in measurement, and reported zero Checkstyle violations. The migration compatibility fixture needed its direct `BoardEventStore` constructor updated for the new admission dependency. Full `./backend/mvnw -f backend/pom.xml -B -o verify` then passed on 15 December 2026: 76 tests reported, 73 passed, three opt-in measurement checks skipped, zero failures/errors, and zero Checkstyle violations. `git diff --check` and changed/new Markdown local paths and anchors also passed. No browser suite was rerun for this backend-only slice; PR #23 browser CI covers the merged Phase 08 baseline. This is branch work on `feature/p09-limits-and-signals`; P09-M01 remained in progress at that first-slice checkpoint.

The local profile enables provisional budgets. Other profiles require `whiteboard.limits.enabled=true`, with identical settings on all instances. The browser uses its existing manual Retry flow after a rejected save. [Configuration and IntelliJ checks](../../README.md#configure-durable-drawing-write-budgets)

### Operational signals and dashboard slice

The initial metrics check failed with `MeterNotFoundException` for `whiteboard.events.committed`. The after-commit counter now records one originating commit through rollback and cross-instance retry checks. Redis publication failures increment their own outcome timer while catch-up still returns the committed event. Additional metrics count matching retries, budget denials, open SSE/presence connections, replay-tail rows, and fixed-bucket durations for notice publication, local sends, presence state refresh, replay, and snapshots. Spring supplies HTTP, pool, and JVM signals. [Metric definitions and boundaries](../../README.md#inspect-operational-metrics-locally)

The optional observability profile exposes Prometheus on a separate loopback management port and enables JSON console output. Fixed failure fields omit content and raw exceptions. The endpoint test checks HTTP application-port isolation, real metric output without synthetic identity/content, and structured diagnostic fields during Redis publication failure. Its opt-in dashboard exercise passed on 15 December 2026 using disposable Prometheus 3.8.0 and Grafana 12.3.0: the 13-panel dashboard was provisioned, its data source returned the known commit count, and every PromQL expression returned success. The targeted Wrapper `verify` run passed with zero Checkstyle violations. Compose configuration also passed `docker compose -f ops/observability/compose.yaml config --quiet`.

Local send timers exclude full fan-out and browser rendering. These boundaries are explicit in the dashboard and README; P09-M02 still owns end-to-end measurements. Monitoring containers are opt-in to keep routine CI bounded. The structured-log test exposed an older assertion that expected key/value fields in default text output; default output now checks the fixed message and the observability test verifies JSON fields.

Full backend Wrapper `verify` passed on 15 December 2026 with 77 tests reported: 74 passed, three opt-in measurement checks skipped, zero failures/errors, and zero Checkstyle violations. Changed/new Markdown paths and anchors and `git diff --check` passed. No browser suite was rerun for this backend/operator-config slice. P09-M01 tasks are ready for review and remain unmerged; existing owner edits were preserved.

**Review checkpoint.** Owner authorized review and commit of P09-M01, then continuing P09-M02 on the same branch with one PR after Phase 09. Review found no blocking code issues. A focused assertion additionally checks that an exhausted account budget rejects a write on a different board without advancing its head. P09-M01 stays `review` until the final Phase 09 PR is integrated.

**Next action.** Commit reviewed P09-M01 and begin P09-M02 under the owner-approved same-branch sequence. Decide any additional endpoint budgets explicitly; do not describe the current drawing-event budget as comprehensive abuse protection.

<a id="p09-m02"></a>

## P09-M02 — Load, failure, and snapshot capacity

Dependencies — P09-M01, P05-M04, required Phase 07–08 features.

| Task | State | Work and deliverable |
| --- | --- | --- |
| P09-M02-T01 | backlog | Define load generator, reproducible seeds, board distribution, latency boundaries, warmup/repetition, and resource limits. |
| P09-M02-T02 | backlog | Evaluate a proxy and three-instance workload against the original targets, and decide automated snapshot scheduling from replay measurements. |
| P09-M02-T03 | backlog | Run steady load, an instance stop, Redis disruption, and replay comparisons. Publish results, revised budgets, and limitations. |

**Technical approach and trade-offs.** The original targets in PLAN.md are hypotheses. Separate persistence, notification, and rendered visibility latency. Preserve the simpler two-instance recovery reproduction. Snapshot automation must remain repeatable and compatible with multiple workers.

**Acceptance and validation.** Report achieved throughput, connection counts, percentiles, error rates, resources, event rows read, and recovery timing. After failures verify gap-free committed ordering, duplicate-free application, and replay equality. Record target revisions with evidence.

**Evidence or first check.** Start with a small bounded workload that verifies its own event counts before scaling. Reuse P5-D3/D4 measurements for continuity.

## Phase completion and exclusions

Complete when all required tasks meet their milestone acceptance and the [shared Definition of Done](../README.md#definition-of-done). Deliverables are the working increments above, regression evidence, updated API/setup/design references where affected, and recorded decisions.

Excluded — Unsubstantiated performance guarantees, mandatory Kafka, and premature sharding.

## Decisions and next action

Phase 08 merged through PR #23 on 15 December 2026. The owner authorized starting Phase 09 after the pre-implementation briefing. The first slice implements shared PostgreSQL token buckets for new durable drawing events (stroke, clear, shape edit, undo, redo). Authorization and existing-key lookup precede admission; both budgets and the event share one transaction. Redis outages do not bypass enforcement or block PostgreSQL-only writes. Initial configurable budgets are 20 events/second per account (burst 40) and 100 per board (burst 200), provisional until measurement. Rejections return 429 with Retry-After and consume neither budget nor sequence. This is a committed-write budget, not an HTTP flood defense. Authentication, management, forks, reads, and connection admission need separate endpoint policies before claiming comprehensive protection.

P09-M02 owns final budgets, proxy topology, and snapshot scheduling. A measured shortfall requires explicit disposition before release acceptance.

## Change record

| Date | Change | Reason and evidence |
| --- | --- | --- |
| 2026-12-07 | Establish P09 milestone IDs and this phase ledger. | Owner-approved consolidation. See [migration record](../devlog/documentation-consolidation.md). |
| 2026-12-15 | Start P09-M01 after PR #23 integration. | First drawing-budget regression failed with 201 instead of 429, then passed with shared transactional budgets. |
| 2026-12-15 | Move P09-M01 to review after metrics and dashboard verification. | Full backend verification passed 74 tests; the real Prometheus/Grafana exercise queried the known workload and all 13 panels. |
