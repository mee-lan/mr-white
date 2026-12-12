# ADR 0005 — Clear the board with an ordered event

**Status** — Accepted by the owner on 8 December 2026 for P04-M02.

## Decision

Clear board is an editor-only action on the shared live board. Append one `BoardCleared` event with payload `{}` in the existing per-board sequence. A version shows strokes committed after its latest applicable clear. Earlier versions remain available and existing forks remain independent. A fork at or after a clear copies the event and applies the same replay rule.

The server orders a clear and concurrent strokes by their committed sequences. A clear removes strokes ordered before it from the live state. Strokes ordered after it are visible. Require a UUID idempotency key so a retry returns the original receipt even if more strokes have since committed. A post-commit SSE notice prompts clients to refresh.

## Alternatives and verification

A local-only clear would vanish on reload and leave collaborators looking at different drawings. Deleting rows would destroy the ability to reconstruct historical versions. The ordered event preserves both the shared view and the history.

Reads can use a snapshot at or after the latest clear through the requested version. Use the partial clear-event index for cutoff and History lookups. Verify viewer denial, same-key retry, SSE refresh, replay, and forks before and after the clear. [Phase ledger](../phases/04-browser-workspace.md#p04-m02)

[ADR 0011](0011-identify-and-replay-board-objects.md) extends this cutoff to every drawable object and specifies how it affects later moves.
