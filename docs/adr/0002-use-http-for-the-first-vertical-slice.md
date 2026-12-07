# ADR 0002 — Use HTTP for the first vertical slice

**Status:** Accepted — implemented in PR #3, outcome recorded during the 2026-12-07 audit.

## Context

The first slice needs to submit one stroke and load the reconstructed board in a fresh session. Live delivery to a second browser is a separate MVP requirement.

## Decision

Use HTTP requests to submit the stroke and load the board. The first integration test can then exercise validation, a PostgreSQL commit, and replay from the API. A successful save response comes after the commit.

## Trade-off

Starting with WebSockets would let us practice connection handling sooner. It would also bring connection setup and delivery behavior into the first test of database persistence. With HTTP, a second browser needs to request the latest state until we add server push.

Revisit the transport when the second browser needs board updates without a reload. At that point, evaluate WebSockets for live delivery.

## Verification

Send a stroke through the API, load the board in a fresh session, and check that the response contains that stroke exactly once.

## Subsequent live delivery decision

HTTP persistence shipped before live delivery. PR #5 added SSE. [ADR 0003](0003-http-and-sse-delivery.md) records that outcome and supersedes the earlier suggestion to evaluate WebSockets as the next transport.
