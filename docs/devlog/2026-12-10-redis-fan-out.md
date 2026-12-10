# Committed board notices across two instances

On 10 December 2026, [P05-M03](../phases/05-durable-recovery.md#p05-m03) reached local review on `feature/redis-board-notices`, based on the PR #17 merge `2970832`. Two Spring instances share PostgreSQL and subscribe to the same Redis channel. A initially delivered its own stroke while B timed out. Both instances now forward a committed notice through their Redis subscriber and use their local board-specific SSE connections. [Redis fan-out decision](../adr/0008-publish-committed-board-notices-with-redis.md)

The post-commit boundary puts publication after the durable event. A rolled-back append left no sequence or notice. Retrying the same key through B returned the original sequence without publishing again. With Redis configured to deny publication, A returned the committed receipt and logged the rejection, and B read the event through catch-up. [Integration test](../../backend/src/test/java/dev/whiteboard/board/CrossInstanceBoardUpdatesTest.java)

Run `CrossInstanceBoardUpdatesTest` in IntelliJ with JDK 21 and Docker. The [phase record](../phases/05-durable-recovery.md#p05-m03) has results and scope.

Sharing decision is Devlog only. A future demonstration can pair the two-instance notice with failover and client recovery.
