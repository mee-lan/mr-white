# Stable object IDs and ordered drawing edits

P07-M01 added compatibility for a drawing that contains freehand strokes and versioned shape edits. The first real HTTP check expected `409` for moving a deleted stroke and got `404` because the edit endpoint did not exist. The write transaction now finds accepted retries before it validates a new edit against the current drawing. [ADR 0011](../adr/0011-identify-and-replay-board-objects.md)

Two different editors move one rectangle in the PostgreSQL lock test. The second committed position matches the drawing reconstructed from a snapshot and the drawing in a new fork. The browser applies a versioned move to an existing stroke while History can still show the old position. [Verification and IntelliJ entry points](../phases/07-drawing-and-history-tools.md#p07-m01)

The [object identity decision](../adr/0011-identify-and-replay-board-objects.md#identity-and-compatibility) explains why a snapshot has to preserve object IDs as well as geometry. Sharing decision is Devlog only. The work is local for review.
