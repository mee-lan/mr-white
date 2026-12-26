# Recovering a board after failover and measuring replay

On 10 December 2026, [P05-M04](../phases/05-durable-recovery.md#p05-m04) landed on `main` at `dbebb88` after Maven and Chromium CI passed. The first failover test failed with `ConnectException` because the Java watcher's URL still pointed at A after shutdown. The same watcher now opens SSE on B and requests catch-up from its existing cursor. Retrying A's save on B returns the original sequence using the original idempotency key. [PR #19](https://github.com/mee-lan/mr-white/pull/19)

The missed-notice run leaves SSE open and measures recovery at the next scheduled poll. The failover run stops A and measures recovery after an explicit reconnect to B. In the replay comparison, both paths reconstruct the same 1,000 strokes. A snapshot at 900 reduces the events fetched for replay from 1,000 to 100, while both reads still assemble 1,000 strokes. The median read time changed from 2.735 ms to 2.628 ms in the local run.

Use the [measurement command](../../README.md#measure-recovery-and-replay-locally) or run the selected JUnit methods in IntelliJ with JDK 21 and Docker. The [phase record](../phases/05-durable-recovery.md#p05-m04) contains the samples and timing boundaries.

Sharing decision is Devlog only. The timings describe a single local environment.
