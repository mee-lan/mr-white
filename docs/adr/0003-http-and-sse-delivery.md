# ADR 0003 — HTTP writes and SSE live delivery

**Status** — Accepted. Retrospective record of merged PRs #3 and #5, documented 2026-12-07.

## Context and decision

The initial durable stroke needed a request/response and a committed receipt. Live collaborators subsequently needed notification of committed changes. Keep HTTP for writes and reads, and use authorized SSE subscriptions for server notices. This extends [ADR 0002](0002-use-http-for-the-first-vertical-slice.md) and supersedes the original STOMP/WebSocket proposal for the implemented baseline.

## Trade-offs and consequences

One-way SSE fits the current live-update flow and browser EventSource reconnects. The browser performs another board read after a notice, which adds read work. In-process notifications can be lost and cannot reach subscribers on another server. Durable catch-up and Redis fan-out are planned in Phase 05. Future high-frequency cursor interaction may justify revisiting transport in Phase 08.

## Evidence

[PR #5](https://github.com/mee-lan/mr-white/pull/5) and StrokeSaveReloadTest verify authorized subscription and notification after commit, including a rolled-back stroke. The listener is now `BoardUpdates` and also handles the event introduced in [ADR 0005](0005-clear-board-as-an-event.md). This decision does not establish a durable-delivery guarantee by itself.
