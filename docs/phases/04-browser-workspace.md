# Phase 04 — Browser workspace

[Roadmap](../../PLAN.md) · [Workflow and Definition of Done](../README.md)

## Objectives and prerequisites

Deliver a responsive single-instance browser journey for drawing, history, and independent forks.

Prerequisites — Phases 01–03. Approved Slate frost design references are in docs/design/.

## Execution

Task order below follows dependencies within this phase. Status is maintained here. Completed entries describe integrated evidence, and historical test results are explicitly labeled.

<a id="p04-m01"></a>

## P04-M01 — Live drawing, History, and save queue

Dependencies — P03-M03.

| Task | State | Work and deliverable |
| --- | --- | --- |
| P04-M01-T01 | completed | Deliver the React/Konva workspace, viewer access, pinned History, Return to live, ordered saves, and same-key retry. |

**Technical approach and trade-offs.** React/TypeScript/Vite host the UI, Konva renders strokes, and Spring serves the built assets. The queue retains solid strokes while saving and keeps the pen available. It is in-memory per tab. Delayed saves show one notice after two seconds.

**Acceptance and validation.** Mouse/touch drawing persists and reaches a viewer. Replay stays pinned during updates and ignores superseded reads. Delayed saves allow another stroke. Lost response retry preserves order and commits each stroke once.

**Evidence or first check.** PR #11 merged as 22f624b. Historical verification recorded four Chromium checks through both Spring and Vite, plus TypeScript/build. See frontend/e2e/live-board.spec.ts and frontend/README.md.

<a id="p04-m02"></a>

## P04-M02 — Full-viewport canvas and panning

Dependencies — P04-M01.

| Task | State | Work and deliverable |
| --- | --- | --- |
| P04-M02-T01 | completed | Agree world/view coordinates, pan controls for mouse/keyboard/touch, zoom scope, reset-view behavior, and view persistence. Record the interaction specification and acceptance examples. |
| P04-M02-T02 | completed | Add failing browser checks for drawing at viewport edges, transformed coordinates, and pan gestures. Implement the agreed viewport transform. |
| P04-M02-T03 | completed | Verify resize, themes, touch cancellation, replay, save queue, and existing-stroke compatibility. |
| P04-M02-T04 | completed | Use icons for Hand and Reset view, and add confirmed, editor-only shared clearing with historical reads preserved. |

[PR #13](https://github.com/mee-lan/mr-white/pull/13) merged at `34e580e` after the Java 21 Maven check passed.

**Technical approach and trade-offs.** Use a viewport over world coordinates. The camera transform positions ink on screen and its inverse maps pointer input to world points. Fit the original 1440 × 900 frame at startup, Reset view, and reload. On resize, recompute the fit around the current world center. The starting frame preserves existing stroke placement and proportions while the canvas extends in all directions.

**Acceptance and validation.** Draw beyond the former boundary, pan away/back, reload, and verify the stroke’s stored points. Panning creates no stroke. History overlays do not shift the mapping. Existing strokes render correctly at desktop and narrow sizes.

**Evidence.** On the baseline, the four existing Chrome journeys passed. The three new checks failed against the old canvas. The edge drag at viewport y = 120 on a 390 × 844 screen left the board at version 0. The pan journeys stopped at the missing focusable canvas and Hand control. Once the transform was in place, the edge drag saved negative world y coordinates and rendered from the authoritative data after reload. The touch check also exposed taps that ended without a click after canvas gestures. The canvas and theme controls now use the same touch activation handling as save retry.

Seven Playwright checks passed through Spring and seven through the Vite proxy using installed Chrome and disposable PostgreSQL. The Vite run used a temporary port override because 5173 was occupied. TypeScript, the production build, and whitespace checks passed. The browser checks covered the camera in live and replay, signed points and stroke compatibility, resize, both themes, emulated touch and cancellation, viewer write denial, and a pan during a delayed save. The desktop light and narrow dark screenshots were inspected. See the [viewport devlog](../devlog/2026-12-08-viewport-panning.md) and [browser run commands](../../frontend/README.md#verify-the-browser-flow).

**T01 refinement, 8 December 2026.** PR #12 is integrated at `9e54313`. On that baseline the canvas filled the viewport visually, while input and ink were bounded by the centered 1440 × 900 rectangle. The existing browser suite verified the narrow-screen fit, drawing, replay, permissions, and delayed or uncertain saves. The stroke endpoint already accepted finite signed coordinates.

At a 1:1 starting scale, dragging 200 px right moves ink at world `(100, 100)` to viewport `(300, 100)`. A new point at that viewport position still saves as `(100, 100)`. Verify that drawing in the former narrow-screen margin saves outside the old bounds and still renders after reload. Verify that panning moves ink and preserves the board sequence.

The owner approved a selectable Hand tool for mouse and one-finger drag, Space-drag for temporary mouse panning, and arrow keys when the canvas has focus. Viewers and historical views can drag to pan. Reset view restores the initial responsive frame. The camera stays in memory for the open board across History and live transitions, and starts at the default frame on reload. User-controlled zoom is deferred. See the [workspace specification](../design/workspace.md#canvas-navigation).

Deferred board zoom is tracked in [P07-M02-T03](07-drawing-and-history-tools.md#p07-m02).

**T04 follow-up.** The owner requested icon controls and approved a shared clear that preserves earlier versions. This brings an ordered clear event forward from the broader editing work in Phase 07. The first icon check failed because Hand rendered only text. The first backend clear check got 404 for the missing route. Maven Wrapper verification passed all 33 tests, and eight Chrome checks passed through Spring and through Vite with a local port override. The checks cover cancellation and focus, live propagation, role enforcement, same-key retry, snapshots, and forks. The narrow confirmation screenshot was inspected. [ADR 0005](../adr/0005-clear-board-as-an-event.md)

<a id="p04-m03"></a>

## P04-M03 — Browser fork flow and lineage

Dependencies — P04-M02 and P03-M02.

| Task | State | Work and deliverable |
| --- | --- | --- |
| P04-M03-T01 | completed | Refine the additive parentBoardId/forkedAtSequence read contract and fork confirmation behavior, including uncertain outcomes. |
| P04-M03-T02 | completed | Add server contract coverage, lineage fields, editor fork confirmation, child navigation, and lineage disclosure. |
| P04-M03-T03 | completed | Verify fork at 0, prior version, and head, parent independence, viewer denial, focus, and lost-response behavior. |

[PR #14](https://github.com/mee-lan/mr-white/pull/14) merged at `58c0e90` after the Java 21 Maven check passed.

**Technical approach and trade-offs.** Use the existing fork endpoint. A successful response opens the child. An uncertain result preserves history and explains that a child may exist. Automatic fork retry requires a separate idempotency decision. Keep one History rail until an authorized child-list contract is agreed.

**Acceptance and validation.** Child contains source strokes and displays its origin. Editing it leaves parent state intact. Viewers cannot fork through UI or direct requests. Dialog focus is contained and restored. API docs and Swagger reflect additive read fields.

**Evidence.** The initial browser check stopped at the missing **Fork this version** control. The initial server check failed because the board response had no lineage fields. The new HTTP contract check covers a root board, a fork at version zero, a child-only viewer, and the same viewer after gaining parent membership. [Lineage decision](../adr/0006-protect-fork-lineage.md)

Maven Wrapper verification passed 34 tests and Checkstyle. Nine Chrome checks passed through Spring and nine through Vite with disposable PostgreSQL. The expanded fork check passed through both paths, including a rejected request followed by a lost response, version zero and prior-version navigation, lineage after reload, and independent edits. The narrow confirmation screenshot was inspected. [Browser forks devlog](../devlog/2026-12-08-browser-forks.md)

**T01 preparation.** The current API already forks version 0, rejects invalid cutoffs and viewer writes, and gives the created child an independent event history. For the first browser check, have an editor view version 1 of a board at version 3, confirm a fork, and verify that the child opens with only version 1's ink. Add a stroke to the child and verify that the parent stays at version 3. The lineage disclosure on the child should survive reload. See [the fork endpoint](../api.md#fork-a-board).

The owner approved returning `parentBoardId` and `forkedAtSequence` together when the child reader can also read the parent. Readers with access to the child alone receive null lineage fields. Keep the existing lost-response behavior. The editor stays on the selected parent version and sees that a child may have been created, since a second submit can create another child.

<a id="p04-m04"></a>

## P04-M04 — Browser quality and continuous integration

Dependencies — P04-M01..M03.

| Task | State | Work and deliverable |
| --- | --- | --- |
| P04-M04-T01 | review | Exercise two editors, viewer access, keyboard focus, touch, both themes, narrow layout, errors, and the complete draw/replay/fork journey. |
| P04-M04-T02 | review | Integrate frontend build and meaningful browser checks into PR CI with real PostgreSQL and reproducible browser tooling. |

**Technical approach and trade-offs.** Use Playwright and isolated editor profiles against disposable PostgreSQL. Hold both draw requests until the two browser sessions have submitted them. Verify the committed sequence and both canvases after release. Use the server integration tests to prove database lock contention. Put the browser suite in a separate PR job so frontend and backend failures are identifiable.

**Acceptance and validation.** A fresh checkout and CI exercise the complete journey. Two-editor browser collaboration is explicitly tested. Record remaining presenter playback uncertainty separately from browser results.

**Evidence.** The previous configuration ignored alternate test ports and used 5173 even when a server occupied it. The runner now accepts alternate Spring and Vite ports and starts its own servers. The browser job uses the existing PostgreSQL test runner, the npm lockfile, and Chromium installed by Playwright. [Browser run commands](../../frontend/README.md#verify-the-browser-flow)

Ten Playwright checks passed from a fresh source copy with `npm ci`, Playwright Chromium, and disposable PostgreSQL. The suite passed through Spring and through Vite with overridden ports. The two-editor check confirmed separate pending ink, consecutive receipts, and live convergence on both saved strokes. Desktop light and narrow dark screenshots were reviewed against the workspace specification. Figma presenter playback remains unverified. The milestone PR records hosted job results separately. [Browser CI devlog](../devlog/2026-12-08-browser-quality-ci.md)

## Phase completion and exclusions

Complete when all required tasks meet their milestone acceptance and the [shared Definition of Done](../README.md#definition-of-done). Deliverables are the working increments above, regression evidence, updated API/setup/design references where affected, and recorded decisions.

Excluded — Additional drawing tools, offline durable queues, account onboarding, and distributed catch-up.

## Decisions and next action

P04-M04 is ready for review. After integration, P05-M01-T01 reviews the durable catch-up contract and builds the missing-final-notice regression harness.

## Change record

| Date | Change | Reason and evidence |
| --- | --- | --- |
| 2026-12-07 | Establish P04 milestone IDs and this phase ledger. | Owner-approved consolidation. See [migration record](../devlog/documentation-consolidation.md). |
| 2026-12-08 | Approve viewport controls and verify P04-M02 on the feature branch. | [Workspace specification](../design/workspace.md#canvas-navigation) and [viewport devlog](../devlog/2026-12-08-viewport-panning.md). |
| 2026-12-08 | Integrate P04-M02 and verify browser forks on the feature branch. | [PR #13](https://github.com/mee-lan/mr-white/pull/13) and [browser forks devlog](../devlog/2026-12-08-browser-forks.md). |
| 2026-12-08 | Integrate P04-M03 and start browser quality and CI. | [PR #14](https://github.com/mee-lan/mr-white/pull/14). |
