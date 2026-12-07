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
| P09-M01-T01 | backlog | Define per-user/board rate limits, retry treatment, rejection behavior, metrics, and diagnostic fields. |
| P09-M01-T02 | backlog | Implement limits, application metrics, structured diagnostics, and useful dashboards without sensitive payloads. |

**Technical approach and trade-offs.** Measure request rate, committed events, active connections, errors, fan-out latency, snapshot/replay cost, pool saturation, and JVM health. Distinguish accepted commits from transient notice failures.

**Acceptance and validation.** Limits are tested across instances and do not corrupt sequences or retries. Dashboards expose latency and errors under a known workload. Credentials and user content stay out of diagnostic labels/logs.

**Evidence or first check.** Use boundary and multi-instance tests plus a documented dashboard exercise.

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

P09-M02 owns final budgets, proxy topology, and snapshot scheduling. A measured shortfall requires explicit disposition before release acceptance.

## Change record

| Date | Change | Reason and evidence |
| --- | --- | --- |
| 2026-12-07 | Establish P09 milestone IDs and this phase ledger. | Owner-approved consolidation. See [migration record](../devlog/documentation-consolidation.md). |
