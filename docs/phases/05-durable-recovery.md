# Phase 05 — Durable recovery

[Roadmap](../../PLAN.md) · [Workflow and Definition of Done](../README.md)

## Objectives and prerequisites

Recover committed events after missing notices or instance failure, with a deterministic Java harness and browser integration.

Prerequisites — Phase 02 ordering/retry and Phase 03 board reconstruction. P04 completion for the integrated browser journey.

## Execution

Task order below follows dependencies within this phase. Status is maintained here. Completed entries describe integrated evidence, and historical test results are explicitly labeled.

<a id="p05-m01"></a>

## P05-M01 — Paged catch-up and Java client

Dependencies — P02-M04, P03-M03.

| Task | State | Work and deliverable |
| --- | --- | --- |
| P05-M01-T01 | backlog | Review the carried-forward cursor contract with the owner, then create the missing-final-notice regression harness. |
| P05-M01-T02 | backlog | Implement the authenticated catch-up read, consistent head/page view, cursor application, and periodic recovery in a Java HTTP/SSE client. |

**Technical approach and trade-offs.** Use the detailed P5-C1..C4 contract below. PostgreSQL supplies ordered durable events. SSE prompts a read. The client advances only after contiguous application and serializes catch-up work.

**Acceptance and validation.** P5-C1..C4 pass including page boundaries, duplicate/out-of-order notices, subscription race, failed reads, and suppressed final notice with the stream still open.

**Evidence or first check.** Reproduce P5-C4 first and trigger polling deterministically. Use real PostgreSQL and Java HTTP/SSE, then Maven verify and an IntelliJ test entry point.

<a id="p05-m02"></a>

## P05-M02 — Browser cursor integration

Dependencies — P05-M01 and P04-M04.

| Task | State | Work and deliverable |
| --- | --- | --- |
| P05-M02-T01 | backlog | Connect browser live recovery to verified catch-up while retaining independent pinned history and the local save queue. |
| P05-M02-T02 | backlog | Test reconnect, missed final notices, paged recovery, optimistic-save reconciliation, and access loss. |

**Technical approach and trade-offs.** Reuse one durable apply path. A known authoritative board read can establish its represented cursor. Define sequence-based reconciliation before implementation so POST receipts and caught-up events do not draw twice.

**Acceptance and validation.** Browser reaches the same ordered state as a fresh read after recovery. Historical rendering stays pinned while the live cursor advances. Failed requests preserve the last applied cursor.

**Evidence or first check.** Add a browser failure scenario matching the Java harness, with explicit state assertions rather than timing alone.

<a id="p05-m03"></a>

## P05-M03 — Redis fan-out

Dependencies — P05-M01.

| Task | State | Work and deliverable |
| --- | --- | --- |
| P05-M03-T01 | backlog | Add Redis mode and two application instances sharing PostgreSQL, with post-commit publication and local SSE forwarding. |
| P05-M03-T02 | backlog | Exercise cross-instance notices, board isolation, retries, rollback, and Redis publication failure. |

**Technical approach and trade-offs.** Redis carries transient notices. In Redis mode each instance receives through the same forwarding path, preventing duplicate local delivery. Keep a single-instance mode.

**Acceptance and validation.** P5-R1..R3 pass with real Redis/PostgreSQL. Redis failure after commit preserves successful persistence and catch-up recovers it.

**Evidence or first check.** Connect on B before saving through A. Verify the sequence and exactly one notice on A and B.

<a id="p05-m04"></a>

## P05-M04 — Failover and initial measurements

Dependencies — P05-M02..M03.

| Task | State | Work and deliverable |
| --- | --- | --- |
| P05-M04-T01 | backlog | Stop A, continue through B, retry a previously committed stroke, and compare final ordered state with a fresh read. |
| P05-M04-T02 | backlog | Record replay work/timing and separate lost-notice and instance-failure recovery measurements. |

**Technical approach and trade-offs.** Keep the Java client cursor across a switch between explicit local URLs. Use the same seeded dataset for snapshot/full replay comparisons.

**Acceptance and validation.** P5-D1..D4 below pass. Record environment, board size, cutoff, polling interval, repetitions, elapsed times, and limitations.

**Evidence or first check.** Run the reproducible two-instance recovery demonstration and Maven checks. Browser recovery has its own evidence under P05-M02.

## Phase completion and exclusions

Complete when all required tasks meet their milestone acceptance and the [shared Definition of Done](../README.md#definition-of-done). Deliverables are the working increments above, regression evidence, updated API/setup/design references where affected, and recorded decisions.

Excluded — Hosting-provider selection, public onboarding, permanent event-stream infrastructure, and performance promises.

## Decisions and next action

Refine P05-M01 before execution. The existing contract is carried forward as a proposal for owner review of correctness invariants. Preserve its acceptance IDs. Redis implementation follows durable recovery so lost Pub/Sub notices have a proven recovery path.

## Change record

| Date | Change | Reason and evidence |
| --- | --- | --- |
| 2026-12-07 | Establish P05 milestone IDs and this phase ledger. | Owner-approved consolidation. See [migration record](../devlog/documentation-consolidation.md). |

## Legacy acceptance cross-reference

These requirement IDs retain their original meaning after phase reorganization.

| ID | Acceptance requirement |
| --- | --- |
| P5-C1 | A board member can start at `0`, walk pages without gaps or duplicates, and receive an empty page at the current head. Missing, malformed, or negative cursors return `400`. A cursor beyond the head of an accessible board returns `404`. An unauthenticated request returns `401`, a nonmember gets `403` for an existing board, and an unknown board returns `404` for an authenticated caller. |
| P5-C2 | The Java client begins at cursor `0`. It requests catch-up when SSE sends `ready`, when a live stroke notice arrives, and on its two-second periodic check. It runs one catch-up at a time, reads subsequent pages through the observed head, and advances its cursor only after applying the next contiguous sequence. A failed request leaves the cursor at the last successfully applied event. |
| P5-C3 | A save racing with the first subscription still appears once. Duplicate and out-of-order notices leave the applied strokes in database order without duplicates. Reopening SSE triggers catch-up from the existing cursor and recovers several missed events in order. |
| P5-C4 | While SSE remains open, suppress the final stroke notice and make no further saves. The next successful periodic check applies that stroke exactly once. In the automated test, trigger the check directly to make the result independent of wall-clock timing. |
| P5-R1 | A client subscribed on B and confirmed ready receives the matching SSE notice for a save through A. The notice carries the committed sequence. A subscriber on A receives the notice once through the same Redis forwarding path. A subscriber to another board receives no notice for this save. |
| P5-R2 | A rolled-back append sends no notice. Retrying a committed save returns its original sequence and sends no additional notice. |
| P5-R3 | If Redis publication fails after commit, the save still reports success, the failure is logged, and an authorized catch-up request retrieves the committed stroke from PostgreSQL. |
| P5-D1 | Start A and B against the same services. Connect the Java watcher to A and have it apply an acknowledged stroke. Stop A, save a second stroke through B, and reconnect the watcher to B with its existing cursor. The watcher applies both strokes exactly once in sequence order. Its final ordered state matches a fresh board read on B. |
| P5-D2 | Retry the earlier stroke through B using the original board, user, payload, and idempotency key, with a valid CSRF token for the request. B returns the original sequence, and the committed head and event count stay the same. |
| P5-D3 | On the same seeded history, compare full replay with snapshot replay. Record board size, snapshot cutoff, event rows read, and median elapsed time over repeated warm runs. Report the observed difference even if latency barely changes. |
| P5-D4 | Record separate elapsed times from stopping A to recovering the missed stroke on B and from suppressing the final notice to applying its event through polling. Record the local setup, polling interval, and steps to reproduce both scenarios. |

## Proposed catch-up interface

`GET /boards/{boardId}/catch-up?afterSequence=N` returns the committed head and up to 100 events in ascending sequence, each carrying sequence, type, and payload. Events are strictly after N and no later than the reported head. Head and page come from one consistent database view. `/boards/{boardId}/events` remains SSE. The Java client starts at zero, checks on ready/notices and every two seconds, and applies only contiguous events. Final JSON field names and the browser initialization/reconciliation details are resolved in P05-M01/P05-M02 before implementation. Update the API reference only when the contract is implemented.
