# P07-M03 — Undo and redo on a shared whiteboard

Maya moves a rectangle at version 2. Lee adds an ellipse at version 3. If Maya presses Undo, version 4 moves the rectangle back and leaves the ellipse in place. Opening version 3 still shows the rectangle in the position Maya moved it to. Undo is a new edit in the board's timeline, so everyone watching live can apply it like any other event.

```mermaid
sequenceDiagram
    participant Maya as Maya's browser
    participant Server as Java server
    participant DB as PostgreSQL
    participant Lee as Lee's browser
    Maya->>Server: POST undo with a retry key
    Server->>DB: Lock board, check access and prior receipt
    Server->>DB: Reconstruct Maya's next undo and validate it
    Server->>DB: Commit ActionUndone at version 4
    Server-->>Lee: Notify after commit
    Lee->>Server: Catch up after version 3
    Server-->>Lee: Return version 4 with the recorded effect
```

## Why keep two stacks per editor?

Think of each stack as a pile where you use the most recent entry first. An ordinary action goes onto Maya's undo stack. Undo takes that action off the undo stack and puts it onto the redo stack. Redo moves it back. A new ordinary action clears Maya's redo stack. The server reconstructs these stacks from ordered events, so a new browser tab or server restart still sees the same next action. A clear resets the history for everyone and a fork starts its own stacks. [Server reducer](../../../backend/src/main/java/dev/whiteboard/board/BoardUndoHistory.java)

The server also remembers the latest change by another editor for each object. If Lee moved the same rectangle after Maya, Maya's next Undo ends with a conflict. The earlier entry stays where it is. This matches the user's request to undo the latest action and protects Lee's committed edit.

```java
long reference = redoing ? reverted.atSequence() : change.sequence();
if (otherEdits.getOrDefault(change.id(), 0L) > reference) {
    throw new BoardEventStore.ShapeConflictException("Another editor changed this object");
}
```

## Why the event contains the result

The undo command asks the server to pick the next action. The committed event describes what happened. Playback can apply that result directly from a snapshot without reconstructing anyone's stacks. For an undo of delete, the result includes the original object and can name the next object in its original painting order. For an undo of create, the result removes the object. Both replay paths keep stable IDs. [Drawing reducer](../../../backend/src/main/java/dev/whiteboard/board/BoardDrawing.java) · [Browser catch-up](../../../frontend/src/board-session.ts)

If the response goes missing after version 4 commits, a retry with the same key returns version 4. The lookup precedes target selection, so the retry cannot undo the next action. Activity reads the same committed log, using sequence for ordering and the recorded timestamp for display. A missing actor is shown as **Unknown author**. [Write and Activity queries](../../../backend/src/main/java/dev/whiteboard/board/BoardEventStore.java)

## Try explaining it

- Why does the server check the retry key before looking up Maya's next action?
- Why can Lee add a separate ellipse without blocking Maya's undo, and what changes if he moves her rectangle?
