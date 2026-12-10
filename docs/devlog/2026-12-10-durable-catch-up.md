# Durable catch-up after a missed notice

On 10 December 2026, [P05-M01](../phases/05-durable-recovery.md#p05-m01) reached local review on `feature/durable-catch-up`, based on the PR #15 merge `d35d51b`. The Java watcher can recover an acknowledged stroke while the SSE connection stays open and sends no stroke notice.

The work landed on `main` at `a01c8ec` through [PR #16](https://github.com/mee-lan/mr-white/pull/16), with Maven and Chromium checks passing on the [final CI attempt](https://github.com/mee-lan/mr-white/actions/runs/48500034689/attempts/2).

The regression originally failed with HTTP 404 on the manual check. The server now reads the board head and an ordered page with one PostgreSQL statement, using the same snapshot for both. The watcher requests the page after its last applied sequence. It runs one recovery check at a time and does an extra HTTP read every two seconds when idle. The [decision record](../adr/0007-recover-from-the-board-event-log.md) explains why that check is needed to recover a final missed notice.

To demonstrate the recovery, run [StrokeSaveReloadTest](../../backend/src/test/java/dev/whiteboard/board/StrokeSaveReloadTest.java) in IntelliJ with JDK 21 and Docker. In the missing-final-notice test, the original SSE connection receives a comment before and after two manual checks. The first check changes the cursor from 0 to 1 and draws the stroke. The second check leaves both the cursor and drawing unchanged. The [phase evidence](../phases/05-durable-recovery.md#p05-m01) records the authorization, paging, failure, and reconnect checks.

Sharing decision is Devlog only for this checkpoint. A later demo can show the same recovery alongside browser integration and cross-instance failover.
