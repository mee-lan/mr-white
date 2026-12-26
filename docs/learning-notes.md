# Time-Travel Whiteboard learning notes

## Event history and replay

An event records something that happened to a board. Replaying events in board sequence rebuilds the board. To see the board just before a blue L was drawn, replay up to the event before its `StrokeAdded`. A record of the latest board alone would lose that history when a stroke is deleted.

`StrokeAdded` keeps the ordered points, original color, and width together in a `jsonb` payload. Changing the default brush later leaves the old stroke looking the same.

Historical reads use an inclusive sequence cutoff. With a blue L at `1` and a red line at `2`, `?atSequence=1` shows just the L. Sequence `0` shows the empty board, and `3` returns `404`. A read leaves the log intact, so the latest board still shows both strokes.

A board snapshot stores the ordered stroke values through its cutoff. With a snapshot at `2`, version `2` uses the snapshot alone and version `3` reads only event `3` after it. The test compares the returned strokes with full replay and checks which event rows were returned. Identical drawings alone can hide a full replay.

## Fork a board at an earlier event

A fork copies events through the selected sequence under a new board ID. Forking at `1` copies the blue L and starts the fork's counter at `1`. The next edit gets `2` on the fork, while event `2` on the parent still holds the red line. The board, copied events, and creator's editor membership commit together. The parent ID and cutoff record where the fork came from.

The child stays usable for a reader who only has child membership. The board read checks parent membership before returning the source ID and cutoff. A lost fork response is uncertain even if the server created the child, so the UI preserves the selected version and avoids an automatic retry. The browser test drops a successful response to exercise this case. [Fork lineage decision](adr/0006-protect-fork-lineage.md)

## Map the camera to world coordinates

The camera only changes where ink appears. At 1:1 scale, dragging 200 px right moves world x = 100 to screen x = 300. Drawing over it applies the inverse transform, so the new point is also saved at world x = 100. A browser test pans, draws at a known screen position, then checks the saved coordinates. [Viewport checks](../frontend/e2e/live-board.spec.ts)

## Clear a board without losing its history

If a blue stroke is version 1, a `BoardCleared` event at version 2 makes that version empty. Replay at version 1 still shows the blue stroke. A valid snapshot for a later read must include the clear when the requested version does. Retrying the same clear returns version 2, so a new stroke at version 3 stays visible. [Clear decision and evidence](adr/0005-clear-board-as-an-event.md)

## Assign a sequence and save in one transaction

Each board has its own counter. `UPDATE … RETURNING` increments it and hands back the assigned number. The event insert shares that transaction. The rollback test showed what happens when the statements commit separately. A rejected event used up sequence `1`, and the next save got `2`. With one transaction, the next save gets `1`.

We chose `JdbcTemplate` because this write is two SQL statements whose order matters. JPA is still an option when the work is mainly loading and updating Java entities.

To prove two saves overlap, the test keeps Maya's transaction open and uses `pg_blocking_pids` to confirm Lee is waiting on it. Then Maya commits and Lee gets sequence `2`. Starting two threads alone can still produce two writes that run one after the other.

## Make a retry safe after a lost reply

If Maya's save commits but the reply is lost, she retries with the same `Idempotency-Key`. Under the board lock, the server checks the key for that editor before advancing the counter. The same stroke gets its original sequence and sends no new SSE event. A different stroke with the same key gets `409`.

## Authenticate the caller, then check board permissions

HTTP Basic verifies the caller's identity. The membership keyed by `(board_id, username)` determines what that caller can do on a particular board. Lee can be a viewer on one board and have no access to another. An unauthenticated board load returns `401`. An authenticated nonmember gets `403` on an existing board.

For a save, PostgreSQL checks editor membership in the same statement that advances the counter. Lee's rejected save leaves the board unchanged, and Maya's next stroke still gets sequence `2`. Spring also checks a CSRF token on writes. The client obtains it on board load and uses the fresh token returned by a successful save for the next write.

## Send live updates after the database commits

SSE keeps one HTTP response open so the server can send new strokes to board members. Saving a stroke still uses an ordinary HTTP POST. The store publishes a Java event inside the transaction, and an `AFTER_COMMIT` listener sends it over SSE. In the test, a red stroke rolls back and Lee only receives the committed blue L.

The stream's event ID is the board sequence. The PostgreSQL log still holds the history, which matters when a client misses an update or needs to inspect an earlier board state.

## Fan out the notice after commit

If Maya saves through A and Lee is connected to B, both instances receive the committed Redis notice and forward it to their own SSE subscribers for that board. A also uses the Redis subscriber path. A direct local send in Redis mode would give A's subscribers a second notice. [Commit listener](../backend/src/main/java/dev/whiteboard/board/CommittedBoardEvents.java) · [Redis fan-out decision](adr/0008-publish-committed-board-notices-with-redis.md)

If Redis rejects the publication after PostgreSQL commits sequence 1, the save still returns sequence 1 and B can read the stroke from the shared log. When Maya retries that key through B, the existing event supplies the receipt and the board head stays at 1. [Two-instance integration checks](../backend/src/test/java/dev/whiteboard/board/CrossInstanceBoardUpdatesTest.java)

## Recover a stroke when the stream stays open

If the watcher has applied through sequence 7 and stroke 8 commits without an SSE notice, its periodic check asks for events after 7. It applies stroke 8 and advances the cursor. The next check asks after 8 and receives an empty page. The P5-C4 test proves the same SSE connection stayed open through both checks. [Recovery test](../backend/src/test/java/dev/whiteboard/board/StrokeSaveReloadTest.java)

The committed head and each page come from one PostgreSQL statement. The write transaction also updates the head and appends the event together. Interview question: why use one read statement when writes are already atomic? PostgreSQL's default isolation can give two successive reads different snapshots if a save commits between them. One statement gives the head and page the same view. [Catch-up query](../backend/src/main/java/dev/whiteboard/board/BoardEventStore.java)

## Keep the live cursor independent from History

If Lee views version 1 while live catch-up reaches version 105, History still shows version 1. The browser keeps that view separately and uses the last sequence applied to the live drawing as the next cursor. A failed fetch leaves the cursor at its last applied sequence. [Browser session](../frontend/src/board-session.ts) · [Reconnect test](../frontend/e2e/live-board.spec.ts)

A save receipt tells Maya which committed sequence belongs to her queued stroke. Applying that event and removing its optimistic copy in the same state update prevents double drawing. If the receipt is lost, the browser hides the uncertain preview until a retry with the original key returns the sequence. Identical stroke geometry can belong to two independent saves. [Browser recovery decision](adr/0007-recover-from-the-board-event-log.md#browser-integration)

## Retain progress across instance failover

If Lee's watcher applied sequence 1 on A, its first request on B asks for events after 1. That cursor tells B where Lee's drawing stopped. If Maya retries the first save through B, her original idempotency key lets B return sequence 1 again. The test stops A, verifies the first catch-up cursor on B, and checks that both the drawing and durable event count contain the two strokes exactly once. [Failover test](../backend/src/test/java/dev/whiteboard/board/CrossInstanceBoardUpdatesTest.java)

The snapshot at 900 reduced replay from 1,000 event rows to 100 in the local comparison. Both reads still assembled 1,000 strokes, so the warm median moved only from 2.735 ms to 2.628 ms. This is why the harness measures work and latency separately. [Replay measurements](phases/05-durable-recovery.md#p05-m04)

## Revoke renewal across instances

Lee's access JWT names his account and one login session. B verifies its signature and expiry locally. When A signs Lee out, PostgreSQL blocks renewal on both instances, and his browser clears its cookies. A copied access JWT remains usable until its original expiry. Refresh spends the previous credential and writes its replacement in one transaction so reuse can revoke further renewal. [JWT and logout decision](adr/0009-persist-accounts-and-rotate-browser-sessions.md#logout-and-live-access)

## Redeem invitations and enforce board roles

Lee may edit Maya's board and own a fork he creates. The owner role comes from Lee's membership on the new board. A username invite is bound to the chosen account, while a share link can grant one new membership. Redemption locks the board, rechecks the invitation, and commits membership and acceptance together. A concurrent redeemer sees the spent invitation after the first commit. [Board ownership and invitation decision](adr/0010-own-boards-and-redeem-invitations.md)

## Test the boundary that can fail

The web startup test checks that Spring can start an HTTP server. The PostgreSQL startup test uses Testcontainers to start a fresh database, then checks that Flyway applied `V1` and created the `whiteboard` schema. Use the second test when the question is whether the app starts against an empty PostgreSQL database.

The save-and-reload test uses real HTTP against a running app. A fresh request must return the blue L exactly once. `MockMvc` is useful for focused routing and validation checks because it exercises Spring MVC without starting a server.

## Keep the board API contract close to the code

A historical read includes the displayed version and the committed head. The same database statement reads those values, the caller’s role, and the strokes. Lee can view version `2` while the board is live at `3`.

Springdoc generates OpenAPI from the controllers. The Swagger test verifies that the UI points to the generated spec and that the spec describes the board routes and key headers. This catches documentation regressions alongside the tests for actual HTTP behavior.

## Run the same build locally and in CI

`./mvnw -B verify` from `backend/` runs the tests and lint checks in both environments. The wrapper selects the project’s Maven version. Java is selected separately, so `./backend/mvnw --version` from the repository root is a quick way to confirm Maven is running on JDK 21.

## Fence reconnects without saving cursor history

When Maya reconnects through B, her lease gets a new connection generation. Delayed updates and cleanup from A cannot change that lease. A separate cursor counter prevents an old move from undoing a newer clear. Redis keeps short-lived state; PostgreSQL history stays unchanged. Full snapshots repair missed notifications at the cost of repeating bounded roster data. [Lease test](../backend/src/test/java/dev/whiteboard/presence/RedisPresenceLeasesTest.java) · [Integrated Phase 08](phases/08-presence-and-cursors.md#p08-m01)

## Protect committed writes without charging retries twice

A shared PostgreSQL token bucket lets app B see the account/board budget already spent through A. Both tokens and the event belong to one transaction, so a rejected second bucket or invalid command restores the first token and board sequence. A matching committed key is resolved before admission: retrying Maya's blue L returns its original sequence even when no token remains. Extra database work is the trade-off for preserving durable-save availability when Redis fails. [Budget and rollback checks](../backend/src/test/java/dev/whiteboard/board/CrossInstanceBoardUpdatesTest.java)

## Measure offered work, visibility, and recovery separately

The 500-events/s fixture verified its committed history while dropping offered slots, so correctness passed and the capacity target failed. The accepted bounded local profile is 200 offered events/s with 1,000 SSE viewers and 64 presence sockets; it is not a deployment guarantee. Local send timers, raw recipient receipt, and verified canvas pixels have different clocks. Missed outage notices require catch-up/projection checks rather than a percentile of only received SSE samples. [Phase 09 measurement evidence](phases/09-performance-and-resilience.md#p09-m02)

A snapshot at 99,000 events shortened the 1,000-object edit-heavy HTTP p95 from 419 ms to 21 ms, but the 100,000-visible-object profile grew from 1.38 s to 1.75 s. Fewer tail rows still require materializing every visible object. Snapshot generation stays manual; workload-specific budgets and unmet stretch goals remain explicit. [Integrated Phase 09 evidence](phases/09-performance-and-resilience.md#verified-integration--16-december-2026)
