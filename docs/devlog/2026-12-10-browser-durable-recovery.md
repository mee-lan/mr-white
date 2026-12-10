# Browser durable catch-up

On 10 December 2026, P05-M02 reached local review on `feature/browser-durable-recovery`, based on the PR #16 merge `a01c8ec). The browser starts catch-up at the version it already displays, keeps History pinned while live events advance, and retires optimistic ink once the matching receipt sequence is applied. An uncertain save hides its preview and retains its key for retry. [Phase evidence](../phases/05-durable-recovery.md#p05-m02)

The first missed-notice test left the viewer at version 0 even though the stroke committed at version 1. The same test now advances the viewer without reconnecting. A second check sends cursor 1 and leaves one stroke on the canvas. Wiring the new endpoint also exposed HTTP 403 on editor saves until catch-up returned a fresh CSRF token for the existing session. The added server check confirms that clients without a session receive no session cookie. [Decision record](../adr/0007-recover-from-the-board-event-log.md)

The reconnect test interrupts the real browser stream at the transport, commits a backlog, then lets it reopen. The two page requests start after sequences 1 and 101. The canvas stays on the selected historical version until Return to live. The failure test verifies that a 503 leaves the cursor at its last applied event, and that revoking access hides the pinned drawing. [Playwright suite](../../frontend/e2e/live-board.spec.ts)

Sharing decision is Devlog only. A later demonstration can show this behavior alongside cross-instance failover.
