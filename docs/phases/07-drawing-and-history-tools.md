# Phase 07 — Drawing and history tools

[Roadmap](../../PLAN.md) · [Workflow and Definition of Done](../README.md)

## Objectives and prerequisites

Extend the immutable history model to richer editing, activity, and compensating undo/redo.

Prerequisites — P03 replay/snapshots/forks, P04 canvas, P05 recovery, and P06 stable identities.

## Execution

Task order below follows dependencies within this phase. Status is maintained here. Completed entries describe integrated evidence, and historical test results are explicitly labeled.

<a id="p07-m01"></a>

## P07-M01 — Evolve event model and invariants

Dependencies — Phases 03–06.

| Task | State | Work and deliverable |
| --- | --- | --- |
| P07-M01-T01 | review | Approve shape identity, event schemas/versioning, move/delete conflict rules, authorship, and compatibility for existing StrokeAdded events. |
| P07-M01-T02 | review | Extend replay, snapshots, forks, catch-up, authorization, and idempotency to the approved event types with migration fixtures. |

**Owner decision on 12 December 2026.** Stable IDs and versioned shape events preserve the earlier stroke contract. The last committed move sets the position. Moves after delete or clear are rejected before a sequence is reserved. Retry lookup runs before object validation. [ADR 0011](../adr/0011-identify-and-replay-board-objects.md)

**Acceptance and validation.** Old strokes and new shapes replay together. Full replay equals snapshots plus tail, including moves/deletes. Concurrent conflicting actions converge deterministically and viewer mutations fail.

**Initial regression.** `StrokeSaveReloadTest.movingADeletedObjectRejectsTheEditWithoutAdvancingTheBoard` expected `409` and got `404` before the new endpoint existed.

**Verification paths.** `BoardEventStoreTest.lastCommittedMoveWinsAcrossReplaySnapshotAndFork` orders two moves on real PostgreSQL, verifies one snapshot tail, and edits the child independently. The legacy snapshot fixture verifies fallback and regeneration with stable IDs. `StrokeSaveReloadTest` covers denied viewer edits, catch-up over SSE, schema version, author recording, clear, and retry. The browser test moves an existing stroke and reads its original version in History. Run the named classes in IntelliJ with JDK 21 and Docker, or use Maven verify and the frontend end-to-end suite.

**Local results on 12 December 2026.** Maven verify passed 58 tests with zero Checkstyle violations. All 18 browser tests passed with installed Chrome and disposable PostgreSQL. The separate P5-D3 opt-in check confirmed equal drawings and 1,000 versus 100 fetched event rows. Its new-format snapshot path was slower on this fixture at 11.850 ms median versus 6.814 ms for full replay.

[Learning README on stable IDs, order, and replay](../learning/p07-m01-drawing-events/README.md)

<a id="p07-m02"></a>

## P07-M02 — Additional drawing and editing tools

Dependencies — P07-M01.

| Task | State | Work and deliverable |
| --- | --- | --- |
| P07-M02-T01 | backlog | Implement rectangle, ellipse, and text creation as individual testable browser/API increments. |
| P07-M02-T02 | backlog | Implement selection, move, and delete with camera-aware input and history/recovery coverage. |
| P07-M02-T03 | backlog | Add accessible Zoom in and Zoom out controls to the board camera and extend Reset view to restore the default framing. Decide zoom bounds, the zoom anchor, and whether wheel or pinch gestures belong in the first release. |

**Technical approach and trade-offs.** Reuse Konva rendering and established input transforms. Treat edits as immutable events and keep user feedback responsive through the ordered save mechanism.

**Acceptance and validation.** Each tool persists, broadcasts, replays, and forks correctly. Move/delete preserve earlier history. Keyboard and pointer actions respect editor/viewer roles.

For zoom, verify that existing ink keeps its world geometry, new pointer input still saves the intended world coordinates at each scale, and zoom alone leaves the board version unchanged. Exercise keyboard controls and Reset view in live and historical views at desktop and narrow sizes.

**Evidence or first check.** Create one browser acceptance scenario per capability and a two-client conflict scenario for editing.

<a id="p07-m03"></a>

## P07-M03 — Activity and per-user undo/redo

Dependencies — P07-M01..M02.

| Task | State | Work and deliverable |
| --- | --- | --- |
| P07-M03-T01 | backlog | Approve which actions a user can undo, intervening-edit behavior, redo invalidation, and attribution of legacy events. |
| P07-M03-T02 | backlog | Implement compensating events, activity history, and browser controls with permission and replay checks. |

**Technical approach and trade-offs.** Undo appends compensating events. It preserves the event log and historical versions. Activity identifies actor, action, and time without fabricating authors for legacy rows that lack them.

**Acceptance and validation.** Undo/redo after concurrent edits follows approved rules, preserves history and forks, and stays idempotent. Activity matches committed actions and handles unknown legacy attribution explicitly.

**Evidence or first check.** Test interleaved users, move/delete combinations, failed retries, reload, and snapshot equivalence after compensation.

## Phase completion and exclusions

Complete when all required tasks meet their milestone acceptance and the [shared Definition of Done](../README.md#definition-of-done). Deliverables are the working increments above, regression evidence, updated API/setup/design references where affected, and recorded decisions.

Excluded — CRDT/OT implementation, per-field conflict resolution, and destructive event-history rewriting.

## Decisions and next action

P07-M01 is in local review. Next is the drawing tools milestone.

## Change record

| Date | Change | Reason and evidence |
| --- | --- | --- |
| 2026-12-07 | Establish P07 milestone IDs and this phase ledger. | Owner-approved consolidation. See [migration record](../devlog/documentation-consolidation.md). |
| 2026-12-08 | Assign board zoom to P07-M02-T03. | Follow-up to the [P04-M02 camera milestone](04-browser-workspace.md#p04-m02). |
| 2026-12-12 | Approve object identity, event versioning, and move conflicts. | [ADR 0011](../adr/0011-identify-and-replay-board-objects.md) |
| 2026-12-12 | Verify mixed replay, versioned catch-up, and concurrent edit ordering. | [P07-M01 evidence](#p07-m01) |
