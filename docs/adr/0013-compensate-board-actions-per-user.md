# ADR 0013 — Compensate board actions per user

**Status** — Accepted by the owner on 12 December 2026 for P07-M03.

## Undo and redo

Each editor can undo their latest eligible stroke or shape creation, move, or delete on this board. Undoing a move restores its previous world position. Undoing a delete restores the same object ID and original order relative to visible objects. Undoing a creation removes its object. Redo reapplies the original action.

A later committed change by another editor to the target object blocks compensation. Changes to other objects can coexist. A blocked undo keeps its current target and does not fall through to an older action. A new ordinary edit clears its author's redo history. A clear ends undo and redo for everyone. A fork inherits the drawing and History, and only edits made on the new board are eligible for undo there.

## Storage, retry, and replay

Under the board row lock, check current edit permission and look up an accepted retry before resolving the next undo or redo. Key identity includes board, account, and direction. A successful command appends `ActionUndone` or `ActionRedone` using schema version 3. The event stores the original action's sequence, the object ID, its resulting state or removal, and a layer anchor when restoration needs one. The Java and browser reducers apply this recorded effect directly, including when the replay starts from a snapshot or the event is inherited by a fork.

The server reconstructs the caller's undo and redo stacks when handling a command by replaying the event log after the latest clear. This keeps the write atomic and avoids a separate mutable stack. Its cost grows with the number of events since that clear. Routine catch-up and Activity reads do not reconstruct the stacks. The browser sends these commands through the existing save queue and waits for committed state before changing the drawing.

## Activity and attribution

Board members can read a paginated list of committed actions using board sequence, newest first. Show the committed actor and server timestamp where available. For earlier events, use the recorded request account when present and show unknown authors explicitly otherwise. Inherited events have no source author or timestamp in the child Activity feed.

[Phase plan](../phases/07-drawing-and-history-tools.md#p07-m03) · [Learning README](../learning/p07-m03-activity-and-undo/README.md)
