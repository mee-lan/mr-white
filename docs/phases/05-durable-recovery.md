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
| P05-M01-T01 | completed | Review the carried-forward cursor contract with the owner, then create the missing-final-notice regression harness. |
| P05-M01-T02 | completed | Implement the authenticated catch-up read, consistent head/page view, cursor application, and periodic recovery in a Java HTTP/SSE client. |

**Technical approach and trade-offs.** Use the detailed P5-C1..C4 contract below. PostgreSQL supplies ordered durable events. SSE prompts a read. The client advances only after contiguous application and serializes catch-up work.

**Acceptance and validation.** P5-C1..C4 pass including page boundaries, duplicate/out-of-order notices, subscription race, failed reads, and suppressed final notice with the stream still open.

**Evidence or first check.** Reproduce P5-C4 first and trigger polling deterministically. Use real PostgreSQL and Java HTTP/SSE, then Maven verify and an IntelliJ test entry point.

**Refinement on 8 December 2026.** The backend prerequisites are integrated at `58c0e90`. The PostgreSQL event log already contains both `StrokeAdded` and `BoardCleared`. The proposed page includes both event types, so a client that misses a clear can replay it in sequence and remove earlier ink. Recommend `headSequence` for the page's committed head, consistent with the existing board-read response.

**Owner decision on 10 December 2026.** The owner approved the cursor contract, including `headSequence`, contiguous application, and reading both `StrokeAdded` and `BoardCleared` in sequence. Phase 04 integration was verified at the PR #15 merge, `d35d51b`.

The first regression scenario opens an authenticated SSE stream and observes its ready event. A real stroke save then commits while the test suppresses that stroke's final notice. An SSE comment confirms the original stream is still open after the save. Before the test invokes a periodic check, the client cursor stays at the last applied version. One check must recover the stroke, and a second check must leave the cursor and drawing unchanged.

**T01 evidence on 10 December 2026.** The PR #15 baseline passed Maven verify with 34 tests and zero Checkstyle violations. Run `StrokeSaveReloadTest.periodicCheckRecoversTheMissingFinalStrokeOnceWhileSseStaysOpen` in IntelliJ with JDK 21 and Docker running, or use the Maven Wrapper from the repository root:

```sh
./backend/mvnw -f backend/pom.xml -B \
  '-Dtest=StrokeSaveReloadTest#periodicCheckRecoversTheMissingFinalStrokeOnceWhileSseStaysOpen' test
```

The focused test confirmed the sequence-1 save receipt, a fresh board read containing the stroke, and an SSE comment on the original stream after the suppressed notice. The first manual check expected HTTP `200` and received `404` from `/catch-up?afterSequence=0`. With the harness added, 34 backend tests passed and P5-C4 was the only failure. A separate Checkstyle run reported zero violations. T02 will add the endpoint and run this scenario through the real Java recovery client to reach the first-apply and second-check assertions.

**T02 evidence on 10 December 2026.** `./backend/mvnw -f backend/pom.xml -B verify` passed all 39 tests with zero Checkstyle violations. [StrokeSaveReloadTest](../../backend/src/test/java/dev/whiteboard/board/StrokeSaveReloadTest.java) exercises the actual Spring HTTP/SSE server with Java HTTP and PostgreSQL 17.12 through Testcontainers. Run the class in IntelliJ with JDK 21 and Docker running, or run `./backend/mvnw -f backend/pom.xml -B -Dtest=StrokeSaveReloadTest test`.

| Check | Evidence |
| --- | --- |
| P5-C1 | An independent read during an open write transaction saw head zero and an empty page. After commit, pages returned 1–100, 101–103, and an empty page at 103. An event at the page boundary was a clear. Invalid cursors and denied reads returned their documented statuses. |
| P5-C2 | The watcher applied two pages on SSE ready, including a clear, and retained its cursor and drawing after an HTTP 403. A later live notice resumed application. A separate test recovered a stroke with the actual two-second scheduler. |
| P5-C3 | A stroke committed during subscription appeared once. Duplicate and reordered notices recovered events in commit order. Reopening read from the existing cursor and the watcher matched a fresh board read. |
| P5-C4 | On the original SSE stream, a comment confirmed delivery after the save with its stroke notice suppressed. The first manual check read after 0 and applied the stroke once. The next read used cursor 1 and left the drawing unchanged. A final comment confirmed the connection stayed open. |

[Design decision](../adr/0007-recover-from-the-board-event-log.md) · [API reference](../api.md#catch-up-on-committed-events)

**Integrated on 10 December 2026.** Verified [PR #16](https://github.com/mee-lan/mr-white/pull/16) on remote `main` at `a01c8ec`. Maven verification passed, and all 10 Chromium tests passed on the [CI retry](https://github.com/mee-lan/mr-white/actions/runs/48500034689/attempts/2). The first Chromium attempt failed on a save after reloading a fork. The same browser suite passed locally, and the underlying cause remains unconfirmed.

<a id="p05-m02"></a>

## P05-M02 — Browser cursor integration

Dependencies — P05-M01 and P04-M04.

| Task | State | Work and deliverable |
| --- | --- | --- |
| P05-M02-T01 | completed | Connect browser live recovery to verified catch-up while retaining independent pinned history and the local save queue. |
| P05-M02-T02 | completed | Test reconnect, missed final notices, paged recovery, optimistic-save reconciliation, and access loss. |

**Technical approach and trade-offs.** Reuse one durable apply path. A known authoritative board read can establish its represented cursor. Define sequence-based reconciliation before implementation so POST receipts and caught-up events do not draw twice.

**Acceptance and validation.** Browser reaches the same ordered state as a fresh read after recovery. Historical rendering stays pinned while the live cursor advances. Failed requests preserve the last applied cursor.

**Evidence or first check.** Add a browser failure scenario matching the Java harness, with explicit state assertions rather than timing alone.

**T01 implementation.** Initialize the live cursor from the latest board read's `displayedSequence`. Use SSE ready, stroke and clear notices, and a periodic tick to request one serialized catch-up pass. Advance the live cursor through applied events in each contiguous page. Keep the pinned history drawing separate and refresh the live cache while History is open. Keep catch-up reads coordinated with the existing write queue.

**Owner decision on 10 December 2026.** Reconcile an acknowledged local stroke by the receipt sequence. When catch-up applies that sequence, replace the optimistic stroke with the committed one in the same state update. For a lost receipt, the existing event page carries no request key. The owner approved retaining the pending action and its key for **Retry save** while hiding the uncertain optimistic copy until a same-key retry supplies the sequence. Other queued strokes stay visible. This avoids drawing both copies if the uncertain stroke already committed, at the cost of temporarily hiding its ink if the write failed before commit.

First demonstrate a missed final notice with an authenticated browser stream kept open, an editor save that commits, and a periodic check triggered deterministically. Assert that the live cursor and drawing match a fresh board read and apply the stroke once. Verify pinned History and the save queue around that path. P05-M02-T02 extends coverage to reconnect, multiple pages, receipt loss, and access loss.

**T01 first check on 10 December 2026.** On `feature/browser-durable-recovery`, [the Playwright regression](../../frontend/e2e/live-board.spec.ts) passed the frontend build and reached the intended failure with Chromium, Spring, and real PostgreSQL. The save returned sequence 1 and a fresh board read contained the stroke. The viewer's original EventSource stayed open and the test suppressed that stroke notice before it reached the app. Advancing the browser clock by two seconds left the viewer at version 0. The regression expects version 1, followed by a second read from cursor 1 that leaves one stroke on the canvas.

From `frontend/`, run `npm run test:e2e -- --grep 'periodic catch-up recovers a missed final stroke'`.

**T01 verification on 10 December 2026.** The missed-notice regression passed. The first tick applied the stroke, and the second read from cursor 1 left exactly one stroke on the original stream. The History scenario kept the previous drawing pinned. The lost-receipt scenario hid the uncertain preview while another queued stroke remained visible, and retry reused the original key. The full Chromium suite passed 11 tests. Maven verify passed 40 tests with zero Checkstyle violations.

The first browser run after wiring catch-up returned HTTP 403 on editor saves. Catch-up now returns a refreshed CSRF token for an existing session. A backend integration check verifies that the token permits a write and that a request without a session receives no session cookie. [CSRF contract](../api.md#catch-up-on-committed-events)

**T02 verification on 10 December 2026.** The focused recovery checks and all 13 tests in the full browser suite passed with Chromium, Spring, and real PostgreSQL. The reconnect test closes the original SSE connection, commits a two-page backlog with a clear while disconnected, and opens a new stream. The browser reads from cursors 1 and 101, keeps version 1 pinned, and shows the two post-clear strokes on Return to live. A separate test injects a transient HTTP 503 and confirms the next check uses the same cursor. Revoking the viewer's actual membership returns HTTP 403 and removes both live and pinned board data from view.

The regression suite also verifies that the missed final notice recovers exactly once and that Retry save reuses the lost receipt's key and allows the remaining queue to settle. [Browser tests](../../frontend/e2e/live-board.spec.ts) · [Browser devlog](../devlog/2026-12-10-browser-durable-recovery.md)

**Integrated on 10 December 2026.** Verified the [PR #17](https://github.com/mee-lan/mr-white/pull/17) merge `2970832` on remote `main`, including both T01 and T02 commits. [PR CI](https://github.com/mee-lan/mr-white/actions/runs/48508058250) passed all 40 Maven tests and 13 Chromium tests.

<a id="p05-m03"></a>

## P05-M03 — Redis fan-out

Dependencies — P05-M01.

| Task | State | Work and deliverable |
| --- | --- | --- |
| P05-M03-T01 | completed | Add Redis mode and two application instances sharing PostgreSQL, with post-commit publication and local SSE forwarding. |
| P05-M03-T02 | completed | Exercise cross-instance notices, board isolation, retries, rollback, and Redis publication failure. |

**Technical approach and trade-offs.** Redis carries transient notices. In Redis mode each instance receives through the same forwarding path, preventing duplicate local delivery. Keep a single-instance mode.

**Acceptance and validation.** P5-R1..R3 pass with real Redis/PostgreSQL. Redis failure after commit preserves successful persistence and catch-up recovers it.

**Evidence or first check.** Connect on B before saving through A. Verify the sequence and exactly one notice on A and B.

**Owner decision on 10 December 2026.** Keep the board package flat and use the existing SSE payload in Redis mode. Keep local delivery as the default and enable Redis explicitly for the two-instance run. Reuse the existing after-commit boundary to publish the board ID, committed sequence, event type, and payload on one environment-scoped Redis channel. Each instance subscribes once and forwards received notices to its local SSE connections for the matching board. In Redis mode, even the saving instance uses that subscriber path for local forwarding. Retaining the payload preserves the SSE contract and saves a database lookup per notice.

For the first P5-R1 regression, start two Spring instances against one real PostgreSQL and one real Redis. Confirm the Redis subscriptions and the SSE ready frames before saving through A. Assert the committed sequence and one matching SSE notice on each instance. Bound Redis publication time and handle publication failures at the post-commit boundary so the save receipt survives and catch-up can recover the event.

**P5-R1 evidence on 10 December 2026.** Before fan-out, the save committed and A received sequence 1, but the test timed out waiting for a notice on B. With Redis mode enabled, the test confirmed two Redis subscriptions, committed one stroke through A, and received the same sequence, type, and payload on both instances. There were no duplicate frames or frames on the other board during the bounded observation. [Integration test](../../backend/src/test/java/dev/whiteboard/board/CrossInstanceBoardUpdatesTest.java) · [Redis decision](../adr/0008-publish-committed-board-notices-with-redis.md) · [Local run instructions](../../README.md#run-two-instances-with-redis-notices)

Maven verify passed all 41 tests with zero Checkstyle violations. The default-mode browser suite passed all 13 Chromium tests. Both runs used real PostgreSQL, and the P5-R1 test included real Redis. The optional Compose profile passed configuration validation.

**P5-R2 and P5-R3 evidence on 10 December 2026.** The three focused cases passed with two Spring instances, Redis 7, and PostgreSQL 17. The rollback left the board head and event count at zero, and both SSE streams stayed quiet. The next POST through A committed at sequence 1. Retrying the same user, board, key, and payload through B returned sequence 1 and left one committed event with no additional SSE frames during the bounded observation.

For P5-R3, the disposable Redis instance denied `PUBLISH` through its ACL while both subscriptions stayed open. A logged the actual `NOPERM` response and returned HTTP 201 with sequence 1. B's authorized catch-up after 0 returned the committed stroke, and reading after 1 returned an empty page at head 1. Both SSE streams stayed quiet during the bounded observation. This check models an explicit message rejection while Redis remains reachable. [Integration test](../../backend/src/test/java/dev/whiteboard/board/CrossInstanceBoardUpdatesTest.java) · [Milestone devlog](../devlog/2026-12-10-redis-fan-out.md)

The final local Maven verify passed all 43 tests with zero Checkstyle violations. The SSE integration test contexts use immediate shutdown for clean teardown after their streaming assertions.

The first Chromium run on [PR #18](https://github.com/mee-lan/mr-white/pull/18) exposed a timing dependency in the browser access-loss test. The test now waits for the authorized History load before revoking membership, then awaits the specific catch-up response at cursor 1 and asserts HTTP 403. All 13 local Chromium tests passed after the change. [First CI run](https://github.com/mee-lan/mr-white/actions/runs/48528161034)

**Integrated on 10 December 2026.** Verified the [PR #18](https://github.com/mee-lan/mr-white/pull/18) merge `cb081e9` on remote `main`. [Final PR CI](https://github.com/mee-lan/mr-white/actions/runs/48573616258) passed all 43 Maven tests and 13 Chromium tests with zero Checkstyle violations.

<a id="p05-m04"></a>

## P05-M04 — Failover and initial measurements

Dependencies — P05-M02..M03.

| Task        | State       | Work and deliverable                                                                                                |
| ----------- | ----------- | ------------------------------------------------------------------------------------------------------------------- |
| P05-M04-T01 | completed   | Stop A, continue through B, retry a previously committed stroke, and compare final ordered state with a fresh read. |
| P05-M04-T02 | completed   | Record replay work/timing and separate lost-notice and instance-failure recovery measurements.                      |

**Technical approach and trade-offs.** Keep the Java client cursor across a switch between explicit local URLs. Use the same seeded dataset for snapshot/full replay comparisons.

**Acceptance and validation.** P5-D1..D4 below pass. Record environment, board size, cutoff, polling interval, repetitions, elapsed times, and limitations.

**Evidence or first check.** Run the reproducible two-instance recovery demonstration and Maven checks. Browser recovery has its own evidence under P05-M02.

**T01 implementation.** The Java watcher switches to an explicit alternate URL for the same board. Its single worker serializes the switch with catch-up. Once B accepts the new SSE connection, the watcher uses B for catch-up and retains its drawing and applied cursor.

**T01 evidence.** The initial regression failed with `ConnectException` when the watcher tried to reopen SSE at A's fixed URL after shutdown. The regression now passes with PostgreSQL 17, Redis 7, two Spring application instances, and Java HTTP/SSE. It closes A's Spring context and waits for the stream to end before saving the second stroke through B. The same watcher sends `afterSequence=1` on its first catch-up request to B and reaches cursor 2 with both strokes in order, matching a fresh read on B (P5-D1). Retrying the first save through B with the original key and a fresh CSRF token returns sequence 1. The committed head and event count both stay at 2 (P5-D2). The test uses explicitly selected URLs and shuts down one app context inside the test JVM. Run the [focused regression](../../README.md#run-two-instances-with-redis-notices) with Docker available.

The full Maven verification passed all 44 backend tests with zero Checkstyle violations.

**T02 measurement setup.** Run the [opt-in tests](../../README.md#measure-recovery-and-replay-locally) with JDK 21 and Docker. The local run used Java 21.0.13.1, Linux x86-64, a Ryzen 7 4800H with 16 GB RAM, Docker 29.10.0, and PostgreSQL 17.12. Failover also used `redis:7-alpine`. All elapsed times use the JVM's monotonic clock.

**P5-D3 replay.** Seed two boards with the same 1,000 ordered `StrokeAdded` events. Generate a snapshot on one board at 900 with interval 100. Read version 1,000 on both boards through `BoardEventStore` and verify that all 1,000 returned strokes match in order. After five warm-up pairs, collect 21 samples per path, alternating which path runs first in each pair. Timings include the query and Java assembly. The row count is the number of events fetched for replay, excluding snapshot strokes.

| Read path | Event rows fetched | Median | Min–max |
| --- | ---: | ---: | ---: |
| Full replay | 1,000 | 2.735 ms | 2.530–9.542 ms |
| Snapshot at 900 plus tail | 100 | 2.628 ms | 2.353–3.948 ms |

The snapshot path fetched 90% fewer replay event rows. The median difference was 0.107 ms in this run. Both paths still assembled 1,000 stroke payloads. The sample covers warm reads on one machine and excludes snapshot creation and HTTP serialization.

**P5-D4 missed notice.** Keep the Java watcher's original HTTP/SSE connection open. Suppress the one stroke notice at its post-commit handoff and use the watcher's normal two-second scheduler. Time from suppression to observing cursor 1. Five runs use different save offsets measured from SSE ready. The harness samples state about every 5 ms and confirms the original stream can still deliver an SSE comment.

| Save offset from ready | Suppression to recovery |
| ---: | ---: |
| 0 ms | 1,326.298 ms |
| 400 ms | 1,367.749 ms |
| 800 ms | 969.884 ms |
| 1,200 ms | 509.245 ms |
| 1,600 ms | 145.633 ms |

The configured offset delays the start of the save. The actual suppression point also depends on how long that save takes. The reported recovery time includes the wait for a poll and the time to read and observe the applied event.

**P5-D4 A-to-B failover.** Start each run with A and B ready. Start timing immediately before closing A's Spring context. Wait for A's SSE stream to end, save stroke 2 through B, then reconnect the same Java watcher at cursor 1. The completed ready check marks recovery. A second timestamp at reconnect isolates the time to open B's stream and finish catch-up. The test also verifies the final drawing against a fresh read and checks the same-key retry. Periodic checks are disabled in this scenario so the new stream triggers recovery.

| Run | A shutdown start to recovery | B reconnect start to recovery |
| ---: | ---: | ---: |
| 1 | 552.233 ms | 192.347 ms |
| 2 | 353.223 ms | 133.269 ms |
| 3 | 508.449 ms | 194.285 ms |
| 4 | 357.236 ms | 130.019 ms |
| 5 | 354.316 ms | 133.546 ms |
| Median | 357.236 ms | 133.546 ms |

The shutdown-to-recovery samples include the test's save through B. The test explicitly selects B, which was already running. The samples cover local application-context shutdown and loopback HTTP with a two-stroke board. All three opt-in measurement tests passed. Default Maven verification passed 44 backend tests and skipped the three opt-in tests. Both runs reported zero Checkstyle violations. Elapsed times are reported as observations and have no pass/fail thresholds.

## Phase completion and exclusions

**Completed on 10 December 2026.** All four milestones met their acceptance criteria. [PR #19](https://github.com/mee-lan/mr-white/pull/19) integrated P05-M04, and merge commit [`dbebb88`](https://github.com/mee-lan/mr-white/commit/dbebb88b07d8414f3ddd40ef2997c08b663fd66d) was verified on `main`. The [final PR CI run](https://github.com/mee-lan/mr-white/actions/runs/48608045310) passed Maven verify and Chromium E2E. The P5-D3 and P5-D4 results above came from the local opt-in run.

Excluded — Hosting-provider selection, public onboarding, permanent event-stream infrastructure, and performance promises.

## Decisions and next action

The next task is [P06-M01-T01](06-accounts-and-board-management.md#p06-m01), starting with design review for migrating demo identities and handling access and refresh tokens.

## Change record

| Date | Change | Reason and evidence |
| --- | --- | --- |
| 2026-12-07 | Establish P05 milestone IDs and this phase ledger. | Owner-approved consolidation. See [migration record](../devlog/documentation-consolidation.md). |
| 2026-12-10 | Implement the approved P05-M01 cursor contract and verify it locally. | See [ADR 0007](../adr/0007-recover-from-the-board-event-log.md) and the evidence above. |
| 2026-12-10 | Verify the P05-M01 merge and start the browser recovery regression. | [PR #16](https://github.com/mee-lan/mr-white/pull/16) merged at `a01c8ec`. |
| 2026-12-10 | Implement browser durable catch-up and validate missed notices, reconnect, and access loss. | [Browser recovery evidence](#p05-m02) |
| 2026-12-10 | Verify P05-M02 integration and prepare Redis fan-out. | [PR #17](https://github.com/mee-lan/mr-white/pull/17) merged at `2970832`. |
| 2026-12-10 | Implement Redis fan-out and verify P5-R1 across two app instances. | [Redis fan-out evidence](#p05-m03) |
| 2026-12-10 | Verify rollback, keyed retries, and catch-up after a Redis publication failure. | [P5-R2 and P5-R3 evidence](#p05-m03) |
| 2026-12-10 | Verify P05-M03 integration and prepare the two-instance failover check. | [PR #18](https://github.com/mee-lan/mr-white/pull/18) merged at `cb081e9`. |
| 2026-12-10 | Verify Java watcher failover and same-key retry across instances. | [P5-D1 and P5-D2 evidence](#p05-m04) |
| 2026-12-10 | Measure warm replay, missed-notice recovery, and instance failover. | [P5-D3 and P5-D4 evidence](#p05-m04) |
| 2026-12-10 | Verify P05-M04 integration and close Phase 05. | [PR #19](https://github.com/mee-lan/mr-white/pull/19) merged at `dbebb88`. |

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

## Approved catch-up interface

`GET /boards/{boardId}/catch-up?afterSequence=N` returns `headSequence` and up to 100 `events` in ascending sequence, each carrying `sequence`, `type`, and `payload`. Events are strictly after N and no later than the reported head. Head and page come from one consistent database view. `/boards/{boardId}/events` remains SSE. The Java client starts at zero, checks on ready/notices and every two seconds, and advances its cursor only after applying the next contiguous event. P05-M02 resolves browser initialization and reconciliation. Update the API reference when T02 implements the contract.
