# Phase 03 — Replay, forks, and snapshots

[Roadmap](../../PLAN.md) · [Workflow and Definition of Done](../README.md)

## Objectives and prerequisites

Read any committed version, fork independently, and accelerate replay while preserving ordered state.

Prerequisites — Phase 02.

## Execution

Task order below follows dependencies within this phase. Status is maintained here. Completed entries describe integrated evidence, and historical test results are explicitly labeled.

<a id="p03-m01"></a>

## P03-M01 — Historical board reads

Dependencies — P02-M01..M02.

| Task | State | Work and deliverable |
| --- | --- | --- |
| P03-M01-T01 | completed | Implement inclusive atSequence reads, role/head/displayed metadata, and document the generated API contract. |

**Technical approach and trade-offs.** The read query obtains role, head, cutoff, and stroke state in one database statement. Version 0 is empty.

**Acceptance and validation.** Historical state excludes later strokes. Invalid and future versions preserve documented 400/404 behavior. Viewer reads include role and both sequences. Swagger UI and OpenAPI expose the tested routes and headers.

**Evidence or first check.** PRs #6 and #10. StrokeSaveReloadTest historical, metadata, and publishesTheBoardOpenApiContractAndSwaggerUi cases. Historical Maven result after PR #10 preparation was 32 passing tests and Checkstyle.

<a id="p03-m02"></a>

## P03-M02 — Independent backend forks

Dependencies — P03-M01.

| Task | State | Work and deliverable |
| --- | --- | --- |
| P03-M02-T01 | completed | Copy events through a cutoff with child lineage and creator membership in one transaction. |

**Technical approach and trade-offs.** The child retains inherited sequence numbers and then advances independently. Only its creator receives initial access. Fork creation has no idempotency key.

**Acceptance and validation.** Fork at 0 and a prior version. Edit parent and child independently, deny viewer forks, and reject invalid/future cutoffs.

**Evidence or first check.** PR #7. StrokeSaveReloadTest.forksAnEarlierBoardAndKeepsSubsequentEditsIndependent and related cutoff/permission cases.

<a id="p03-m03"></a>

## P03-M03 — Manual snapshots and replay equivalence

Dependencies — P03-M01..M02.

| Task | State | Work and deliverable |
| --- | --- | --- |
| P03-M03-T01 | completed | Generate boundary snapshots and reconstruct from the newest eligible snapshot plus its event tail. |

**Technical approach and trade-offs.** Snapshots store ordered stroke values. Generation is explicit and repeatable. Replay falls back to full history if no snapshot qualifies.

**Acceptance and validation.** P5-S1 through P5-S4 below. At version 2 use snapshot 2 with zero event rows. At version 3 read only event 3. Check state equality and queried event sequences independently.

**Evidence or first check.** PR #10. BoardEventStoreTest.reconstructsHistoryFromSnapshotAndOnlyTheRequiredTail, usesTheNewestEligibleSnapshotForTheRequestedBoard, and generatesAnEquivalentSnapshotOnceAtACommittedBoundary. Root README documents the manual command and IntelliJ entry point.

## Phase completion and exclusions

Complete when all required tasks meet their milestone acceptance and the [shared Definition of Done](../README.md#definition-of-done). Deliverables are the working increments above, regression evidence, updated API/setup/design references where affected, and recorded decisions.

Excluded — Automatic snapshot scheduling, event compaction, and browser fork UI.

## Decisions and next action

None required for the recorded baseline.

## Change record

| Date | Change | Reason and evidence |
| --- | --- | --- |
| 2026-12-07 | Establish P03 milestone IDs and this phase ledger. | Owner-approved consolidation. See [migration record](../devlog/documentation-consolidation.md). |

## Legacy acceptance cross-reference

These requirement IDs retain their original meaning after phase reorganization.

| ID | Acceptance requirement |
| --- | --- |
| P5-S1 | An explicit local run can generate a snapshot for a positive event-count boundary at or below the committed head. With interval `2`, cutoff `2` succeeds once the board reaches `2`. With the same interval, cutoff `3` is rejected. A cutoff beyond the committed head is rejected. Repeating a successful run leaves one equivalent snapshot for that board and cutoff. |
| P5-S2 | With strokes `1`, `2`, and `3` and only a snapshot at `2`, reads at `0` and `1` replay from the beginning, `2` uses the snapshot with an empty tail, and `3` and latest apply only event `3` after the snapshot. Compare each result to full replay by ordered stroke values. Separately assert which event sequences the read uses. |
| P5-S3 | On a board with snapshots at `2` and `4` and a head at `5`, a read at `3` uses snapshot `2`, while a read at `5` uses snapshot `4`. A snapshot for another board is ineligible. |
| P5-S4 | Board reads retain their existing response and membership checks. Version `0` returns an empty board, and requesting a version beyond the head returns `404`. A fork with no snapshot reads its own copied history and remains independent of its parent. |
