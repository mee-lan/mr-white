# ADR 0001 — Store history from the first saved stroke

**Status:** Accepted

## Context

The first vertical slice saves and reloads a freehand stroke. The MVP also needs to show earlier board states and let an editor fork from one. If we save only the current state, deleting a stroke removes the information needed to show it in earlier versions.

## Decision

Start recording board changes in PostgreSQL with the first saved stroke. Record that stroke as a `StrokeAdded` event with a sequence number scoped to its board. Rebuild the visible board by applying saved events in sequence. Add live collaboration, historical replay controls, and forking in later slices. Evaluate snapshots when we can measure the cost of replay.

## Alternative considered

Saving only the latest board state would make the initial load path simpler. Introducing history later would require changing the write path, and replay could only start from the state available when recording begins.

## Consequences and verification

- The event log gives later features a common history to use. The first slice needs a way to apply a saved stroke event to an empty board.
- Verify the first slice by saving one stroke, loading the board in a fresh session, and checking that applying the stored event produces exactly that stroke.
- Decide the transaction and sequence allocation details when designing the write path.
