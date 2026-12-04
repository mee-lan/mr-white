# Phase 5 requirements and acceptance criteria

**Status:** Ready for owner review. The baseline is merged. The four remaining checkpoints describe planned behavior and its verification.

Phase 5 demonstrates reliable whiteboard reads and live collaboration across two Spring Boot instances. A collaborator can load a historical board, receive live updates across instances, and recover all committed strokes after a notification or one app instance is lost. PostgreSQL holds the authoritative board history. Snapshots accelerate reconstruction, Redis Pub/Sub distributes live notices, and the Java demo client applies events fetched from PostgreSQL.

See the [project brief](../project-brief.md), [delivery plan](../delivery-plan.md), and [Phase 5 study guide](concepts.md). Staging deployment and release are Phase 6 work. The Phase 5 demo runs locally with a Java HTTP/SSE client, explicit app URLs, and manually generated snapshots.

## Baseline — Concurrent writes and retries

PRs [#8](https://github.com/mee-lan/mr-white/pull/8) and [#9](https://github.com/mee-lan/mr-white/pull/9) are merged. Carry these behaviors forward as regression checks.

| ID | Requirement | Acceptance criteria |
| --- | --- | --- |
| P5-B1 | Each board has one ordered history. | Two overlapping successful saves on the same board get distinct, consecutive sequences. A rolled-back append leaves the next sequence available. |
| P5-B2 | A retried save is safe. | For the same board, user, key, and stroke, a retry returns the original `201` and sequence. Concurrent copies append one event. The same key with a different stroke returns `409`. A successful retry emits no additional live notice. |

## Checkpoint 1 — Snapshots and historical replay

An editor or viewer can read the same ordered board state using a stored snapshot plus later events as by replaying the full event log. Each snapshot belongs to one board and one committed sequence. Its ordered strokes retain points, color, and width.

| ID | Acceptance criteria |
| --- | --- |
| P5-S1 | An explicit local run can generate a snapshot for a positive event-count boundary at or below the committed head. With interval `2`, cutoff `2` succeeds once the board reaches `2`. With the same interval, cutoff `3` is rejected. A cutoff beyond the committed head is rejected. Repeating a successful run leaves one equivalent snapshot for that board and cutoff. |
| P5-S2 | With strokes `1`, `2`, and `3` and only a snapshot at `2`, reads at `0` and `1` replay from the beginning, `2` uses the snapshot with an empty tail, and `3` and latest apply only event `3` after the snapshot. Compare each result to full replay by ordered stroke values. Separately assert which event sequences the read uses. |
| P5-S3 | On a board with snapshots at `2` and `4` and a head at `5`, a read at `3` uses snapshot `2`, while a read at `5` uses snapshot `4`. A snapshot for another board is ineligible. |
| P5-S4 | Board reads retain their existing response and membership checks. Version `0` returns an empty board, and requesting a version beyond the head returns `404`. A fork with no snapshot reads its own copied history and remains independent of its parent. |

**First test:** Seed a snapshot at `2` and read version `3`. The test must fail if the read returns the right strokes by replaying events `1` and `2` again.

## Checkpoint 2 — Durable catch-up on one instance

Add `GET /boards/{boardId}/catch-up?afterSequence=N`. This authenticated JSON read returns the committed head and up to 100 events in ascending sequence, each with its sequence, type, and payload. Events are strictly after `N` and at or below the reported head, with the head and page drawn from one consistent database view. The existing `/boards/{boardId}/events` endpoint continues to serve SSE.

| ID | Acceptance criteria |
| --- | --- |
| P5-C1 | A board member can start at `0`, walk pages without gaps or duplicates, and receive an empty page at the current head. Missing, malformed, or negative cursors return `400`. A cursor beyond the head of an accessible board returns `404`. An unauthenticated request returns `401`, a nonmember gets `403` for an existing board, and an unknown board returns `404` for an authenticated caller. |
| P5-C2 | The Java client begins at cursor `0`. It requests catch-up when SSE sends `ready`, when a live stroke notice arrives, and on its two-second periodic check. It runs one catch-up at a time, reads subsequent pages through the observed head, and advances its cursor only after applying the next contiguous sequence. A failed request leaves the cursor at the last successfully applied event. |
| P5-C3 | A save racing with the first subscription still appears once. Duplicate and out-of-order notices leave the applied strokes in database order without duplicates. Reopening SSE triggers catch-up from the existing cursor and recovers several missed events in order. |
| P5-C4 | While SSE remains open, suppress the final stroke notice and make no further saves. The next successful periodic check applies that stroke exactly once. In the automated test, trigger the check directly to make the result independent of wall-clock timing. |

**First test:** Reproduce P5-C4 with the stream still open. Verify that the client remains behind until the periodic check runs, then applies the missing stroke.

## Checkpoint 3 — Redis fan-out across instances

Run A and B on separate ports with shared PostgreSQL and Redis. In Redis mode, a new committed stroke produces a notice through Redis Pub/Sub. Each application instance forwards received notices to its own connected board members. In the existing single-instance mode, in-process delivery remains available.

| ID | Acceptance criteria |
| --- | --- |
| P5-R1 | A client subscribed on B and confirmed ready receives the matching SSE notice for a save through A. The notice carries the committed sequence. A subscriber on A receives the notice once through the same Redis forwarding path. A subscriber to another board receives no notice for this save. |
| P5-R2 | A rolled-back append sends no notice. Retrying a committed save returns its original sequence and sends no additional notice. |
| P5-R3 | If Redis publication fails after commit, the save still reports success, the failure is logged, and an authorized catch-up request retrieves the committed stroke from PostgreSQL. |

**First test:** With real PostgreSQL and Redis, connect the watcher to B before saving on A. Assert that B receives the notice for the new committed event.

## Checkpoint 4 — Reproduce failover and measure the result

| ID | Acceptance criteria |
| --- | --- |
| P5-D1 | Start A and B against the same services. Connect the Java watcher to A and have it apply an acknowledged stroke. Stop A, save a second stroke through B, and reconnect the watcher to B with its existing cursor. The watcher applies both strokes exactly once in sequence order. Its final ordered state matches a fresh board read on B. |
| P5-D2 | Retry the earlier stroke through B using the original board, user, payload, and idempotency key, with a valid CSRF token for the request. B returns the original sequence, and the committed head and event count stay the same. |
| P5-D3 | On the same seeded history, compare full replay with snapshot replay. Record board size, snapshot cutoff, event rows read, and median elapsed time over repeated warm runs. Report the observed difference even if latency barely changes. |
| P5-D4 | Record separate elapsed times from stopping A to recovering the missed stroke on B and from suppressing the final notice to applying its event through polling. Record the local setup, polling interval, and steps to reproduce both scenarios. |

## Evidence for handoff

- For every behavior change, record the test and its expected failure before the change, then the passing result. For infrastructure, record the reproducible check and its result.
- Run backend verification with the Maven Wrapper, JDK 21, and Docker as described in the [README](../../README.md#verify-locally). At each checkpoint, name the test to run in IntelliJ and give the owner a chance to reproduce and interpret the result.
- At the validated Phase 5 handoff, record the evidence and trade-offs in the devlog and update the content tracker. The owner reviews merge and publication decisions. Follow the [build-in-public strategy](../build-in-public/strategy.md).
