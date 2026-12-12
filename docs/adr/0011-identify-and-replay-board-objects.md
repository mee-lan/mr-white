# ADR 0011 — Identify and replay board objects

**Status** — Accepted by the owner on 12 December 2026 for P07-M01.

## Identity and compatibility

Identify each drawable object within its board. A stored `StrokeAdded` at sequence 12 projects to `legacy-12`. This works for both existing and newly saved freehand strokes without changing the version-1 payload. New rectangles, ellipses, and text use client-generated UUIDs. A UUID used to create an object stays reserved on that board even after deletion or clear. Forks copy the ordered prefix and keep object IDs within the new board's independent namespace.

Keep `StrokeAdded` and `BoardCleared` at schema version 1. Use schema version 2 for `ShapeCreated`, `ShapeMoved`, and `ShapeDeleted`. Board reads add an ordered `shapes` array and retain the compatible `strokes` projection. Catch-up identifies version-2 events explicitly and leaves the version-1 envelope unchanged. Named SSE notices prompt catch-up as before. New writes record the authenticated account and a server timestamp separately from retry identity. Pre-existing rows keep missing metadata as-is. A legacy request account can establish its writer where present. A fork copies event version and geometry, without exposing the parent's authorship or copying its retry keys.

## Ordering and conflicts

Use the board row lock to order authorization, retry lookup, object validation, and append. A new move sets an absolute world position. The last committed move supplies the position when both moves succeed. Delete and clear remove the object from the active drawing. A later move against it returns 409 and reserves no sequence. An accepted retry uses its earlier receipt even if the object has since been removed. Readers cannot write, and role changes use the same lock.

An event reducer rebuilds the server drawing from the latest eligible snapshot and the remaining ordered events. The same server reducer checks edits and drives the Java watcher. The browser applies the versioned events to its local drawing and keeps its selected historical view separate. An old snapshot contains stroke payloads without creation sequences and is bypassed until regenerated at the same cutoff. The regenerated snapshot stores every visible object with its ID and original geometry. The clear boundary still selects an eligible snapshot or an event tail after the latest applicable clear.

Moving an object currently validates against the materialized drawing under the board lock. An eligible snapshot limits the amount of event replay. Activity and undo/redo build on these invariants and have their own decisions in P07-M03.

[Phase plan](../phases/07-drawing-and-history-tools.md#p07-m01) · [Learning README](../learning/p07-m01-drawing-events/README.md)
