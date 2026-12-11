# ADR 0007 — Recover from the board event log

**Status** — Accepted by the owner on 10 December 2026 for P05-M01.

A stroke can commit while its final SSE notice is lost. An idle board gives the subscriber no subsequent notice to prompt a refresh. Use the PostgreSQL event log to recover from the last applied sequence.

Read board membership, the committed head, and up to 100 events in one SQL statement. PostgreSQL gives one statement a consistent snapshot, and writes update the head and append the event in the same transaction. The Java watcher serializes catch-up reads, applies contiguous events, and advances after each successful application. It finishes each pass through the head it first observed, so continued writes can be picked up by a later pass. Reopening SSE on the same watcher triggers a read from that cursor.

SSE offers prompt updates and a two-second check adds a bounded cadence for requesting recovery on idle boards. The check costs an HTTP read even when the head has stayed the same. Reading an entire board view on each tick would also reveal a missed stroke, but it would repeatedly rebuild and transfer the existing drawing.

The P5-C4 test commits a stroke, suppresses its notice, and forces the periodic operation twice on the same connection. P5-C1 checks the page boundary and an independent read during an uncommitted write. [Phase evidence](../phases/05-durable-recovery.md#p05-m01) · [Wire contract](../api.md#catch-up-on-committed-events)

## Browser integration

The initial board read supplies the live drawing and its applied sequence. The browser uses catch-up for later live updates while History keeps its selected board view. Apply a committed page and retire covered previews in one state update. If a save receipt is lost, hide that optimistic stroke and retain its payload and key for a retry. The retry receipt identifies its committed sequence even when another stroke has the same geometry.

The browser keeps catch-up reads ordered with writes and uses the CSRF token returned for its existing session. Catch-up can also serve readers who call it without a session. [Browser recovery evidence](../phases/05-durable-recovery.md#p05-m02)

[ADR 0009](0009-persist-accounts-and-rotate-browser-sessions.md) replaces the HTTP Basic and session-based CSRF setup with access and CSRF cookies. The catch-up cursor contract still applies.
