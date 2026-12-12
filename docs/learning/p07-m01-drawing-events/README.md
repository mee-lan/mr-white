# P07-M01 — Rebuild a drawing from ordered events

Maya adds a rectangle. Lee moves it. Maya can still open the version where it was created, because PostgreSQL keeps both events. The current drawing is the result of applying the two events in sequence.

| Sequence | Event | Effect when replayed |
| --- | --- | --- |
| 1 | `StrokeAdded` | Draw the first stroke as object `legacy-1` |
| 2 | `ShapeCreated` | Add a rectangle with its own UUID |
| 3 | `ShapeMoved` | Set that rectangle's world position |
| 4 | `ShapeDeleted` | Remove the rectangle from the drawing |

## Identity outlives position

The ID points to the same object before and after a move. A stroke written before Phase 07 did not have an ID in its payload. The reducer derives one from the event's creation sequence, so a historical read, a live watcher, and a fork agree on the same reference. IDs are scoped to a board. When Lee forks version 3, a move on the copy leaves Maya's rectangle where it was on the original. [Stroke identity](../../../backend/src/main/java/dev/whiteboard/board/BoardDrawing.java) · [Fork copy](../../../backend/src/main/java/dev/whiteboard/board/BoardForkStore.java)

The stroke's original points stay in `data`. The object's `x` and `y` tell us where its first point belongs. That lets the existing stroke view calculate the moved points from the original geometry while the shape view retains the stable ID.

## Why a late move cannot bring a shape back

The server takes the board row lock before it decides what to do. It checks the caller's role, looks for an accepted retry, and then validates a new edit against the current drawing. Only a valid new edit gets the next sequence.

```java
if (requestKey != null) {
    OptionalLong prior = findPriorEvent(boardId, username, requestKey, type, payload);
    if (prior.isPresent()) {
        return prior;
    }
}
```

If Lee's move got sequence 3 and Maya deleted the rectangle at 4, Lee can retry his original request and get sequence 3 again. A new move after 4 returns 409. When two moves both succeed, each sets an absolute position. The move with the higher committed sequence determines where the rectangle ends up. [Write transaction](../../../backend/src/main/java/dev/whiteboard/board/BoardEventStore.java)

## A snapshot is an ordered drawing at a known cutoff

A snapshot at 2 can contain `legacy-1` and the rectangle. To open version 3, load that ordered list and apply event 3. A version-1 snapshot only saved stroke geometry, so we replay events to recover the missing IDs and can then regenerate the snapshot. The live browser can also load a drawing at a known version and apply newer events from catch-up.

```mermaid
flowchart LR
    Log["Ordered events through version 3"] --> Full["Replay from the event log"]
    Snap["Ordered object list at version 2"] --> Tail["Apply event 3"]
    Full --> Drawing["Same drawing and object IDs"]
    Tail --> Drawing
```

The authorized board read chooses the snapshot and tail from one PostgreSQL view. A snapshot reduces the events to apply, and the read still has to load the saved objects. In the local 1,000-stroke comparison, the new snapshot cut the event rows from 1,000 to 100 and had a higher median read time. The event sequence still determines how moves, deletes, and clear affect historical versions. [Snapshot generation](../../../backend/src/main/java/dev/whiteboard/board/BoardSnapshotStore.java) · [Browser catch-up](../../../frontend/src/board-session.ts)

## Try explaining it

- Why do retries need to be checked before validating whether an object still exists?
- What would go wrong if a snapshot preserved stroke geometry but lost the IDs that later moves refer to?
