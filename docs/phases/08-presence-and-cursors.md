# Phase 08 — Presence and cursors

[Roadmap](../../PLAN.md) · [Workflow and Definition of Done](../README.md)

## Objectives and prerequisites

Show authorized collaborators and ephemeral cursor positions across instances.

Prerequisites — P05 Redis delivery/recovery and P06 identity/membership.

## Execution

Task order below follows dependencies within this phase. Status is maintained here. Completed entries describe integrated evidence, and historical test results are explicitly labeled.

<a id="p08-m01"></a>

## P08-M01 — Ephemeral collaboration

Dependencies — P05-M03 and P06-M02.

| Task | State | Work and deliverable |
| --- | --- | --- |
| P08-M01-T01 | backlog | Choose cursor transport, update limits, expiry, visibility, and permission-revocation behavior. |
| P08-M01-T02 | backlog | Implement presence and cursor rendering with Redis expiry and authorized board subscriptions. |
| P08-M01-T03 | backlog | Test reconnect, abandoned sessions, multiple tabs, cross-instance propagation, and throttled movement. |

**Technical approach and trade-offs.** Keep cursor/presence data ephemeral with expiry. Compare existing HTTP/SSE capabilities with a bidirectional transport if measured interaction needs justify it. Transport changes require an ADR.

**Acceptance and validation.** Users see authorized board collaborators and current cursor positions. Stale entries expire, foreign-board information is hidden, and cursor traffic creates no historical events or version changes.

**Evidence or first check.** Use controlled expiry/time tests and two-browser/cross-instance scenarios under bounded cursor traffic.

## Phase completion and exclusions

Complete when all required tasks meet their milestone acceptance and the [shared Definition of Done](../README.md#definition-of-done). Deliverables are the working increments above, regression evidence, updated API/setup/design references where affected, and recorded decisions.

Excluded — Voice/video, durable cursor replay, and arbitrary presence history.

## Decisions and next action

P08-M01-T01 selects transport and TTL/update policies based on the existing architecture and desired interaction.

## Change record

| Date | Change | Reason and evidence |
| --- | --- | --- |
| 2026-12-07 | Establish P08 milestone IDs and this phase ledger. | Owner-approved consolidation. See [migration record](../devlog/documentation-consolidation.md). |
