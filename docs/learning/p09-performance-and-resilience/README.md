# Phase 09 — Protect writes, observe behavior, and measure capacity

Phase 09 asks two connected questions: how do we protect the shared event log, and what workload can the current implementation demonstrably handle? Maya drawing a blue L should create one durable event. Retrying the save should return the same receipt. If Redis misses the notification, Lee must still recover the event from PostgreSQL. A fast response alone does not prove those properties.

This guide covers **P09-M01 — Limits and operational signals** and **P09-M02 — Load, failure, and snapshot capacity**. It accompanies [PR #24](https://github.com/mee-lan/mr-white/pull/24), merged on 16 December 2026 as `f46a93c` after Maven and Chromium CI passed. Both Phase 09 milestones are completed. The [phase plan](../../phases/09-performance-and-resilience.md) owns task status and dated evidence. [ADR 0015](../../adr/0015-limit-new-drawing-events-in-postgresql.md) owns policy decisions. Snippets below are excerpts from the linked source; surrounding transaction, authorization, and error-handling code still matters.

## P09-M01 — Limits and operational signals

### 1. A token bucket allows bursts while bounding sustained writes

A bucket holds tokens. A new drawing event spends one token; elapsed time refills tokens up to a maximum burst. The configured account budget is 20 events/s with burst 40, and the board budget is 100 events/s with burst 200. If Maya has two tokens available and saves three distinct strokes immediately, the third may receive `429` until refill supplies another token. Other editors share the board budget, while Maya's account budget spans boards.

The refill calculation is `available = min(burst, storedTokens + elapsedSeconds × rate)`. At zero available tokens and 20 tokens/s, the next token takes roughly 50 ms, but the HTTP `Retry-After` header rounds up to a whole second. That header gives guidance; it does not reserve future capacity.

[BoardWriteLimits.spend](../../../backend/src/main/java/dev/whiteboard/board/BoardWriteLimits.java) reads the database clock **after** acquiring the bucket row lock:

```java
// Read database time after waiting for the row lock, not at transaction start.
OffsetDateTime now = jdbc.queryForObject("SELECT clock_timestamp()", OffsetDateTime.class);
double elapsed = Math.max(0, java.time.Duration.between(bucket.updatedAt(), now).toNanos() / 1_000_000_000.0);
double available = Math.min(burst, bucket.tokens() + elapsed * rate);
if (available < 1) {
    metrics.rejected("user".equals(scope));
    throw new Exceeded(scope, Math.max(1, (long) Math.ceil((1 - available) / rate)));
}
```

`FOR UPDATE` serializes competing transactions for the same bucket. Reading time before waiting for that lock would use a stale refill interval. Clamping negative elapsed time prevents a backward clock change from creating tokens; the update also uses `GREATEST(updated_at, ?)` to avoid moving the refill origin backward.

### 2. Share admission and event writes in one transaction

An in-memory bucket on A would not know what B accepted. PostgreSQL gives every app instance the same account/board budgets, and its transaction can roll back admission together with the event. The bucket rows are acquired consistently, account first and board second:

```java
// Called inside the event transaction, after authorization and existing-key lookup.
void admit(UUID board, String username) {
    if (!enabled) {
        return;
    }
    UUID account = jdbc.queryForObject("SELECT id FROM whiteboard.accounts WHERE username = ?", UUID.class, username);
    // Every caller acquires user then board budgets. Rejection rolls both changes back.
    spend("user", account, userRate, userBurst);
    spend("board", board, boardRate, boardBurst);
}
```

This excerpt is from [BoardWriteLimits.admit](../../../backend/src/main/java/dev/whiteboard/board/BoardWriteLimits.java), called from the existing event transaction after acquiring the board lock. If the board bucket rejects after the account token was spent, the exception rolls back both. Invalid shape edits and explicit transaction rollback also restore the budget and board sequence.

The trade-off is extra SQL work and contention on hot account rows. Redis admission would need a separate outage policy: rejecting everything when Redis fails would weaken PostgreSQL-only save availability; allowing everything would abandon the shared limit. These budgets protect committed drawing work. They do not limit every HTTP request, login, read, fork, or connection attempt.

### 3. Resolve a committed retry before spending another token

Suppose Maya's blue L committed at sequence 7, but the response was lost. A retry with the same key should return 7 even when the bucket is exhausted. Checking admission first would incorrectly reject that retry or charge for the same intended edit twice.

[BoardEventStore.appendEvent](../../../backend/src/main/java/dev/whiteboard/board/BoardEventStore.java) checks current write permission, then the prior key, then admission:

```java
if (requestKey != null) {
    OptionalLong prior = findPriorEvent(boardId, username, requestKey, type, payload);
    if (prior.isPresent()) {
        metrics.retried();
        return prior;
    }
}

limits.admit(boardId, username);
```

A matching key/action returns its existing receipt. Reusing the key for different content remains a `409` conflict. Revoked permission is still checked before returning a receipt. A rejected new write allocates no sequence, so Lee never has to interpret a rate-limit rejection as a missing event.

The first two-instance regression expected `429` on B after A exhausted the budget, but observed `201` before shared admission was implemented. [CrossInstanceBoardUpdatesTest](../../../backend/src/test/java/dev/whiteboard/board/CrossInstanceBoardUpdatesTest.java) now proves cross-instance denial, account limits across boards, unchanged retry receipts, rollback/refill, board limits across editors, and competing writers.

### 4. Count committed history separately from notification success

A transaction that rolls back is not a committed event. Redis publication failure after commit does not erase history. The existing after-commit delivery listener records the commit before attempting notification:

```java
@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
void deliver(BoardEvent event) {
    metrics.committed();
    if (redis.isPresent()) {
        // The originating instance receives its own publication through the subscriber.
        redis.get().publish(event);
    } else {
        updates.publishCommittedEvent(event);
    }
}
```

Source: [CommittedBoardEvents](../../../backend/src/main/java/dev/whiteboard/board/CommittedBoardEvents.java). Only the originating app increments the commit counter; receiving the Redis notice on another app does not represent a second commit. A retry also has its own counter instead of another committed-event increment.

[OperationalMetrics](../../../backend/src/main/java/dev/whiteboard/operations/OperationalMetrics.java) records committed events, matching retries, denials by scope, active connections, replay-tail rows, and fixed-bucket operation durations. Spring contributes HTTP, pool, and JVM metrics. The initial metric check failed because the committed-event meter was absent; the real management-endpoint regression now observes it.

| Signal | What it answers | Boundary to explain |
| --- | --- | --- |
| Commit counter | How many originating commits has this process recorded? | Resets on restart; SQL remains durable accounting. |
| Rejection counter | Which budget denied a new write? | Rejected writes are not committed events. |
| Connection gauge | How many local SSE/presence connections are open? | Sum instances for a cluster view. |
| Local send timer | How long did the app's send call take? | Excludes the full queue, recipient receipt, and rendering. |
| Replay rows | How many event-tail rows were reconstructed? | A snapshot's visible objects still need materialization. |

The [Grafana dashboard](../../../ops/observability/grafana/dashboards/whiteboard.json) estimates p95 operation duration from aggregated histogram buckets:

```promql
histogram_quantile(0.95, sum by (le, operation) (rate(whiteboard_operation_seconds_bucket[$__rate_interval])))
```

`rate` uses counter changes over the selected window; `le` preserves bucket boundaries for `histogram_quantile`. Pooling buckets works across instances; averaging independently calculated instance p95 values does not reconstruct a cluster percentile. The result is an estimate from buckets and traffic in the query window, so very low traffic can leave panels empty or unstable.

### 5. Keep diagnostic fields bounded and free of board content

An account UUID or board UUID as a metric label creates a growing set of series. Payloads, credentials, and raw exception messages also create disclosure risks. The logging helper deliberately uses fixed categories:

```java
public void failure(Operation operation) {
    // Fixed fields only: never attach payloads, credentials, URLs, or exception messages.
    LOG.atWarn().addKeyValue("event", "operational_failure")
            .addKeyValue("operation", operation.label()).addKeyValue("outcome", "failure")
            .log("Whiteboard operation failed; inspect operational metrics");
}
```

The optional observability profile enables JSON console diagnostics and a separate loopback management port. The test checks actual Prometheus output, application-port isolation, and absence of synthetic sensitive content. The opt-in dashboard exercise provisions real Prometheus/Grafana and executes every panel query. Loopback local setup is not a deployed authentication/network policy; that belongs to Phase 10. [Metric setup and boundaries](../../../README.md#inspect-operational-metrics-locally)

### P09-M01 practice and debugger walkthrough

In IntelliJ, select JDK 21 and enable Docker. Run these methods in [CrossInstanceBoardUpdatesTest](../../../backend/src/test/java/dev/whiteboard/board/CrossInstanceBoardUpdatesTest.java):

1. `sharesWriteBudgetsAcrossInstancesWithoutChargingRetriesOrConsumingSequences` — break at `limits.admit` and `findPriorEvent`. Follow the first write, a rejected distinct key through B, and the original retry. Explain why the retry bypasses admission.
2. `boardBudgetRollsBackRefillsAndSerializesCompetingInstances` — inspect bucket rows and board head after explicit rollback and board-budget rejection. The test adjusts refill origins instead of waiting for a long wall-clock interval.
3. `exportsBoundedOperationalSignalsOnTheManagementPort` — compare commit, retry, and failure signals. Add VM option `-Dwhiteboard.verifyDashboard=true` to exercise the actual monitoring containers.

CLI equivalent for the class:

```sh
./backend/mvnw -f backend/pom.xml -B -Dtest=CrossInstanceBoardUpdatesTest verify
```

Interview questions: Why put admission in PostgreSQL when Redis is already present? Explain atomic rollback and the outage trade-off. Why must prior-key lookup precede admission? Use the lost response for sequence 7 and the two-instance regression as evidence.

## P09-M02 — Load, failure, and snapshot capacity

### 1. Verify the measuring tool before trusting its throughput

The first bounded [CapacityMeasurementTest](../../../backend/src/test/java/dev/whiteboard/board/CapacityMeasurementTest.java) uses seed 901, three Spring contexts in one JVM, three boards, nine SSE watchers, and small mixed stroke/rectangle bursts. It proves receipts, sequence continuity, full/snapshot equivalence, and recovery after stopping A and pausing Redis. Its small bursts can spend saved tokens; they do not establish sustained capacity.

The larger [OperationalCapacityTest](../../../backend/src/test/java/dev/whiteboard/board/OperationalCapacityTest.java) uses seed 902, three separate child JVMs, a real Nginx proxy, 32 boards/writers, 1,000 SSE observers, and 64 presence sockets. Each board's dependent create/move/delete/undo/redo cycle is serialized. Four Python observer processes keep independent client cursors/projections while the parent schedules writes. Connections ramp at 100/s, and every stream must be active before warmup.

Each app uses a 512 MiB maximum heap, ActiveProcessorCount=2, and a 12-connection pool. PostgreSQL, Redis, and Nginx have explicit Docker CPU/memory limits. **ActiveProcessorCount sizes JVM workers; it is not an OS CPU quota.** Heap limits also exclude native memory. The host still runs the generator and Chromium, so this is a shared-host experiment rather than three isolated machines. [Exact environment, limits, and evidence](../../phases/09-performance-and-resilience.md#final-accepted-profile-verification)

### 2. Distinguish offered work, delayed work, and completed work

An open-loop schedule plans command slots by time, even if earlier commands are slow. A closed-loop client waits before offering the next command and can hide overload by reducing its own offer rate. The driver bounds pending work rather than silently allowing an unlimited queue:

```python
for sample in range(int(rate * seconds)):
    scheduled = start + sample / rate
    await asyncio.sleep(max(0, scheduled - time.perf_counter()))
    if len(pending) >= 512:
        samples['dropped'] += 1
        continue
```

Source: [Workload.run_phase](../../../ops/capacity/workload.py). Each skipped slot increments `generator_dropped`; it never becomes an HTTP request. `dispatch_lag_p95_ms` exposes waiting before per-board dispatch. Completed throughput divides acknowledged commands by the completion interval, which can extend past the scheduled offering window.

At 500 offered events/s, the final diagnostic dropped 924, 680, and 676 of 4,000 slots per window and completed 318–347 events/s. All acknowledged events still verified. Therefore its correctness test passed while the original capacity target failed. A green test must not be paraphrased as “supports 500 events/s.”

### 3. Name the latency clock and report coverage

| Measurement | Starts | Ends | What it includes |
| --- | --- | --- | --- |
| Dispatch lag | Scheduled slot | HTTP dispatch | Generator/board queue delay. |
| HTTP latency | Dispatch | Response receipt | Persistence, proxy/network, and response processing. |
| Request → SSE | Dispatch | Raw recipient SSE receipt | Persistence plus notification and transport. |
| Commit-record → SSE | PostgreSQL recorded commit time | Raw recipient SSE epoch timestamp | Delivery observed by client processes on the same Linux host. |
| Browser visibility | API dispatch | Matching DOM count and canvas pixel color | Notification, client work, rendering, and Playwright/frame polling. |

The disposable benchmark database enables `track_commit_timestamp` and queries `pg_xact_commit_timestamp(xmin)`. Production schema/configuration is unchanged. Wall/monotonic drift and impossible negative latency checks guard the clock comparison, but local scheduling and clock limitations remain. Raw receipt samples are classified by writer/recipient upstream to distinguish same and cross instance paths.

Every steady window in the final profile covered all 50,000 expected raw SSE deliveries. During an app stop or Redis pause, missing notices may be recovered by periodic catch-up rather than raw SSE. A percentile calculated only from received notices cannot describe all outage deliveries. Coverage is reported separately, and independent projections verify the rest.

[The browser probe](../../../ops/capacity/browser-probe.mjs) waits for each stroke's exact color in canvas pixels as well as the accessible drawing count; a response or DOM count alone would not prove paint. All 20 final measured strokes began during scheduled offered-load windows. Login, invitation acceptance, viewer denial, history, and independent fork editing are also checked on its separate board.

### 4. Reduce repeated authorization without caching membership

Three Lee tabs originally made three membership queries for one notice. [BoardUpdates.authorizedSubscribers](../../../backend/src/main/java/dev/whiteboard/board/BoardUpdates.java) now collects the account IDs and takes one fresh lookup for the pass:

```java
Map<UUID, String> current;
try {
    // A fresh statement for this notice/idle pass; never cache membership across notices.
    current = accounts.isEmpty() ? Map.of() : memberships.currentMembers(boardId, accounts);
} catch (RuntimeException exception) {
    connections.forEach(connection -> close(boardId, connection));
    return List.of();
}
```

It closes recipients missing from that result, checks JWT expiry per recipient, and repeats the query on the next notice/idle pass. There is no membership cache across notices. The trade-off is sharing one database-statement view across recipients in a pass, instead of repeating the same lookup per tab.

[The three-tab regression](../../../backend/src/test/java/dev/whiteboard/board/StrokeSaveReloadTest.java) first failed with three individual reads rather than one board query. It now proves one fresh lookup, receipt of the first event, and closure of all tabs after membership removal before the next notice is applied.

### 5. Prove recovery with independent state and durable history

If Lee applied sequence 6 and receives 8, the reducer must not skip 7. The simulator enforces this before advancing its cursor:

```python
if sequence <= self.cursor:
    self.duplicates += 1
    return False
assert sequence == self.cursor + 1, (self.cursor, sequence)
```

Duplicates at or below the cursor are ignored. A gap triggers catch-up in the observer. On reconnect, each observer retains its own projection and cursor. After all load/failure phases, every observer is compared with an authoritative HTTP board view:

```python
assert projection.cursor == drawings[board]['headSequence']
    assert list(projection.shapes.values()) == drawings[board]['shapes']
state['verified'] = len(workload.projections)
```

Sources: [Projection.apply and observer verification](../../../ops/capacity/workload.py). Java separately compares SQL row count, distinct sequences, distinct retry keys, first/last sequence, board head, and total acknowledgments. This catches apparently fast clients that skipped work or a database with duplicated intended writes.

The app-stop recovery clock ends only when all transports are reconnected and every observer has applied a post-fault-dispatched acknowledged event on each board. Redis-pause recovery proves board progress before unpause. A separate restore measurement includes two seconds of stable SSE/presence observation. These failure windows offer only 64 and 32 events/s; they do not establish outage capacity at the steady profile's rate.

### 6. Snapshot cost depends on visible state, not event count alone

Imagine 100,000 events that repeatedly move 1,000 rectangles. A snapshot can replace most of that edit history with 1,000 current objects. Now imagine 100,000 distinct visible strokes: the snapshot still needs to materialize all 100,000 objects.

[LargeReplayCapacityTest](../../../backend/src/test/java/dev/whiteboard/board/LargeReplayCapacityTest.java) compares equivalent boards, with a snapshot at 99,000 and 1,000 tail events:

```java
snapshots.generate(snapshotId, 99_000, 1_000);
double snapshotCreationMs = (System.nanoTime() - started) / 1_000_000.0;
var restored = events.findBoardStrokes(snapshotId, "maya", null).orElseThrow();
assertThat(restored.eventSequences()).hasSize(1_000);
assertThat(JsonMapper.builder().build().writeValueAsString(restored.shapes())).isEqualTo(expected);
assertThat(restored.headSequence()).isEqualTo(100_000);
```

The comparison uses two warmup pairs and seven alternating-order measured pairs. HTTP timings include serialization/transfer but discard the body; they do not measure rendering. With seven samples, nearest-rank p95 is the largest sample.

| Visible objects at 100,000 events | Full HTTP p95 | Snapshot HTTP p95 | Interpretation |
| --- | --- | --- | --- |
| 1,000 repeatedly moved rectangles | 419 ms | 21 ms | Removing long edit history helped. |
| 100,000 one-point strokes | 1.38 s | 1.75 s | Materializing dense state dominated; snapshot was slower. |

The owner retained **manual generation** and deferred automation until a representative trigger exists. Accepted local HTTP budgets are 500 ms for the 1,000-object fixture and 2 s for the dense fixture. Snapshot cutoff, idempotency, and fork semantics are unchanged. Fewer event-tail rows alone are not proof of lower latency.

### 7. The generator and report exporter need regression checks too

Opening all SSE connections together caused proxy connect timeouts and passive quarantine of every app upstream. That setup failure was retained as unverified rather than counted as a write-capacity measurement. Ramping connections and adjusting the benchmark proxy's timeout/passive failure settings allowed the steady fixture to start.

Two reporting defects also mattered. The first immediate psutil CPU sample had an unbounded interval and inflated peaks; sampling now waits after priming, and exports exclude the first CPU row while retaining memory/thread samples. An SSE loop variable also overwrote the stored phase-start timestamp, making browser/load overlap counts unreliable. Measurement version 2 separates those values; historical version-1 overlap counts are invalid. [Python regressions](../../../ops/capacity/test_workload.py) · [CPU-export regression](../../../ops/capacity/test_capture_report.py)

The [exporter](../../../ops/capacity/capture_report.py) requires matching SQL verification and Maven BUILD SUCCESS before preserving a report. It omits process/container/board identities and credentials. Review sanitized output before sharing; private raw logs under `backend/target/capacity/` are overwritten on another run.

### 8. Explain the accepted result and its limits honestly

The owner accepted **200 offered events/s across 32 boards, 1,000 SSE viewers, 64 presence sockets, and up to 1 s p95 commit-record-to-SSE delivery** as a provisional local profile. All three final eight-second windows committed their 1,600 intended writes without generator drops or command failures; 5,664 SQL events and all 1,000 final projections verified. Final delivery p95 was 7.823–19.346 ms, while the earlier corrected 200-events/s run ranged 112–722 ms, demonstrating local variance.

Original 500-events/s and 100/200-ms goals remain **unmet stretch targets**. Short shared-host windows do not establish production, hot-board, connection-storm, or soak capacity. A load budget is a documented test profile; a token-bucket rate is an admission policy. The aggregate rate across 32 boards does not promise the same rate on one board.

Read the [final report](../../../ops/capacity/results/2026-12-16-proxy-200eps.json), [stretch diagnostic](../../../ops/capacity/results/2026-12-16-proxy-500eps.json), and [full dated evidence](../../phases/09-performance-and-resilience.md#accepted-local-profile--16-december-2026) together.

### P09-M02 practice and debugger walkthrough

Prepare Docker, JDK 21, Python dependencies, built frontend assets, and matching Chromium using the [README](../../../README.md#measure-proxy-load-presence-and-large-replay). Then choose a focused exercise:

| IntelliJ entry point | VM options | What to inspect |
| --- | --- | --- |
| `StrokeSaveReloadTest.authorizesOneNoticeForMultipleTabsWithOneBoardMembershipQuery` | None | Three tabs share one board query; removal closes them before the next notice. |
| `CapacityMeasurementTest.measuresASeededThreeInstanceWorkloadAndVerifiesEveryDrawing` | `-Dwhiteboard.measureCapacity=true` | Cursor retention and final verification through surviving B. |
| `OperationalCapacityTest.measuresProxyCapacityPresenceAndFailureRecovery` | `-Dwhiteboard.measureOperationalCapacity=true` | Child-process setup, sanitized final report, and SQL summaries. |
| `LargeReplayCapacityTest.comparesOneHundredThousandEventsWithAnEquivalentSnapshotAndHttpResponse` | `-Dwhiteboard.measureLargeReplay=true -Xmx1536m -XX:ActiveProcessorCount=2` | 100,000 full rows versus 1,000 tail rows and equal drawings. Add `-Dwhiteboard.replay.visibleObjects=1000` for the edit-heavy fixture. |

The operational harness requires Linux. Child JVMs need their own remote debugger configuration if you want to stop inside their request handling. Prefer the focused authorization test for that walkthrough. **Do not use breakpoint-paused executions as performance evidence.** Inspect captured reports after an uninterrupted run.

```sh
python3 -m unittest discover -s ops/capacity -p 'test_*.py'
./backend/mvnw -f backend/pom.xml -B -Dwhiteboard.measureOperationalCapacity=true \
  -Dtest=OperationalCapacityTest verify
```

Interview questions: How can a capacity run pass correctness while failing its throughput target? Explain scheduled slots, dropped work, delayed completion, and independent verification. Why can a snapshot be slower with the same event count? Compare visible-state materialization, tail rows, equality checks, and the two measured fixtures.
