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
| P07-M01-T01 | backlog | Approve shape identity, event schemas/versioning, move/delete conflict rules, authorship, and compatibility for existing StrokeAdded events. |
| P07-M01-T02 | backlog | Extend replay, snapshots, forks, catch-up, authorization, and idempotency to the approved event types with migration fixtures. |

**Technical approach and trade-offs.** Sequence order remains authoritative. P04-M02 introduces the ordered `BoardCleared` event. Extend replay and snapshots for additional drawing tools so their objects also respect that cutoff. Last-write-wins and tombstones for individual edits need owner approval. Historical snapshots and copied fork events must preserve equivalent state. [ADR 0005](../adr/0005-clear-board-as-an-event.md)

**Acceptance and validation.** Old strokes and new shapes replay together. Full replay equals snapshots plus tail, including moves/deletes. Concurrent conflicting actions converge deterministically and viewer mutations fail.

**Evidence or first check.** Write invariant tests before implementation, including moving an already deleted shape and retrying accepted mutations.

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

Event and undo semantics are owner decisions in P07-M01-T01 and P07-M03-T01. Refine each tool increment before marking it ready.

## Change record

| Date | Change | Reason and evidence |
| --- | --- | --- |
| 2026-12-07 | Establish P07 milestone IDs and this phase ledger. | Owner-approved consolidation. See [migration record](../devlog/documentation-consolidation.md). |
| 2026-12-08 | Assign board zoom to P07-M02-T03. | Follow-up to the [P04-M02 camera milestone](04-browser-workspace.md#p04-m02). |
