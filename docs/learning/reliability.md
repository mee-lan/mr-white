# Reliability study guide

Read this in order, one checkpoint at a time. Try each prediction on paper before opening the answer. Use the exercises when preparing the corresponding milestone. Discuss unfamiliar trade-offs before implementing them. Use the [snapshot criteria](../phases/03-replay-forks-and-snapshots.md#legacy-acceptance-cross-reference) and [recovery criteria](../phases/05-durable-recovery.md#legacy-acceptance-cross-reference) to see how each idea is verified.

## 1. Event history, sequence numbers, and snapshots

Draw three strokes on paper and give them board sequence numbers.

| Sequence | Committed event |
| --- | --- |
| `1` | Add a blue L. |
| `2` | Add a red line across the L. |
| `3` | Add a green circle. |

A sequence identifies a position in **one board’s** history. Full replay starts with an empty board and applies events in order through the requested version. Through means inclusive. Version `0` is empty, and version `2` contains the blue and red strokes. PostgreSQL stores the events, including enough detail to draw each stroke again.

A snapshot at `2` stores the ordered strokes as they looked after applying event `2`. It contains the actual point lists, colors, and widths. An image would preserve the drawing’s appearance but would lose the individual stroke values the board API returns. Fixed event-count boundaries give us a simple way to decide which cutoffs are eligible. For Phase 5, a local manual run creates snapshots at those cutoffs, so a read may reach a boundary before its snapshot exists.

> **Rule:** For a requested version `T`, choose the newest snapshot at sequence `S` with `S <= T`. Apply the events with `S < sequence <= T` in order. If there is no eligible snapshot, start with the empty board at `0`.

**Try it.** With a snapshot only at `2`, write down the starting state and events applied for reads at `1`, `2`, and `3`. Then imagine asking for `3` before the snapshot run finishes. What changes in the work the server does? How would a test tell whether the server used the snapshot if the returned board is identical?

<details>
<summary>Check your reasoning</summary>

At `1`, start empty and apply event `1`. At `2`, take the snapshot and apply zero events. At `3`, take the snapshot and apply event `3`. If the snapshot is still missing, replay `1` through `3`. The response stays the same. Compare ordered stroke values to prove equivalence and check the selected snapshot and event sequences to prove which path ran.

</details>

**Explore the existing code.** Open `StrokeSaveReloadTest` in IntelliJ and run the historical replay test from the gutter with JDK 21 and Docker. Put one breakpoint at `BoardController.loadBoard` and another in `BoardEventStore.findBoardStrokes`, where the query result is read. Predict the cutoff and payloads for version `0` and a version that contains a stroke. The snapshot implementation now supports the same exercise at snapshot selection and the tail query. [Historical read test](../../backend/src/test/java/dev/whiteboard/board/StrokeSaveReloadTest.java) · [Board event store](../../backend/src/main/java/dev/whiteboard/board/BoardEventStore.java) · [Local verification setup](../../README.md#verify-locally)

## 2. SSE, a client cursor, and durable catch-up

Server-Sent Events (SSE) let the server send named updates over an open HTTP connection. In this project `/events` sends `ready` when the subscription is registered and `StrokeAdded` after a save commits. In the Phase 5 Java client, a live message prompts a request to `/catch-up`. The client applies the durable events returned by that request. One apply path keeps duplicate or out-of-order notices simple to handle, at the cost of an extra HTTP read when a notice arrives. [Server-sent events standard](https://html.spec.whatwg.org/multipage/server-sent-events.html)

The **board head** is the latest committed sequence. The **client cursor** is the highest sequence the client has applied with every earlier sequence accounted for. They can differ. If the client is at `1` when it hears about `3`, it asks for events after `1`. It applies `2`, then `3`, and only then has cursor `3`. Duplicate notices may prompt another fetch, which returns an empty page once the cursor reaches the head.

The catch-up endpoint returns a limited page in sequence order. If the cursor is `100` and the reported head is `203`, the next page contains `101` through `200`. The client advances to `200` and asks again. The head and page need a consistent view of the database. In PostgreSQL’s default Read Committed isolation, separate queries can see different committed states. A single statement can read the head and its page from the same view. This database view is a separate concept from a stored board snapshot. [PostgreSQL 17 transaction isolation](https://www.postgresql.org/docs/17/transaction-iso.html#XACT-READ-COMMITTED)

**Try it.** Your cursor is `2`. Event `3` commits, its notice is lost, and nobody draws again. Your SSE connection stays open. Which signal eventually lets you discover `3`? Now imagine that the fetch fails. What cursor should the next request send?

<details>
<summary>Check your reasoning</summary>

The periodic check sees head `3` and fetches the circle. Gap detection alone would need a later notice, and reconnect alone would need the connection to close. If the fetch fails before applying anything, the next request still sends cursor `2`. On a successful retry, it applies `3` once and advances to `3`.

</details>

## 3. Redis Pub/Sub and the commit boundary

Picture two application processes. Maya saves through A. Lee’s SSE connection is open on B. Each process holds its own list of connected clients, so B needs a way to hear about the save. In Redis mode, A publishes a notice after the database commit. A and B both subscribe, and each forwards the notice to its own clients for that board. Lee’s client then uses HTTP to fetch the committed event from PostgreSQL.

Redis Pub/Sub delivers to subscribers that are listening at publication time. A process that misses a message cannot ask Pub/Sub to replay it. If A commits and stops before publishing, the event still exists in PostgreSQL. If the transaction rolls back, it has no committed event to announce. This is why the live delivery and recovery tests use different signals. [Redis Pub/Sub delivery semantics](https://redis.io/docs/latest/develop/pubsub/#delivery-semantics)

**Try it.** Draw `A → PostgreSQL → commit` on one line and `A → Redis → B → Lee` on another. Mark where a Redis outage can interrupt the second line. Which result should Maya’s save return if PostgreSQL already committed? How can Lee recover while Redis is still down and B can reach PostgreSQL?

<details>
<summary>Check your reasoning</summary>

Maya’s save should still report success because the event committed. The app records the failed publication. Lee’s periodic catch-up request can still fetch the event from PostgreSQL through B. If A had rolled back instead, there would be no new committed sequence for Lee to fetch.

</details>

## 4. Failover, retries, and evidence

When A stops, its SSE connections close. The demo client reconnects to B with the same board and remembers its last applied sequence. Because both app instances use the same event log, B can return all events committed after that cursor. The demo client switches between two known local URLs so you can observe the failure and recovery directly.

A save can commit even if its HTTP reply never reaches the editor. The editor retries with the same board, user, stroke, and idempotency key. The server returns the original sequence without appending the stroke again. The two identifiers solve different problems. The **idempotency key** identifies one intended save, and the **cursor** records how much history one reader has applied. [Existing retry and replay examples](../learning-notes.md)

**Try it.** A acknowledges `1`, then stops. While the watcher is disconnected, B saves `2`. The watcher reconnects with cursor `1`. The editor also retries the original save through B. Write down the sequence returned by that retry, which event the watcher applies, and the final committed head. Then decide what you would count or time to demonstrate recovery.

<details>
<summary>Check your reasoning</summary>

The retry returns `1`. The watcher applies `2` once and ends at cursor `2`, and the committed head stays at `2`. Record the final ordered board state, event count, and elapsed time from stopping A until the watcher catches up. Compare missed-final-notice recovery separately because its timing depends on polling. For snapshots, compare event rows read and elapsed time on the same board. With only added strokes, the full board response still contains every visible stroke.

</details>

For the snapshot review, be ready to explain why a read at `1` cannot use snapshot `2`, and how you would prove a read at `3` actually used it. You can come back to the catch-up and Redis exercises when those checkpoints begin.
