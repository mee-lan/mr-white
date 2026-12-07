# Phase 5 implementation plan

## Current checkpoint

- **Verified baseline.** Concurrent writes and idempotent retries passed CI and merged in PRs #8 and #9.
- **Design handoff.** [Milestones 00–07](../design/README.md) passed. The [handoff](../design/07-design-to-code.md) records the approved references, browser state, API contracts, and approach. Presenter playback remains unverified.
- **Checkpoint 1 passed.** P5-S1 through P5-S4 passed on PostgreSQL 17. The first test returned the right strokes but failed because version `3` fetched events `1, 2, 3`. After the change, version `2` uses snapshot `2` with no event rows and version `3` fetches only event `3`. Both match full replay by ordered stroke values. `./mvnw -B verify` passed all 30 tests and Checkstyle. Running the [local command](../../README.md#generate-a-local-board-snapshot) twice left one snapshot with two ordered strokes.
- **Board read contract passed.** The owner approved `role`, `headSequence`, and `displayedSequence`. The historical viewer test initially failed on the three missing fields. It now passes with the snapshot-backed version `2` strokes and head `3`. The relocated backend passed Maven verification with 31 tests and Checkstyle. Fork lineage follows with the fork flow.
- **API documentation passed.** The integration check initially received `404` from `/v3/api-docs`. Springdoc now generates the board API spec and serves [Swagger UI](../api.md#use-swagger-ui). Backend verification passed all 32 tests and Checkstyle. Follow the [delivery workflow](../delivery-plan.md#workflow-for-each-issue) to update annotations, examples, and verification checks when the API changes.
- **First browser slice passed.** The initial Chromium check got `404` at `/workspace/{boardId}`. The same route now serves the React and Konva workspace. Both browser checks passed against Spring Boot and PostgreSQL through the Spring-served build and the Vite proxy. Lee sees Maya’s committed stroke exactly once without reloading, sees it after reload, and receives `403` on a direct write with a valid CSRF token. Narrow rendering, keyboard theme switching, touch drawing, and a same-key retry after a lost save response passed. Backend Maven verification passed 32 tests and Checkstyle.
- **History and Return to live passed.** The new browser check initially failed at the missing History control. Chromium now verifies pinned replay from version `0` through the head, keyboard focus and selection, a live update while a viewer remains at version `1`, and Return to live restoring the latest strokes and the editor’s pen. A delayed response for a superseded selection and a failed History read both keep the prior canvas visible. All three browser checks passed through Spring Boot and the Vite proxy.
- **Next checkpoint and owner review.** Review the [local browser walkthrough](../../frontend/README.md#run-the-workspace) for History and Return to live before starting the fork flow.

Keep this section current at each checkpoint handoff. Record what passed, the next checkpoint, and any pending owner decision.

## Phase goal

The phase has two demonstrations. In the browser, two collaborators draw on the same board, revisit its history, and continue on a fork. In the reliability demo, a client recovers committed strokes after a missed notification or an app instance stops. The browser gets its first checkpoint after snapshot replay is verified and before Redis enters the system.

Use the [Phase 5 requirements and acceptance criteria](requirements.md) for backend checks. Their checkpoint headings group the backend work. This plan sets the order across backend and browser work. The [project brief](../project-brief.md) supplies the browser MVP outcomes, and the [delivery plan](../delivery-plan.md) places this phase before staging and release.

## Checkpoints in order

| Checkpoint | What we do | What the owner can verify |
| --- | --- | --- |
| **1. Snapshots and replay** | Store ordered stroke state at a fixed committed sequence boundary. Generate snapshots through a reproducible local run. Read from the newest eligible snapshot plus later events, with full replay when no snapshot qualifies. | On the same board, compare full replay with snapshot replay before, at, and after the snapshot. With a snapshot at `2`, a read at `3` returns the same strokes and reads only event `3` from the log. Run P5-S1 through P5-S4. |
| **2. Frontend design** | Sketch the draw, replay, and fork journey. Agree on the browser stack, how it connects to Spring Boot, and how we’ll test the interface. Check whether the existing API supplies everything the browser needs. | Walk through the sketch as an editor and as a viewer. Explain what each sees in live, historical, saving, and disconnected states. Record the tools and any required API changes before building. |
| **3. Single-instance browser** | Build the minimum browser experience using one Spring Boot instance. Connect drawing and saving, live updates, historical playback, and forking to the existing backend behavior. | Run the two-session browser walkthrough below. Verify the save, history, fork, and permissions before adding multi-instance delivery. |
| **4. Durable catch-up** | Add the authenticated catch-up read. Use the Java HTTP/SSE client to prove cursor handling, paging, and the periodic check on one instance. Then wire the browser to the verified catch-up protocol. | Suppress the final notice without closing the stream or saving another stroke. In the Java test, trigger the periodic check directly and verify the event applies once. In the browser, show that the missing stroke appears without reloading. Run P5-C1 through P5-C4. |
| **5. Redis and failover** | Run two app instances with shared PostgreSQL and Redis. Publish notices after commit and forward them through each instance’s SSE connections. Keep the Java client as the repeatable failure harness. | Watch on B and save through A. Stop the instance serving the Java watcher, recover through the healthy instance, and compare the final state with a fresh read. Retry a committed save and verify the original sequence. Run P5-R1 through P5-R3 and P5-D1 through P5-D2. |
| **6. Evidence and handoff** | Repeat the browser walkthrough, measure replay and recovery, and document the results and limitations. | Record event rows read, replay timing, and separate timings for a missed final notice and an instance stop. Record the workload and local setup so the results can be reproduced. Run P5-D3 through P5-D4. |

## Single-instance browser walkthrough

1. Open the same board in two authenticated browser sessions. Use an editor in one and a viewer in the other. Save a freehand stroke, check that it appears in the second session without a reload, then reload and check that it persists.
2. Draw a second stroke, select the preceding version in History, and confirm that the historical view shows only the first stroke. Return to live and confirm that both strokes appear.
3. Fork the earlier version as an editor. Add a stroke to the fork and verify that the parent board is unchanged.
4. Confirm that the viewer can follow live and historical states. Verify that the backend rejects viewer attempts to save a stroke or create a fork, even if a request bypasses the interface.

## Decisions for the frontend session

Use the [UI design plan](ui-design-plan.md) for the Figma workflow, prototype review, and optional MCP handoff.

- **Interaction and visual design.** Sketch the canvas, history controls, fork flow, and the feedback for an empty board, a pending or failed save, and a lost connection. Decide how keyboard users can operate the controls and how the layout behaves on a smaller screen.
- **Tools and project structure.** Use React, TypeScript, Vite, and Konva through `react-konva`. The first browser slice proposal describes the hosting and browser verification setup.
- **API integration.** Walk through authentication, writes and CSRF, the initial board load, live notices, and recovery. Determine how History gets the committed head and how the browser pairs the initial strokes with their displayed sequence. Review the board read contract before implementing it.
- **Verification.** Define the first browser check, how to reproduce it locally, and what belongs in automated API, interaction, and browser-level tests. Make the two-session walkthrough reproducible before advancing to Redis.

## First browser slice proposal

- Build the React workspace in `frontend/` with TypeScript, CSS, and Vite. The Spring Boot application and its Maven build live in `backend/`. During development, proxy `/boards/**` from Vite to Spring Boot. For the built app, serve the workspace at `/workspace/{boardId}` and its assets from Spring Boot. Use relative API URLs in both modes.
- Use Konva through `react-konva` for freehand rendering on Canvas 2D. Map each saved stroke to a Konva line by flattening the points and passing its color and width. Use a fixed board coordinate space for mouse, pen, and touch. Show the in-progress stroke locally and hand the completed stroke to the existing save flow on release. The board read and event log remain the source for saved strokes, versions, and live updates. Keep controls in React DOM so they can receive keyboard focus. Verify that a stroke drawn at desktop size renders with the same proportions at narrow size, and that touch input follows the same save path. Use the [approved Slate frost handoff](../design/07-design-to-code.md) for the workspace layout.
- Add `role`, `headSequence`, and `displayedSequence` to `GET /boards/{boardId}`. Read the fields and reconstructed strokes in the same database statement. Keep the current response statuses and CSRF header. Verify the [API contract](../api.md#read-a-board) by reading version `2` as a viewer on a board whose head is `3`. Add `parentBoardId` and `forkedAtSequence` with the fork flow. Both lineage fields will be null on a board with no parent.
- Use same-origin Basic auth and the existing session cookie and CSRF flow. After the initial board read, refresh when SSE sends `ready` or `StrokeAdded`. Keep one latest read in flight and request a follow-up refresh if a notice arrives during that read. Use the committed sequence to reconcile a saved stroke with the authoritative read. The later durable catch-up checkpoint supplies cursor recovery and polling.
- The first browser check uses two isolated Chromium sessions against one Spring Boot instance and real PostgreSQL. Maya draws one stroke on an empty board. Lee sees it once without reloading, sees it after a reload, and has no drawing controls. A direct viewer save with a valid CSRF token returns `403` and leaves the board unchanged. Start with a reproducible manual walkthrough and automate the two-session journey in Playwright once it works. Review History and return-to-live next, followed by the fork flow. Use one History rail until the API can provide the child boards the caller can see.

## Scope and handoff

- Keep the browser slice centered on freehand drawing, viewer access, history, and forks. Review account management, extra drawing tools, presence, and undo/redo against the original PDF when deciding release scope.
- The two-instance failover demo and replay measurements are the evidence planned here. Decide separately whether the release also needs the original PDF’s load simulator, three instances behind a proxy, automated snapshots, rate limiting, or dashboards. Staging, release, and rollback belong to Phase 6.
- At each checkpoint, agree on the goal and expected failing test or reproducible check, then give the owner a chance to run and interpret the result before advancing. Run `./mvnw -B verify` from `backend/` for backend changes and record the IntelliJ test entry point. At the validated milestone, record the results in the devlog and update the content tracker under the [build-in-public strategy](../build-in-public/strategy.md).
