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
| P07-M01-T01 | completed | Approve shape identity, event schemas/versioning, move/delete conflict rules, authorship, and compatibility for existing StrokeAdded events. |
| P07-M01-T02 | completed | Extend replay, snapshots, forks, catch-up, authorization, and idempotency to the approved event types with migration fixtures. |

**Owner decision on 12 December 2026.** Stable IDs and versioned shape events preserve the earlier stroke contract. The last committed move sets the position. Moves after delete or clear are rejected before a sequence is reserved. Retry lookup runs before object validation. [ADR 0011](../adr/0011-identify-and-replay-board-objects.md)

**Acceptance and validation.** Old strokes and new shapes replay together. Full replay equals snapshots plus tail, including moves/deletes. Concurrent conflicting actions converge deterministically and viewer mutations fail.

**Initial regression.** `StrokeSaveReloadTest.movingADeletedObjectRejectsTheEditWithoutAdvancingTheBoard` expected `409` and got `404` before the new endpoint existed.

**Verification paths.** `BoardEventStoreTest.lastCommittedMoveWinsAcrossReplaySnapshotAndFork` orders two moves on real PostgreSQL, verifies one snapshot tail, and edits the child independently. The legacy snapshot fixture verifies fallback and regeneration with stable IDs. `StrokeSaveReloadTest` covers denied viewer edits, catch-up over SSE, schema version, author recording, clear, and retry. The browser test moves an existing stroke and reads its original version in History. Run the named classes in IntelliJ with JDK 21 and Docker, or use Maven verify and the frontend end-to-end suite.

**Local results on 12 December 2026.** Maven verify passed 58 tests with zero Checkstyle violations. All 18 browser tests passed with installed Chrome and disposable PostgreSQL. The separate P5-D3 opt-in check confirmed equal drawings and 1,000 versus 100 fetched event rows. Its new-format snapshot path was slower on this fixture at 11.850 ms median versus 6.814 ms for full replay.

[Object identity and replay design](../adr/0011-identify-and-replay-board-objects.md)

<a id="p07-m02"></a>

## P07-M02 — Additional drawing and editing tools

Dependencies — P07-M01.

| Task | State | Work and deliverable |
| --- | --- | --- |
| P07-M02-T01 | completed | Create rectangles, ellipses, and text through the canvas and the versioned shape command. |
| P07-M02-T02 | completed | Select the topmost object, move it by dragging, or delete it with a button or the Delete key. The save queue handles lost receipts and competing deletes. |
| P07-M02-T03 | completed | Anchor Ctrl+wheel at the pointer and the zoom buttons at the viewport center. Clamp to 50%–400% of the responsive fit. Reset view restores the camera. Touch pinch zoom is deferred. |

**Technical approach and trade-offs.** Reuse Konva rendering and established input transforms. Treat edits as immutable events and keep user feedback responsive through the ordered save mechanism.

**Acceptance and validation.** Each tool persists, broadcasts, replays, and forks correctly. Move/delete preserve earlier history. Keyboard and pointer actions respect editor/viewer roles.

For zoom, verify that existing ink keeps its world geometry, new pointer input still saves the intended world coordinates at each scale, and zoom alone leaves the board version unchanged. Exercise keyboard controls and Reset view in live and historical views at desktop and narrow sizes.

**Evidence.** The initial browser check failed waiting for the Rectangle tool. All 21 browser tests passed locally on 12 December 2026 with Chrome and disposable PostgreSQL. The new scenarios cover creating all three shapes, receiving them in a live viewer, restoring them in a History fork, topmost selection, a same-key retry after a lost move receipt, an HTTP 409 on a move after a competing delete, earlier History, and keyboard delete. The zoom scenario checks rendered ink at anchored positions, persisted world coordinates after zoom, an unchanged board version from zoom alone, and button zoom and reset by keyboard and touch in live and History.

Run `WHITEBOARD_E2E_BROWSER=chrome npm --prefix frontend run test:e2e` with Docker and Google Chrome. Append `-- --grep 'draws rectangle|selects the topmost|anchors Ctrl-wheel'` for the three milestone scenarios. [ADR 0012](../adr/0012-canvas-gestures-and-camera-zoom.md)

The backend regression run, `./backend/mvnw -f backend/pom.xml -B verify`, passed 58 tests with three opt-in checks skipped and zero Checkstyle violations.

<a id="p07-m03"></a>

## P07-M03 — Activity and per-user undo/redo

Dependencies — P07-M01..M02.

| Task | State | Work and deliverable |
| --- | --- | --- |
| P07-M03-T01 | completed | Approved per-user undo and redo, conflict without skipping, clear as a boundary, and legacy attribution. See ADR 0013. |
| P07-M03-T02 | completed | Implement compensating events, activity history, and browser controls with permission and replay checks. |

**Technical approach and trade-offs.** Undo appends compensating events. It preserves the event log and historical versions. Activity identifies actor, action, and time without fabricating authors for legacy rows that lack them.

**Acceptance and validation.** Undo/redo after concurrent edits follows approved rules, preserves history and forks, and stays idempotent. Activity matches committed actions and handles unknown legacy attribution explicitly.

**First check.** The two-editor HTTP test expected 409 when Maya tried to undo a move after Lee moved the same object. It returned 404 before the endpoint existed. With compensation available it returns 409 and keeps Lee's position and the committed head.

**Verification paths.** Run `StrokeSaveReloadTest` and `BoardEventStoreTest` in IntelliJ with JDK 21 and Docker, or use `./backend/mvnw -f backend/pom.xml -B verify`. The tests cover foreign edits, viewer permissions, SSE, same-key retries, original layer order, snapshot and fork equivalence, redo invalidation, clear, and paginated attribution. Run `WHITEBOARD_E2E_BROWSER=chrome npm --prefix frontend run test:e2e -- --grep 'retries a committed undo'` with installed Chrome and Docker for the lost-response browser case.

**Browser results.** All 22 tests passed locally with Chrome and disposable PostgreSQL. The new test drops a committed Undo response, retries the same key, reloads, redoes, opens Activity as a viewer, and reads the intermediate version in History. The first full-flow check exposed a menu that still overlaid History after Activity closed. The workspace now closes the menu when opening Activity.

**Backend results.** Maven verify passed 62 tests with three opt-in checks skipped and zero Checkstyle violations. The Java watcher applied compensation over HTTP and SSE against PostgreSQL, and the PostgreSQL and Redis cross-instance suite passed its standard checks.

[ADR 0013](../adr/0013-compensate-board-actions-per-user.md)

<a id="p07-m04"></a>

## P07-M04 — Whiteboard editing and navigation

Dependencies — P07-M01..M03 and P08-M01.

| Task | State | Work and deliverable |
| --- | --- | --- |
| P07-M04-T01 | completed | Open in Select mode, draw collaborator arrows, fix workspace menu alignment, pan on scroll, and preserve pointer-anchored zoom. |
| P07-M04-T02 | completed | Place multiline text directly on the board with matching draft and saved geometry. |
| P07-M04-T03 | completed | Make new geometries outlines, add fill and center rotation, and preserve collaboration, undo, History, and forks. |
| P07-M04-T04 | completed | Smooth newly captured pen paths and preserve existing ink. |

**Acceptance and validation.** Scroll pans on both available axes without changing the board head. Ctrl+scroll keeps the world point under the pointer fixed. In-place text preserves line breaks and the placement transform. Hollow centers allow selecting objects underneath. Fill and rotation replay identically from events and snapshots, work across sessions, respect viewer and undo rules, and remain independent in forks. A gentle bend becomes smoother while dots, sharp corners, and earlier ink keep their appearance. [Workspace design](../design/workspace.md) · [ADR 0018](../adr/0018-save-shape-appearance-edits.md)

**Initial checks.** Chromium reported Select was not pressed on board entry. The backend reducer rejected the new appearance events before support was added.

**Backend verification.** `./backend/mvnw -f backend/pom.xml -B verify` passed with 79 tests, six skipped cases, and zero Checkstyle violations. `StrokeSaveReloadTest` covers the API schema, viewer rejection, idempotency, and live delivery. `BoardEventStoreTest` checks same-object undo conflicts, snapshot replay, and independent forks. Run either class from IntelliJ with JDK 21 and Docker.

**Browser verification.** Chromium passed all 27 Redis-backed cases with the PostgreSQL-only case skipped. A separate PostgreSQL-only run passed the fallback and shape appearance cases. An earlier run intermittently failed to save a stroke after returning from History. The focused and full diagnostic reruns passed without reproducing it. The clean build passed after removing temporary logging, and the final browser rerun was interrupted. A physical mouse and touchpad check remains pending.

**Integration.** [PR #36](https://github.com/mee-lan/mr-white/pull/36) merged as `d14169c`. The physical mouse and touchpad check remains pending. [Devlog](../devlog/2026-12-26-whiteboard-editing.md)

<a id="p07-m05"></a>

## P07-M05 — Toolbar and drawing follow-up

Depends on merged P07-M04 and the live presence contract from P08-M01.

| Task | State | Work and deliverable |
| --- | --- | --- |
| P07-M05-T01 | review | Add header collaborator badges and overflow. Move undo and redo to the header and give live editors matching keyboard shortcuts. |
| P07-M05-T02 | review | Persist drawing styles, add diamond editing and replay, and return to Select after valid shape placement. |
| P07-M05-T03 | review | Reproduce and fix the held-pen flicker. Verify the dot, active line, release, and cancellation during collaborator updates. |

**Initial checks.** Chromium could not find a collaborator badge in the header. The Diamond API test expected HTTP 201 and received HTTP 400 from the earlier build.

**Acceptance.** Every online account can be found from the header. Board shortcuts use the same permissions and queue rules as the buttons and leave native text undo available. A styled diamond looks the same when saved, replayed from a snapshot, and forked at that version. A canceled shape remains on its drawing tool, and a successful placement returns to Select.

**Pen investigation.** The preview line received an empty React `points` array on each render while the gesture wrote directly to the same Konva attribute. Chromium showed populated draft samples with an empty Konva line, then saved the stroke normally on release. In an isolated A/B run, the original cleared the line four times. Omitting the React `points` prop held the ink through the collaborator update with zero resets. The fix gives the gesture sole ownership of the preview points. The regression observed zero alpha mid-stroke before the fix and checks that the dot and line remain visible during collaborator updates, release saves the stroke, and cancellation clears the draft. All six focused Chromium drawing checks passed with Redis. The full browser rerun after the fix passed 30 cases with only the PostgreSQL-only case skipped. The earlier post-History write failure did not recur in this run. [Reproduction](../devlog/2026-12-26-whiteboard-toolbar.md#pen-preview-flicker)

**Verification.** Maven verify passed 79 tests with six skipped and zero Checkstyle violations. The six focused header cases passed in Chromium with Redis. Three clean PostgreSQL-only cases passed, covering the Redis-free fallback, Diamond rotation and fork, and drawing-style persistence. The full Redis-backed rerun passed 28 cases with one skipped and one failed. The existing zoom test reproduced the P07-M04 save failure after returning from History. Temporary diagnostics recorded an HTTP 403 on that stroke write. Both new drawing scenarios passed in the same run. The diagnostics were removed from the feature branch.

**Next action.** Review the follow-up commits. Track the separate post-History write failure before claiming a clean full-browser run. Run `StrokeSaveReloadTest` and `BoardEventStoreTest` in IntelliJ with JDK 21 and Docker to exercise the Diamond API, authorization, snapshot, and fork behavior.

## Phase completion and exclusions

Complete when all required tasks meet their milestone acceptance and the [shared Definition of Done](../README.md#definition-of-done). Deliverables are the working increments above, regression evidence, updated API/setup/design references where affected, and recorded decisions.

Excluded — CRDT/OT implementation, per-field conflict resolution, and destructive event-history rewriting.

## Decisions and next action

The first three Phase 07 milestones integrated on 12 December 2026 in [PR #22](https://github.com/mee-lan/mr-white/pull/22). GitHub confirmed merge commit [`9046b60`](https://github.com/mee-lan/mr-white/commit/9046b608fff3a19ac29634ba25d64f28ac69951a) on `main` and successful CI for Phase 07 head `9a6e961`. P08–P09 later integrated. The owner approved P07-M04 as a follow-up. The [Phase 10 plan](10-release-and-operations.md#p10-m02) records the completed Azure rehearsal and its review status.

## Change record

| Date | Change | Reason and evidence |
| --- | --- | --- |
| 2026-12-07 | Establish P07 milestone IDs and this phase ledger. | Owner-approved consolidation. See [migration record](../devlog/documentation-consolidation.md). |
| 2026-12-08 | Assign board zoom to P07-M02-T03. | Follow-up to the [P04-M02 camera milestone](04-browser-workspace.md#p04-m02). |
| 2026-12-12 | Approve object identity, event versioning, and move conflicts. | [ADR 0011](../adr/0011-identify-and-replay-board-objects.md) |
| 2026-12-12 | Verify mixed replay, versioned catch-up, and concurrent edit ordering. | [P07-M01 evidence](#p07-m01) |
| 2026-12-12 | Approve pointer and viewport zoom anchors and defer touch pinch. | [ADR 0012](../adr/0012-canvas-gestures-and-camera-zoom.md) |
| 2026-12-12 | Approve per-user compensation, clear as a boundary, and conflict without skipping. | [ADR 0013](../adr/0013-compensate-board-actions-per-user.md) |
| 2026-12-12 | Verify compensation, activity, and replay across the browser and backend suites. | [P07-M03 evidence](#p07-m03) |
| 2026-12-13 | Verify Phase 07 integration and close its tasks. | [PR #22](https://github.com/mee-lan/mr-white/pull/22) merged at `9046b60`. |
| 2026-12-26 | Authorize the editing and navigation follow-up. | [P07-M04](#p07-m04) |
| 2026-12-26 | Authorize header and drawing changes plus the pen flicker investigation. | [P07-M05](#p07-m05) |
