# Phase 08 — Presence and cursors

[Roadmap](../../PLAN.md) · [Workflow and Definition of Done](../README.md)

## Objectives and prerequisites

Show authorized collaborators and ephemeral cursor positions across instances.

Prerequisites — [P05-M03 Redis fan-out](05-durable-recovery.md#p05-m03) and [P06-M02 board membership](06-accounts-and-board-management.md#p06-m02) are integrated. The [Phase 07 workspace](07-drawing-and-history-tools.md#decisions-and-next-action) is the browser baseline.

## Execution

Task order below follows dependencies within this phase. Status is maintained here. Completed entries describe integrated evidence, and historical test results are explicitly labeled.

<a id="p08-m01"></a>

## P08-M01 — Ephemeral collaboration

Dependencies — P05-M03 and P06-M02.

| Task | State | Work and deliverable |
| --- | --- | --- |
| P08-M01-T01 | completed | Owner approved transport, lifecycle, ordering, visibility, revocation, delivery limits, and failure behavior. See [ADR 0014](../adr/0014-separate-ephemeral-presence-from-durable-collaboration.md). |
| P08-M01-T02 | completed | Redis leases, authorized WebSockets, cross-instance snapshots, and the browser roster and cursor overlay implemented. |
| P08-M01-T03 | completed | Browser and two-instance acceptance verified locally, including Redis failure, stale leases, mixed traffic, and send deadlines. |

**Implementation order.** Begin with a failing lease takeover check against real Redis. Implement atomic generation, ordering, and expiry transitions. Then verify the cookie-authenticated, origin-checked WebSocket, board authorization, and snapshot delivery across two instances. Wire the browser roster and world-coordinate cursors into the live workspace after the backend contract is exercised. Update the wire and setup reference, controller annotations for affected HTTP paths, and workspace design where behavior changes.

### Acceptance and verification

| Scenario | Required evidence |
| --- | --- |
| Lease ownership, order, and expiry | A second instance resumes a lease and accepts a cursor clear. Delayed old-connection updates and cleanup fail. Within the current connection, a lower counter cannot undo the clear. Heartbeats leave the cursor unchanged. Independent tabs do not remove each other, and crashed tabs expire. |
| Board authorization and viewer participation | Reject invalid origins, unauthenticated sockets, and foreign-board access. Verify a viewer can share a cursor and still cannot draw. After a committed removal, fresh delivery checks omit the sender and deny the recipient. Verify expiry and idle revocation on open sockets. |
| Fan-out and recovery | Two Spring apps sharing Redis and PostgreSQL converge. Drop the final notification and verify the next reconciliation reflects current unexpired state. Reconnect through a different app, and verify no board or lease information crosses scopes. |
| Browser behavior | Verify one roster entry for Maya's two tabs, separate pointers, camera alignment at different zoom and pan, and touch and pointer exit. History suppresses live presence while durable catch-up continues. Returning Live rejoins and a fork starts independently. |
| Traffic and failure isolation | Exercise both adaptive rates, threshold hysteresis, and lease caps. Stall one consumer and verify bounded pending state and continued delivery to others. Fail Redis state access and verify presence recovery and PostgreSQL-only behavior. During mixed traffic verify durable writes and catch-up continue. Presence alone leaves the event count, committed head, Activity, replay, and fork contents unchanged. |

**Learning evidence.** Use `docs/learning/p08-m01-ephemeral-collaboration/` for an index and focused guides on leases, WebSocket and backpressure, Redis synchronization, and authorization and failure recovery. Add actual code, tests, Maya and Lee examples, and the requested Obsidian-compatible Markdown diagrams as slices are verified.

### Redis lease slice evidence

The focused Testcontainers regression reached Redis and initially failed at join with expected `APPLIED` and observed `MISSING` before the lease transitions were implemented. The store now joins, resumes, renews, leaves, and snapshots leases, and orders cursor moves and clears. Two independent Redis clients exercise takeover and competing joins. The lease and cursor deadlines use Redis time. Tests cover ownership, limits, stale updates and cleanup, expiry, and recovering from an incomplete key pair.

`./backend/mvnw -f backend/pom.xml -B -o verify` succeeded on 13 December 2026 with 65 passing tests, three opt-in checks skipped, and zero Checkstyle violations. All three Redis lease tests passed.

In IntelliJ, open the backend Maven project with JDK 21 and Docker running and run `RedisPresenceLeasesTest`. The Maven Wrapper equivalent is `./backend/mvnw -f backend/pom.xml -B -Dtest=RedisPresenceLeasesTest test`. [Lease learning guide](../learning/p08-m01-ephemeral-collaboration/README.md)

### WebSocket authorization and lifecycle evidence

The first real upgrade attempt used a signed-in viewer on a foreign board and got `404` where the test expected `403`. After registering the presence route, the test verified the successful same-origin viewer upgrade and denial for missing credentials, missing or foreign origin, and absent membership. Two-instance coverage checks that a different login cannot resume a lease. The original login can take it over across instances, and a stale leave cannot delete the active lease. Authorization is rechecked on heartbeat and while idle.

`./backend/mvnw -f backend/pom.xml -B -o verify` succeeded on 13 December 2026 with 68 passing tests, three opt-in checks skipped, and zero Checkstyle violations. The two-instance tests verified idle revocation and lease cleanup, plus socket closure when an existing JWT expired. Run the presence cases in `CrossInstanceBoardUpdatesTest` in IntelliJ with JDK 21 and Docker. [Wire contract](../api.md#open-a-presence-websocket) · [WebSocket authorization learning guide](../learning/p08-m01-ephemeral-collaboration/websocket-board-authorization.md)

### Cross-instance snapshots and reconciliation evidence

The first two-instance check joined Maya and Lee and timed out waiting for Lee's roster. The implemented test sends an initial position through A and observes its movement, clear, and expiry through B. It then denies Redis `PUBLISH`, confirms Redis rejects a probe publication, and sends a different position through A. B receives the new position on Lee's original socket. The test also verifies roster isolation, filtering a revoked sender whose lease is still in Redis, and a durable event count and head of zero. Redis coverage exercises both rate thresholds and the retained rate at five leases.

`./backend/mvnw -f backend/pom.xml -B -o verify` succeeded on 13 December 2026 with 70 passing tests, three opt-in checks skipped, and zero Checkstyle violations. In IntelliJ run `reconcilesTheLatestCursorAcrossInstancesEvenWhenRedisCannotPublish` in `CrossInstanceBoardUpdatesTest` with JDK 21 and Docker. [Snapshot learning guide](../learning/p08-m01-ephemeral-collaboration/redis-presence-synchronization.md)

### Browser presence evidence

The first Chrome run loaded the board and failed because Lee's live roster lacked Maya. The browser now reads the presence capability, opens a live-only socket, and positions collaborator cursors using world coordinates and the local camera. The test covers a narrow zoomed viewer, a version pinned in History while a stroke is committed, return to Live, and an independent fork roster. The full-suite check exposed that the roster covered a drawing gesture on a narrow viewport. Read-only roster content now lets pointer input reach the canvas, and longer scrollable lists retain an interactive area.

The browser outage case denies Redis script execution and publication, verifies presence becomes unavailable while a stroke still reaches the viewer, and then restores the roster and cursor. The tabs and touch case verifies one roster entry per account, separate remote cursors, and clear on exit or touch release. [Browser learning guide](../learning/p08-m01-ephemeral-collaboration/browser-presence-and-camera.md) · [Chrome suite](../../frontend/e2e/live-board.spec.ts)

### Milestone verification

- The full Chrome run passed 25 tests and skipped the PostgreSQL-only test. Run that case separately with `WHITEBOARD_E2E_PRESENCE=0`; it passed with drawing available and no presence socket. The History scenario also passed through the Vite proxy, with cursor alignment checked at a different zoom and pan. [Browser commands](../../frontend/README.md#verify-the-browser-flow)
- `./backend/mvnw -f backend/pom.xml -B -o verify` succeeded locally on 14 December 2026. It reported 71 passing tests, three opt-in checks skipped, and zero Checkstyle violations. In the two-instance stress case, the publisher sent 420 cursor samples paced 20 ms apart while a real TCP reader stalled. Tomcat reported the write timeout and the healthy peer reached the final position. A committed stroke reached the durable SSE stream and catch-up during the same workload. Run `aStalledPresenceReaderTimesOutWhileAnotherPeerAndDurableSseKeepUp` in `CrossInstanceBoardUpdatesTest` in IntelliJ with JDK 21 and Docker. This workload verifies isolation. Capacity measurements belong to Phase 09. [Integration tests](../../backend/src/test/java/dev/whiteboard/board/CrossInstanceBoardUpdatesTest.java)
- `git diff --check`, browser runner shell syntax, and local documentation links passed validation. Verification is local to the Phase 08 branch. [Devlog](../devlog/2026-12-14-presence-and-cursors.md)

## Phase completion and exclusions

Complete when all required tasks meet their milestone acceptance and the [shared Definition of Done](../README.md#definition-of-done). Deliverables are the working increments above, regression evidence, updated API/setup/design references where affected, and recorded decisions.

Excluded — Voice/video, durable cursor replay, and arbitrary presence history.

**Project-wide Redis guide.** [Redis in Time-Travel Whiteboard](../learning/redis-in-whiteboard.md) traces the durable notice and presence paths, explains the keys and channels, and gives a local inspection exercise.

## Decisions and next action

PR [#23](https://github.com/mee-lan/mr-white/pull/23) merged on 15 December 2026 as `6702f4b365ecd026f5ca6c183b37624ace569e36`. Review found no blocking issues. [CI run 25](https://github.com/mee-lan/mr-white/actions/runs/49146292589) passed both Maven verify and Chromium E2E for head `9e129e9`. These are verified CI results; the full suites were not rerun during merge review. All P08-M01 tasks are integrated. Next: [P09-M01 — Limits and operational signals](09-performance-and-resilience.md#p09-m01).

## Change record

| Date | Change | Reason and evidence |
| --- | --- | --- |
| 2026-12-07 | Establish P08 milestone IDs and this phase ledger. | Owner-approved consolidation. See [migration record](../devlog/documentation-consolidation.md). |
| 2026-12-13 | Record the approved hybrid presence design and implementation order. | [ADR 0014](../adr/0014-separate-ephemeral-presence-from-durable-collaboration.md) |
| 2026-12-13 | Begin T02 with Redis lease transitions and schedule a project-wide Redis guide after integration. | [Redis lease slice](#redis-lease-slice-evidence) |
| 2026-12-13 | Verify board authorization and lease lifecycle over WebSocket. | [WebSocket slice](#websocket-authorization-and-lifecycle-evidence) |
| 2026-12-13 | Verify cross-instance presence snapshots and missed-notice recovery. | [Snapshot slice](#cross-instance-snapshots-and-reconciliation-evidence) |
| 2026-12-14 | Verify browser presence and mixed-traffic failure behavior and move the milestone to review. | [Milestone verification](#milestone-verification) |
| 2026-12-15 | Mark P08-M01 completed after review and merge. | PR #23, merge `6702f4b`, and passing Maven/Chromium CI. |
