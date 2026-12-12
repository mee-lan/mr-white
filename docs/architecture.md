# Implemented architecture

The viewport and shared clear merged in [PR #13](https://github.com/mee-lan/mr-white/pull/13) and browser forks merged in [PR #14](https://github.com/mee-lan/mr-white/pull/14). Planned changes and their acceptance criteria live in the [phase plans](../PLAN.md#roadmap-and-dependencies).

## Components and data flow

The React/TypeScript workspace uses Konva for strokes and DOM controls for navigation, feedback, and focus. Vite builds the browser assets. Spring Boot 4.1.3 on Java 21 serves those assets and HTTP APIs. Maven copies an existing frontend build into the application. PostgreSQL 17 stores accounts, sessions, boards, memberships, ordered events, and snapshots through JdbcTemplate and Flyway migrations V1–V10.

```mermaid
flowchart LR
  Browser[React and Konva] -->|HTTP reads and writes| Spring[Spring Boot]
  Spring -->|Transactions and replay| DB[(PostgreSQL)]
  Spring -->|SSE after commit| Browser
```

A completed stroke enters a browser FIFO with its UUID idempotency key. One write runs at a time. The browser keeps the original stroke visible until a successful authoritative read includes its acknowledged sequence. Failed or uncertain writes pause queue dispatch and offer retry while drawing remains available. The queue lives in tab memory. Reads and writes coordinate CSRF updates. Routine saves are quiet, with aggregate feedback after two seconds of sustained saving.

## Browser viewport

Saved points and widths use world coordinates. The viewport fits the original 1440 × 900 frame initially, and the full canvas can display and collect points beyond that frame. Konva positions saved, queued, and draft ink with the same camera transform. Pointer input applies its inverse before it reaches the save queue. The viewport center lives in browser memory across live and historical views of the board and resets on reload. Panning and zoom change the camera only, so board reads, writes, event sequences, and replay all continue to use the existing stroke contract.

## Durable ordering and identity

Each board has a counter. A transaction locks the board, checks owner or editor membership, allocates the next sequence, and inserts `StrokeAdded` with points, color, and width or `BoardCleared` with an empty payload. Rollback restores the counter. Keyed writes lock the board and inspect the prior board/user/key before allocating another sequence. The same event type and equivalent JSON return the original receipt. A different action returns 409. Stroke saves can still omit the key. [Clear decision](adr/0005-clear-board-as-an-event.md)

Memberships and keyed board actions use stable account UUIDs. On login, Spring issues a short-lived JWT access cookie and an opaque refresh cookie. Instances validate the signed access JWT locally. Refresh consumes one credential under a row lock and rotates it in the same transaction. Logout revokes refresh across instances and clears the browser cookies. Already-issued access JWTs expire on their original schedule. Board writes use a CSRF cookie and matching header, and board membership still governs read and write access. [Identity and session decision](adr/0009-persist-accounts-and-rotate-browser-sessions.md)

## Board ownership and invitations

Users list only their memberships. New boards and new forks have one owner, and existing memberships remain distinct from parent lineage. Owner-only membership edits and invitation acceptance take the board row lock, so a write or a second redemption rechecks its permission after the earlier transaction commits. Named invitations target account IDs. Share links store a digest, and the database records the recipient when the link grants a membership. [Board ownership decision](adr/0010-own-boards-and-redeem-invitations.md)

## Replay, snapshots, and forks

A board read returns the name, ordered shapes, compatible strokes, role, headSequence, displayedSequence, and clearSequences from a consistent database statement. Historical cutoffs are inclusive and zero is empty. Choose the newest snapshot between the last clear at the requested cutoff and the cutoff itself, then apply the later events through that cutoff. Legacy stroke-only snapshots are bypassed until rebuilt with object IDs. If no snapshot qualifies, start from the last clear or version zero. Snapshot generation uses the same drawing reducer. A partial index locates clear events without scanning older stroke rows.

Fork creation copies parent events through the selected sequence into a new board and grants its creator OWNER access in one transaction. The database stores parent UUID and cutoff. The child can replay independently and later edits diverge. Board reads include both lineage fields when the reader has membership on the parent. The browser submits the loaded replay version and navigates to the returned child. A lost response leaves the editor on the source version and offers Back to history, since a second request could create another child. [Fork lineage decision](adr/0006-protect-fork-lineage.md)

## Live delivery and browser history

An AFTER_COMMIT listener delivers committed drawing notices, including shape edits and compensation. In local mode, the listener calls the local SSE broadcaster. In Redis mode, the listener publishes once and each instance forwards matching board notices from its Redis subscription through the same local broadcaster. The SSE stream sends ready on subscription and has a five-minute lifetime. Historical rendering stays separate from the live cache and ignores obsolete selections. [Redis fan-out decision](adr/0008-publish-committed-board-notices-with-redis.md)

Undo and redo append compensating events under the board lock. The server reconstructs the caller's stacks from events since the latest clear and validates the candidate against other editors' changes to its object. The event records its drawing effect so snapshots, forks, History, and live catch-up apply it directly. Activity pages expose committed sequence, action, timestamp, and available author to board members. [Compensation and attribution decision](adr/0013-compensate-board-actions-per-user.md)

The catch-up endpoint reads membership, the committed head, and up to 100 ordered events from one PostgreSQL statement snapshot. The Java watcher and browser request catch-up on SSE readiness, notices, and a two-second periodic check. The browser starts at the sequence represented by its initial full board read. It shares one read/write order for CSRF and reconciliation, applies each contiguous page to the live cache, and retains the cursor when the stream reconnects. An open stream checks JWT expiry and board membership before notices and periodically while idle. A catch-up read returns the current board role, plus a CSRF header token when the caller already has a CSRF cookie. [Durable catch-up decision](adr/0007-recover-from-the-board-event-log.md)

## Build and operation boundaries

Compose starts PostgreSQL by default and offers an optional Redis profile. The PR workflow defines the Maven tests and Checkstyle job and a separate browser job that builds the frontend and exercises Spring with Playwright Chromium and disposable PostgreSQL. Browser checks can also run locally through the Vite proxy. Full application images, staging, backups, and rollback are Phase 10 work. [CI workflow](../.github/workflows/ci.yml) · [P04-M04 evidence](phases/04-browser-workspace.md#p04-m04)

## Decision index

- [ADR 0001](adr/0001-store-history-from-the-first-stroke.md) records durable history from the first stroke.
- [ADR 0002](adr/0002-use-http-for-the-first-vertical-slice.md) records HTTP persistence and its implemented outcome.
- [ADR 0003](adr/0003-http-and-sse-delivery.md) records the live delivery choice.
- [ADR 0004](adr/0004-react-konva-workspace.md) records the browser stack and responsive save behavior.
- [ADR 0005](adr/0005-clear-board-as-an-event.md) records the shared clear and its replay and retry guarantees.
- [ADR 0006](adr/0006-protect-fork-lineage.md) records the access rule for source board information.
- [ADR 0007](adr/0007-recover-from-the-board-event-log.md) records cursor paging and missed-notice recovery.
- [ADR 0008](adr/0008-publish-committed-board-notices-with-redis.md) records the Redis fan-out path and commit boundary.
- [ADR 0009](adr/0009-persist-accounts-and-rotate-browser-sessions.md) records persistent identities and browser token lifecycle.
- [ADR 0010](adr/0010-own-boards-and-redeem-invitations.md) records ownership, legacy assignment, and invitation acceptance.
- [ADR 0011](adr/0011-identify-and-replay-board-objects.md) records stable object identities, event versions, and move/delete ordering.
- [ADR 0012](adr/0012-canvas-gestures-and-camera-zoom.md) records drawing gestures, ordered edits, and camera zoom.

See the [API reference](api.md) for wire details and the [learning notes](learning-notes.md) for transaction, retry, and replay examples.
