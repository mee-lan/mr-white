# Phase 09 — Performance and resilience

[Roadmap](../../PLAN.md) · [Workflow and Definition of Done](../README.md)

## Objectives and prerequisites

Measure capacity and recovery honestly, add protective limits, and expose system behavior.

**Status — completed.** Both milestones were integrated through [PR #24](https://github.com/mee-lan/mr-white/pull/24) on 16 December 2026. [Verified integration](#verified-integration--16-december-2026) records the merge and checks.

Prerequisites — P05 correctness and recovery. Final workloads include P06–P08 features.

## Execution

Task order below follows dependencies within this phase. Status is maintained here. Completed entries describe integrated evidence, and historical test results are explicitly labeled.

<a id="p09-m01"></a>

## P09-M01 — Limits and operational signals

Dependencies — P05-M04, P06-M02.

| Task | State | Work and deliverable |
| --- | --- | --- |
| P09-M01-T01 | completed | Define per-user/board rate limits, retry treatment, rejection behavior, metrics, and diagnostic fields. |
| P09-M01-T02 | completed | Implement limits, application metrics, structured diagnostics, and useful dashboards without sensitive payloads. |

**Technical approach and trade-offs.** Measure request rate, committed events, active connections, errors, fan-out latency, snapshot/replay cost, pool saturation, and JVM health. Distinguish accepted commits from transient notice failures.

**Acceptance and validation.** Limits are tested across instances and do not corrupt sequences or retries. Dashboards expose latency and errors under a known workload. Credentials and user content stay out of diagnostic labels/logs.

**Evidence or first check.** Use boundary and multi-instance tests plus a documented dashboard exercise.

### First slice — durable drawing budgets

On 15 December 2026 the first two-instance test expected `429` after the account budget was spent through A, but B returned `201`. The PostgreSQL admission implementation now rejects that second new save while returning the original receipt for a committed retry. Both bucket changes share the event transaction. The second regression checks rollback, board-wide rejection across users, refill, concurrent writers, and successful writes after Redis rejects publication. The generated OpenAPI contract includes `429` and `Retry-After` on all five drawing command routes. [ADR 0015](../adr/0015-limit-new-drawing-events-in-postgresql.md)

The focused Maven Wrapper `verify` run passed 35 tests, skipped one opt-in measurement, and reported zero Checkstyle violations. The migration compatibility fixture needed its direct `BoardEventStore` constructor updated for the new admission dependency. Full `./backend/mvnw -f backend/pom.xml -B -o verify` then passed on 15 December 2026: 76 tests reported, 73 passed, three opt-in measurement checks skipped, zero failures/errors, and zero Checkstyle violations. `git diff --check` and changed/new Markdown local paths and anchors also passed. No browser suite was rerun for this backend-only slice; PR #23 browser CI covers the merged Phase 08 baseline. This is branch work on `feature/p09-limits-and-signals`; P09-M01 remained in progress at that first-slice checkpoint.

The local profile enables provisional budgets. Other profiles require `whiteboard.limits.enabled=true`, with identical settings on all instances. The browser uses its existing manual Retry flow after a rejected save. [Configuration and IntelliJ checks](../../README.md#configure-durable-drawing-write-budgets)

### Operational signals and dashboard slice

The initial metrics check failed with `MeterNotFoundException` for `whiteboard.events.committed`. The after-commit counter now records one originating commit through rollback and cross-instance retry checks. Redis publication failures increment their own outcome timer while catch-up still returns the committed event. Additional metrics count matching retries, budget denials, open SSE/presence connections, replay-tail rows, and fixed-bucket durations for notice publication, local sends, presence state refresh, replay, and snapshots. Spring supplies HTTP, pool, and JVM signals. [Metric definitions and boundaries](../../README.md#inspect-operational-metrics-locally)

The optional observability profile exposes Prometheus on a separate loopback management port and enables JSON console output. Fixed failure fields omit content and raw exceptions. The endpoint test checks HTTP application-port isolation, real metric output without synthetic identity/content, and structured diagnostic fields during Redis publication failure. Its opt-in dashboard exercise passed on 15 December 2026 using disposable Prometheus 3.8.0 and Grafana 12.3.0: the 13-panel dashboard was provisioned, its data source returned the known commit count, and every PromQL expression returned success. The targeted Wrapper `verify` run passed with zero Checkstyle violations. Compose configuration also passed `docker compose -f ops/observability/compose.yaml config --quiet`.

Local send timers exclude full fan-out and browser rendering. These boundaries are explicit in the dashboard and README; P09-M02 still owns end-to-end measurements. Monitoring containers are opt-in to keep routine CI bounded. The structured-log test exposed an older assertion that expected key/value fields in default text output; default output now checks the fixed message and the observability test verifies JSON fields.

Full backend Wrapper `verify` passed on 15 December 2026 with 77 tests reported: 74 passed, three opt-in measurement checks skipped, zero failures/errors, and zero Checkstyle violations. Changed/new Markdown paths and anchors and `git diff --check` passed. No browser suite was rerun for this backend/operator-config slice. P09-M01 tasks were ready for review and unmerged at that checkpoint; existing owner edits were preserved.

**Review checkpoint.** Owner authorized review and commit of P09-M01, then continuing P09-M02 on the same branch with one PR after Phase 09. Review found no blocking code issues. A focused assertion additionally checks that an exhausted account budget rejects a write on a different board without advancing its head. At this historical checkpoint P09-M01 stayed `review` until the final Phase 09 PR was integrated.

**P09-M01 handoff.** P09-M01 was committed as `b0db25e` after the cross-board user-budget regression passed Wrapper `verify` with zero Checkstyle violations. P09-M02 then continued under the owner-approved same-branch sequence and both milestones were integrated through PR #24. Additional endpoint budgets remain a separate scope decision; the current drawing-event budget is not comprehensive abuse protection.

<a id="p09-m02"></a>

## P09-M02 — Load, failure, and snapshot capacity

Dependencies — P09-M01, P05-M04, required Phase 07–08 features.

| Task | State | Work and deliverable |
| --- | --- | --- |
| P09-M02-T01 | completed | Define load generator, reproducible seeds, board distribution, latency boundaries, warmup/repetition, and resource limits. |
| P09-M02-T02 | completed | Evaluate a proxy and three-instance workload against the original targets, and decide automated snapshot scheduling from replay measurements. |
| P09-M02-T03 | completed | Run steady load, an instance stop, Redis disruption, and replay comparisons. Publish results, revised budgets, and limitations. |

**Technical approach and trade-offs.** The original targets in PLAN.md are hypotheses. Separate persistence, notification, and rendered visibility latency. Preserve the simpler two-instance recovery reproduction. Snapshot automation must remain repeatable and compatible with multiple workers.

**Acceptance and validation.** Report achieved throughput, connection counts, percentiles, error rates, resources, event rows read, and recovery timing. After failures verify gap-free committed ordering, duplicate-free application, and replay equality. Record target revisions with evidence.

**Evidence or first check.** Start with a small bounded workload that verifies its own event counts before scaling. Reuse P5-D3/D4 measurements for continuity.

### Seeded three-instance baseline

P09-M02 began after review and commit `b0db25e`. `CapacityMeasurementTest` is an opt-in, bounded first workload using seed 901, three app contexts sharing PostgreSQL and Redis, three boards, nine real HTTP/SSE watchers, one serial writer per board, and three repetitions of four events per board. Writers rotate across the three instances and alternate strokes with rectangles. One warmup event per board is excluded. Limits remain enabled with the P09-M01 defaults; only the two existing demo identities are used in this small baseline.

Each HTTP command cycle includes a board read for CSRF and the write receipt. Its latency includes both requests. Request-to-all-watchers timing includes that cycle and the Java watcher's catch-up/reducer application, sampled with five-millisecond polling. It is not commit-to-fan-out or browser rendering latency. Each repetition reports achieved accepted throughput and nearest-rank p50/p95/p99 samples only after its jobs succeed. Every receipt is checked. Final checks compare consecutive SQL event sequences, board heads, all nine watcher projections, full replay, and snapshot replay. Any failure prevents reporting a successful completed run.

PostgreSQL is limited to two CPU cores and 512 MiB; Redis to one core and 256 MiB. Each app pool is capped at four connections. All three apps and clients share the test JVM and host scheduling; the run prints its processor count and maximum heap. This first baseline has no proxy and generates no presence traffic. It is not a resource-isolated three-server capacity claim and does not evaluate the original 1,000-connection, 500-events/second, or 100,000-event targets. Snapshot samples use a tiny 13-event board with a 12-event snapshot, 15 full-first paired reads, and a warm shared database cache. They verify the measurement path and equality rather than justify snapshot scheduling.

After the baseline, the harness closes instance A, reconnects its three watchers through B while retaining their cursors, writes one event per board through B, and waits for convergence. The instance-stop clock starts before stream closure and app shutdown and ends after all three boards' new events are applied. It then pauses the entire Redis container, writes one event per board through C, and requires all nine watchers to converge through PostgreSQL catch-up while Redis is still paused. The Redis-pause clock includes pause control, writes (including bounded publication timeouts), and watcher recovery. Redis is unpaused in a `finally` block. Final checks through B require consecutive sequences, heads, watcher projection equality, and full/snapshot replay equality at 15 events per board. Reconciliation remains at the existing production cadence; the test does not shorten recovery intervals.

The initial harness compile identified a Jackson generic assertion ambiguity and checked stream cleanup; both were corrected before running it. The first app-stop run reached both recovery checks, then its final verifier failed because it still held A's closed database pool. Verification now obtains its database connection through surviving B. Use the [README command](../../README.md#measure-a-seeded-three-instance-baseline). These were open at the bounded baseline; the later process-isolated workload and owner decisions below dispose of them.

#### Bounded-run evidence

The final baseline/failure run on 15 December 2026 passed `./backend/mvnw -f backend/pom.xml -B -o -Dwhiteboard.measureCapacity=true -Dtest=CapacityMeasurementTest verify`: one opt-in test passed and zero Checkstyle violations. The JVM reported 16 processors and a 3,966 MiB maximum heap. These are test-JVM/host observations, not separate app resource allocations or measured peak resource consumption.

| Repetition | Commits / errors | Elapsed seconds | Achieved events/s | HTTP cycle p50 / p95 / p99 ms | Request to all watchers p95 ms |
| --- | --- | --- | --- | --- | --- |
| 1 | 12 / 0 | 0.245 | 49.024 | 44.585 / 80.315 / 80.315 | 89.075 |
| 2 | 12 / 0 | 0.178 | 67.505 | 34.518 / 44.101 / 44.101 | 57.708 |
| 3 | 12 / 0 | 0.190 | 63.248 | 28.527 / 44.581 / 44.581 | 69.954 |

Each row has only 12 samples, so nearest-rank p95 and p99 are both the maximum sample. The bursts can spend saved budget tokens; this is not a sustained capacity estimate. An earlier baseline-only run achieved 40.396–55.555 events/s with request-to-watcher p95 83.739–117.001 ms, illustrating local variance. Neither run is comparable to a pure fan-out latency target.

Instance stop/reconnect/apply took 164.710 ms for three affected watchers and three new events. Redis pause/write/catch-up took 3,686.120 ms for three new events, all applied before unpausing Redis. Final SQL heads and gap-free sequences were 15 per board (45 events overall), and all nine watcher projections equaled full and snapshot replay. Snapshots reduced tail rows from 13 or 15 to one. Full-first warm replay medians were 1.556–2.245 ms at 13 events and 1.773–1.826 ms at 15; snapshot medians were 1.806–2.908 ms and 2.214–2.377 ms respectively. No latency benefit or automation threshold is established at this size.

No production code changed in this slice. Targeted verification compiles all tests and runs Checkstyle; the previous full-suite evidence belongs to P09-M01. Documentation paths/anchors and diff whitespace were checked separately. At that historical baseline, T01–T03 remained open for the broader controlled workload, resource sampling, and owner decisions recorded below. No PR has been created, per the owner's instruction to wait for all of Phase 09.

### Process-isolated proxy and representative replay work

The next harness is `OperationalCapacityTest`, supported by `ops/capacity/workload.py` and the real-canvas `browser-probe.mjs`. Linux, Python/aiohttp/psutil, built frontend assets, and matching Playwright Chromium are required. It uses seed 902, 32 writer accounts/boards, separate app JVMs, a real Nginx proxy, SSE observers, and two presence participants per board. Production write/lease limits remain enabled. Commands include freehand, rectangle, ellipse, text, move, delete, undo, and redo. A bounded open-loop scheduler reports offered rate, generator drops, queue delay, completed rate, HTTP status/retries, same/cross-instance request-to-SSE timing, connection samples, and sampled process/container resources. [Exact commands and boundaries](../../README.md#measure-proxy-load-presence-and-large-replay)

The complete small fixture (4 boards, 12 SSE observers, 8 presence sockets, 16 offered events/s) passed on 15 December 2026 with 448 SQL-verified events and every projection equal. Presence and SSE recovered after an app stop and Redis pause. The browser verified 20 measured strokes (two warmups excluded); request-to-verified-canvas p50/p95/p99 was 56.052/61.925/65.265 ms. It also verified username invitation acceptance, viewer mutation rejection, historical reads, fork prefix copying, and an independent child edit. This is a small-profile result, not evidence at 500 events/s. Its originally reported overlap count is not retained as evidence because version-1 phase timestamps were later found unreliable.

Harness checks exposed startup connection-refusal handling, missing Nginx notice logging for its wait condition, missing matching Chromium, a Docker Java descriptor-limit overload, and cancellation cleanup of a resource-sampling subprocess. These were corrected without production contract changes. The first target attempt plateaued at 939 SSE connections plus 64 presence sockets before write warmup, so it was rejected as unverified. Descriptor budgets are now explicit: generator at least 8,192 and Nginx 65,536, with app limits recorded. The target-sized retry is recorded below once it has completed; no plateau or failed setup is counted as application throughput evidence.

#### 100,000-event replay profiles and owner decisions

`LargeReplayCapacityTest` passed both profiles with equal full and snapshot drawings. PostgreSQL was limited to 2 CPU / 768 MiB; the Java heap to 1,536 MiB with ActiveProcessorCount=2. Both profiles use two warmup pairs and seven alternating-order measured pairs, with an equivalent snapshot at 99,000 and a 1,000-event tail. P95 is the maximum of seven samples and does not establish a production latency distribution.

| Visible state at 100,000 events | Full replay p50 / p95 ms | Snapshot replay p50 / p95 ms | Full HTTP p50 / p95 ms | Snapshot HTTP p50 / p95 ms | Snapshot creation ms |
| --- | --- | --- | --- | --- | --- |
| 100,000 one-point strokes | 572.258 / 664.532 | 834.975 / 1110.347 | 1136.632 / 1377.336 | 1371.675 / 1748.722 | 2561.187 |
| 1,000 rectangles, repeatedly moved | 331.396 / 410.168 | 10.354 / 11.623 | 398.188 / 419.360 | 18.038 / 21.214 | 431.019 |

Each full replay reads 100,000 event rows. Snapshot replay reads 1,000 event-tail rows **plus the snapshot's visible objects**. The dense profile still materializes 100,000 objects, so fewer event rows did not improve latency. HTTP samples include serialization and transfer of the API view; response bodies are discarded rather than rendered in a browser.

The owner explicitly chose **manual snapshot generation for this release**, with automation deferred until a representative trigger is established. Existing cutoff/idempotency semantics remain unchanged. The owner also approved provisional local HTTP budgets of **500 ms at 100,000 events / 1,000 visible objects**, and **2 s at 100,000 visible objects**. The original undifferentiated 500 ms target was not met by the dense profile and has explicit owner disposition; neither budget is a service guarantee. [Recorded policy](../adr/0015-limit-new-drawing-events-in-postgresql.md#measured-replay-disposition)

### Owner pause checkpoint — 15 December 2026

**Historical pause, resumed by the owner on 16 December 2026.** Branch: `feature/p09-limits-and-signals`. P09-M01 remains committed as `b0db25e`. P09-M02 and the later SSE optimization are saved locally but uncommitted. No PR was created; the owner wants one PR after all of Phase 09 is ready. Pre-existing AGENTS, learning/Phase 05–06 documentation, and Compose edits remain preserved outside the Phase 09 commit.

**Verified since the bounded baseline:**

- Both 100,000-event replay profiles passed, and the owner approved manual snapshots plus local HTTP budgets of 500 ms for 1,000 visible objects and 2 s for 100,000 visible objects.
- A three-tab regression first observed three individual membership queries instead of one board query. SSE authorization now batches a fresh membership lookup per notice/idle pass, without a cache. JWT expiry is still checked per recipient. A committed removal closes every affected tab before the next notice is delivered. The complete backend suite then passed **75 tests**, skipped six opt-in checks, and reported zero Checkstyle violations. [Regression](../../backend/src/test/java/dev/whiteboard/board/StrokeSaveReloadTest.java)
- The 1,000-SSE/64-presence fixture verified all final client projections and SQL event counts before and after batching. Before batching, the run verified 7,934 events but completed only 139.047–194.625 events/s under the offered 500 events/s. [Artifact](../../ops/capacity/results/2026-12-15-proxy-before-batching.json)
- A batched run using one observer process verified 12,864 events but accumulated large generator delay; it is not accepted as proof of sustained offered load. [Artifact](../../ops/capacity/results/2026-12-15-proxy-batched-single-observer-process.json)
- The generator was split into four observer processes, separate from writer scheduling. The subsequent 500-events/s attempt verified **10,008 events and all 1,000 projections**, with 64 presence sockets recovered after failure injection. Three eight-second steady windows completed 262.020, 300.348, and 375.050 events/s and dropped 1,366, 1,095, and 395 offered slots. Steady raw-SSE sample coverage was 100%; PostgreSQL commit-record-to-SSE p95 was approximately 400–775 ms. The original 500-events/s and 100/200-ms delivery targets remain **unmet for this resource/workload profile**, not silently revised. [Artifact](../../ops/capacity/results/2026-12-15-proxy-500eps.json)

The fixture now enables PostgreSQL `track_commit_timestamp` only in its disposable database and uses `pg_xact_commit_timestamp(xmin)` to separate recorded commit time from raw SSE receipt. It checks wall/monotonic drift, reports same/cross-instance samples and their coverage, and excludes incomplete delivery samples from any claim of an outage-wide latency distribution. No event schema or production database configuration changed. Four observer processes preserve each client's own cursor/projection; final verification still checks all 1,000 clients. A real browser probe measures canvas visibility. Later reporting review found the stored phase-start timestamp could be overwritten by a delivery timestamp; browser overlap counts in measurement-version-1 artifacts are therefore invalid and exported as null. Delivery latency, throughput, and correctness are unaffected. See the final measurement-version-2 artifact below for verified overlap. Historical process CPU peaks are also omitted where the initial unbounded psutil interval cannot be separated; memory/thread and container samples remain valid.

**Historical failed run / original resume action:** The attempt at `-Dwhiteboard.capacity.rate=200` failed during warmup after bounded retries returned HTTP 502 at board index 11, ordinal 0. It acknowledged some warmup writes but did not verify SQL/projection equality and supports **no 200-events/s capacity claim**. [Unverified artifact](../../ops/capacity/results/2026-12-15-proxy-200eps-unverified.json) Inspect the preserved, ignored `backend/target/capacity/pause-200eps/` logs before rerunning; that folder contains `driver.log`, `proxy.log`, `app-*.log`, and the unverified report. No out-of-memory/startup-failure marker was found in those app logs at pause. Owned measurement processes and disposable PostgreSQL/Redis/Nginx containers were checked after the test's cleanup.

That diagnosis and target disposition were completed on 16 December 2026 as recorded below. At that resume checkpoint T01–T03 awaited review/integration; they are now completed following the verified PR #24 merge below.

Useful commands:

```sh
./backend/mvnw -f backend/pom.xml -B -Dwhiteboard.measureOperationalCapacity=true \
  -Dwhiteboard.capacity.rate=200 -Dtest=OperationalCapacityTest verify
./backend/mvnw -f backend/pom.xml -B verify
python3 -m unittest discover -s ops/capacity -p 'test_*.py'
```

In IntelliJ use `OperationalCapacityTest.measuresProxyCapacityPresenceAndFailureRecovery` with JDK 21, Docker, `-Dwhiteboard.measureOperationalCapacity=true`, and `-Dwhiteboard.capacity.rate=200`. Python dependencies and built Playwright assets remain required as described in the README.

### Resume investigation — 16 December 2026

The preserved 200-events/s failure began with Nginx connect timeouts while opening SSE connections, followed by passive quarantine of every upstream (`no live upstreams`) and warmup POST 502s. No app startup-failure or out-of-memory marker was found. The unverified artifact remains retained as a simultaneous-connection-burst failure, not a write-throughput measurement. The benchmark now ramps SSE connections at 100/second, spreading initial catch-up and subsequent two-second client timers, and uses three connect failures plus a three-second connect timeout before passive quarantine. All 1,000 streams must still be active before warmup; offered write windows, production limits, and final correctness checks are unchanged. This is a harness topology refinement, not a production proxy deployment change.

### Accepted local profile — 16 December 2026

The owner explicitly accepted **200 offered events/s, 1,000 SSE viewers, 64 presence sockets, and up to 1 s p95 commit-record-to-SSE delivery** as the provisional local operating profile. Original 500-events/s throughput and 100/200-ms delivery targets remain **unmet stretch goals**. This is an evidence-based target revision for the bounded shared-host fixture, not a service guarantee. Per-account 20/s (burst 40) and per-board 100/s (burst 200) write budgets remain unchanged; 32-board distribution does not prove a single hot board can support the aggregate rate.

The first corrected 200-events/s run committed all 1,600 intended commands in each eight-second window, with zero generator drops, command failures, steady read errors, or steady SSE reconnects. Completion rates were 193.099–199.550 events/s; same/cross commit-record-to-SSE p95 ranged 112–722 ms with complete raw-delivery coverage. All 1,000 projections and 5,664 SQL events verified. [Initial accepted-profile evidence](../../ops/capacity/results/2026-12-16-proxy-200eps-initial.json) A subsequent run verified the same totals at 199.609–199.786 events/s and 7.990–20.055 ms delivery p95, demonstrating substantial local variance. Its superseded browser overlap count is not used. [Repeat evidence](../../ops/capacity/results/2026-12-16-proxy-200eps-repeat.json)

The corrected-ramp 500-events/s diagnostic still dropped 924, 680, and 676 of 4,000 offered slots per window; completed rates were 318.096, 332.079, and 346.996 events/s. Commit-record-to-SSE same/cross p95 ranged 188.686–484.774 ms with full steady raw coverage. All 10,584 acknowledged events and client projections verified, so correctness passed while the throughput/delivery stretch goals failed. The scheduler drop and roughly 1.9 s p95 dispatch backlog prevent claiming a sustained 500-events/s admission rate. [Final stretch diagnostic](../../ops/capacity/results/2026-12-16-proxy-500eps.json)

Reporting review found and fixed two measurement defects: the immediate psutil CPU interval inflated peaks, and an SSE timestamp shadowed the stored phase start. Exported CPU peaks exclude the first row while retaining all memory/thread samples; future sampling also waits one second after priming. Version-1 phase timestamps and browser-overlap counts are labeled invalid. Dedicated Python regressions cover both defects alongside gap/projection rules. No production drawing behavior changed for these reporting fixes.

#### Final accepted-profile verification

The measured host was Linux x86_64 (kernel 6.17.0-35), AMD Ryzen 7 4800H, 16 logical CPUs, 15.49 GiB RAM, OpenJDK 21.0.13.1, Python 3.12.3, aiohttp 3.14.5, and psutil 5.9.8. Fixture image tags are PostgreSQL `postgres:17`, Redis `redis:7-alpine`, and Nginx `nginx:1.28-alpine`; Chromium was 159.0.8154.6. Image tags may resolve differently on a future run. Background host work was not isolated.

The final default-rate run passed Wrapper `verify` with measurement version 2, including the CPU interval and phase-start fixes. Three eight-second steady windows each committed all **1,600 intended writes**, with **zero dropped slots, command failures, read errors, or SSE reconnects**. Every window sampled all 1,000 streams and covered all 50,000 expected raw deliveries. All **1,000 client projections**, 32 board heads, unique retry keys, and **5,664 gap-free SQL events** verified after warmup, steady work, app stop, and Redis disruption. [Sanitized final report](../../ops/capacity/results/2026-12-16-proxy-200eps.json)

| Window | Completed events/s | HTTP p50 / p95 / p99 ms | Commit-record → SSE same / cross p95 ms | Dispatch lag p95 ms |
| --- | --- | --- | --- | --- |
| 1 | 199.629 | 23.691 / 50.891 / 68.996 | 19.346 / 19.279 | 3.033 |
| 2 | 199.514 | 18.102 / 32.092 / 50.847 | 13.332 / 14.426 | 2.657 |
| 3 | 199.851 | 12.743 / 18.955 / 24.815 | 7.823 / 8.344 | 1.438 |

The real Chromium probe verified 20 measured canvas strokes; all 20 began during scheduled offered-load windows. Request-to-verified-pixel p50/p95/p99 was **75.480 / 102.322 / 128.785 ms**, including Playwright/frame polling. Its separate board also verified login, board creation, invitation acceptance, viewer write rejection, history, and independent fork editing. This is a small browser sample, not a production percentile guarantee.

After A stopped, all streams/presence sockets reconnected and every observer applied a post-fault-dispatched event on all 32 boards within **556.092 ms** of completed fault injection. The 64-events/s failure window committed all 512 writes. With Redis still paused, every observer applied the first post-pause event on all boards within **4,109.088 ms**; all 256 intended writes at 32 offered/s eventually committed, but publication timeouts extended completion to 10.717 s (23.886 completed/s). After unpause, stable SSE/presence recovery took **2,458.829 ms**, including a two-second stability observation. App-stop read errors/reconnects are expected and reported. Raw SSE coverage fell to 98.725% in the app-stop window and 50% during Redis pause: outage percentiles cover received notices only. PostgreSQL catch-up and final projection equality prove recovery for the remaining events.

Sampled app RSS peaks were **464.6 / 501.1 / 489.2 MiB**, with CPU peaks **304.3 / 316.5 / 319.2%** and thread peaks **110 / 176 / 176**. CPU uses one core as 100%; ActiveProcessorCount=2 sizes JVM workers but supplies no OS quota. Heap caps exclude native memory. Four observer workers peaked at **63.3–63.6 MiB RSS**, parent generator at **81.6 MiB**. Sampled container memory peaks were PostgreSQL **159.1 / 768 MiB**, Redis **6.566 / 256 MiB**, Nginx **53.2 / 128 MiB**. The JSON includes CPU/container samples and descriptor limits. Approximate sampling misses short peaks; child Chromium resource use is not aggregated into generator RSS. No out-of-memory event was observed.

The profile is limited to one shared Linux host, 32 independently serialized mixed-command boards, 1,000 simulated SSE clients, 64 presence sockets, short warm windows, and reduced-rate failure injection. It does not establish hot-board, connection-storm, deployment, prolonged outage, or soak capacity. Production event schemas, ordering, retries, snapshot/fork semantics, and reconnect cadence remain unchanged. Manual snapshots and the accepted 500 ms / 2 s replay budgets are retained.

**Handoff checks.** Python gap/projection and reporting regressions: four passed. Browser probe JavaScript syntax and Python compilation passed. Final `./backend/mvnw -f backend/pom.xml -B -o verify` passed on 16 December 2026: 81 tests reported, **75 passed**, six opt-in measurements skipped, zero failures/errors, and zero Checkstyle violations. The operational accepted-profile and 500-events/s diagnostic each separately passed their opt-in correctness checks; the original capacity stretch goals remain unmet as recorded above. Phase 09 Markdown paths/anchors, 52 unique task definitions, sanitized artifact identity/credential review, and `git diff --check` passed. No full frontend suite was rerun because UI source is unchanged; the real Chromium canvas probe ran inside the measured workload. The owner authorized P09-M02 review/commit and the final Phase 09 PR on 16 December 2026. Pre-commit review found no blocking correctness or security issue. The focused three-tab authorization regression passed Wrapper `verify` again (one test, zero Checkstyle violations), all four Python regressions passed, and report parsing/privacy plus accepted-profile invariants passed. Earlier full-suite and opt-in measurements above were inspected rather than relabeled as new runs. No production code changed during that review; integration was pending until the verified merge below.

## Phase completion and exclusions

Complete when all required tasks meet their milestone acceptance and the [shared Definition of Done](../README.md#definition-of-done). Deliverables are the working increments above, regression evidence, updated API/setup/design references where affected, and recorded decisions.

Excluded — Unsubstantiated performance guarantees, mandatory Kafka, and premature sharding.

## Decisions and next action

Phase 08 merged through PR #23 on 15 December 2026. The owner authorized starting Phase 09 after the pre-implementation briefing. The first slice implements shared PostgreSQL token buckets for new durable drawing events (stroke, clear, shape edit, undo, redo). Authorization and existing-key lookup precede admission; both budgets and the event share one transaction. Redis outages do not bypass enforcement or block PostgreSQL-only writes. Initial configurable budgets are 20 events/second per account (burst 40) and 100 per board (burst 200), provisional until measurement. Rejections return 429 with Retry-After and consume neither budget nor sequence. This is a committed-write budget, not an HTTP flood defense. Authentication, management, forks, reads, and connection admission need separate endpoint policies before claiming comprehensive protection.

P09-M02 implements the measured local proxy fixture and records owner disposition of throughput, delivery, replay, and manual snapshot policy. All five Phase 09 tasks are completed after verified integration. P09-M01 (`b0db25e`), P09-M02 (`a3e5256`), and the requested learning guide (`26731ab`) were integrated together through PR #24. The [learning guide](../learning/p09-performance-and-resilience/README.md) covers both milestones with source excerpts, trade-offs, checks, and IntelliJ exercises.

### Verified integration — 16 December 2026

The owner requested review and conditional merge. Review found no blocking issues in the transactional write budgets, retry/rollback behavior, fresh SSE authorization, operational boundaries, or measurement dispositions. GitHub confirmed both **Maven verify (Java 21)** and **Browser E2E (Chromium)** succeeded on exact head `26731ab5b3a504c600c61a39dda318268ca9a6d2`. [Verified CI run](https://github.com/mee-lan/mr-white/actions/runs/49720884908) Four Python projection/reporting checks and PR diff whitespace also passed during merge review. Copilot did not supply a code review because its quota was exhausted; that comment was not treated as review evidence.

[PR #24](https://github.com/mee-lan/mr-white/pull/24) was merged as [`f46a93c`](https://github.com/mee-lan/mr-white/commit/f46a93c6f64aabc9ec09a016c02ba42b12cc75dc). GitHub reported `merged=true` with the reviewed head unchanged; the local checkout fast-forwarded to that merge on `main`. The merged tree matches the CI-tested head. No deployment or production performance guarantee is claimed.

The accepted provisional profile remains 200 offered events/s across 32 boards, 1,000 SSE viewers, 64 presence sockets, and up to 1 s p95 recorded-commit-to-SSE delivery. The original 500-events/s and 100/200-ms goals remain unmet stretch goals. Snapshots remain manual, with accepted local HTTP budgets of 500 ms for 1,000 visible objects and 2 s for 100,000 visible objects at 100,000 events. Phase completion uses the owner's recorded dispositions rather than claiming the original targets were met.

**Next action.** Refine [P10-M01 — Reproducible release artifact](10-release-and-operations.md#p10-m01) and provide its pre-implementation briefing. Phase 10 implementation has not started. Unrelated owner edits remain preserved.

## Change record

| Date | Change | Reason and evidence |
| --- | --- | --- |
| 2026-12-07 | Establish P09 milestone IDs and this phase ledger. | Owner-approved consolidation. See [migration record](../devlog/documentation-consolidation.md). |
| 2026-12-15 | Start P09-M01 after PR #23 integration. | First drawing-budget regression failed with 201 instead of 429, then passed with shared transactional budgets. |
| 2026-12-15 | Move P09-M01 to review after metrics and dashboard verification. | Full backend verification passed 74 tests; the real Prometheus/Grafana exercise queried the known workload and all 13 panels. |
| 2026-12-15 | Begin P09-M02 after reviewed commit `b0db25e`. | Owner approved one final Phase 09 PR; seeded three-instance workload, app stop, Redis pause, and replay equality passed locally. |
| 2026-12-16 | Move P09-M02 to review with owner-approved local budgets. | Corrected connection ramp passes the 200-events/s profile; 500 events/s remains an unmet stretch goal. Final reports distinguish raw delivery from outage catch-up and correct sampler/timestamp defects. |
| 2026-12-16 | Review and commit P09-M02; open the single Phase 09 PR. | No blocking findings; focused authorization regression and four Python checks passed. Commit `a3e5256`, PR #24, and a code-linked learning guide for both milestones. |
| 2026-12-16 | Complete P09-M01 and P09-M02 after verified merge. | PR #24 merged as `f46a93c`; exact-head Maven and Chromium CI passed. Accepted local budgets and unmet stretch goals remain explicit. Next action is P10-M01 refinement. |
