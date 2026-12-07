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
| P04-M02-T01 | ready | Agree world/view coordinates, pan controls for mouse/keyboard/touch, zoom scope, and reset-view behavior. Record the interaction specification and acceptance examples. |
| P04-M02-T02 | backlog | Add failing browser checks for drawing at viewport edges, transformed coordinates, and pan gestures. Implement the agreed viewport transform. |
| P04-M02-T03 | backlog | Verify resize, themes, touch cancellation, replay, save queue, and existing-stroke compatibility. |

**Technical approach and trade-offs.** Replace the fixed 1440×900 input/clipping boundary with a viewport over board coordinates. A camera transform maps input to stored points. View movement must preserve saved geometry. Decide whether zoom ships here before implementation.

**Acceptance and validation.** Draw beyond the former boundary, pan away/back, reload, and verify the stroke’s stored points. Panning creates no stroke. History overlays do not shift the mapping. Existing strokes render correctly at desktop and narrow sizes.

**Evidence or first check.** First check should demonstrate the current clamped/drawing-boundary limitation. Use actual pointer input and authoritative reload assertions.

<a id="p04-m03"></a>

## P04-M03 — Browser fork flow and lineage

Dependencies — P04-M02 and P03-M02.

| Task | State | Work and deliverable |
| --- | --- | --- |
| P04-M03-T01 | backlog | Refine the additive parentBoardId/forkedAtSequence read contract and fork confirmation behavior, including uncertain outcomes. |
| P04-M03-T02 | backlog | Add server contract coverage, lineage fields, editor fork confirmation, child navigation, and lineage disclosure. |
| P04-M03-T03 | backlog | Verify fork at 0, prior version, and head, parent independence, viewer denial, focus, and lost-response behavior. |

**Technical approach and trade-offs.** Use the existing fork endpoint. A successful response opens the child. An uncertain result preserves history and explains that a child may exist. Automatic fork retry requires a separate idempotency decision. Keep one History rail until an authorized child-list contract is agreed.

**Acceptance and validation.** Child contains source strokes and displays its origin. Editing it leaves parent state intact. Viewers cannot fork through UI or direct requests. Dialog focus is contained and restored. API docs and Swagger reflect additive read fields.

**Evidence or first check.** Start with a browser test for the missing fork control and a contract test for absent lineage. Reuse backend fork coverage.

<a id="p04-m04"></a>

## P04-M04 — Browser quality and continuous integration

Dependencies — P04-M01..M03.

| Task | State | Work and deliverable |
| --- | --- | --- |
| P04-M04-T01 | backlog | Exercise two editors, viewer access, keyboard focus, touch, both themes, narrow layout, errors, and the complete draw/replay/fork journey. |
| P04-M04-T02 | backlog | Integrate frontend build and meaningful browser checks into PR CI with real PostgreSQL and reproducible browser tooling. |

**Technical approach and trade-offs.** Use Playwright and existing fixtures. Keep browser and backend checks identifiable. Compare against approved design references while recording accepted differences.

**Acceptance and validation.** A fresh checkout and CI exercise the complete journey. Two-editor browser collaboration is explicitly tested. Record remaining presenter playback uncertainty separately from browser results.

**Evidence or first check.** Current CI runs only Maven. Existing browser tests use Spring port 8085 and optional Vite port 5173. Test harness conflicts must be handled reproducibly when CI is added.

## Phase completion and exclusions

Complete when all required tasks meet their milestone acceptance and the [shared Definition of Done](../README.md#definition-of-done). Deliverables are the working increments above, regression evidence, updated API/setup/design references where affected, and recorded decisions.

Excluded — Additional drawing tools, offline durable queues, account onboarding, and distributed catch-up.

## Decisions and next action

Next action is P04-M02-T01. The owner requested full-viewport infinite-style panning. Gesture details, zoom scope, and view persistence remain to be decided before implementing the transform. Browser forks follow panning, as requested on 7 December 2026.

## Change record

| Date | Change | Reason and evidence |
| --- | --- | --- |
| 2026-12-07 | Establish P04 milestone IDs and this phase ledger. | Owner-approved consolidation. See [migration record](../devlog/documentation-consolidation.md). |
