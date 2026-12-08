# ADR 0004 — React and Konva workspace with ordered saves

**Status** — Accepted. Owner-selected stack and save behavior, implemented in [PR #11](https://github.com/mee-lan/mr-white/pull/11). Recorded 2026-12-07.

## Context and decision

The owner is comfortable with React and chose Konva to provide drawing primitives while retaining the project's event and synchronization model. Use React, TypeScript, Vite, and react-konva. Develop through the Vite proxy and serve built assets through Spring. This supersedes the native browser-module proposal in the original design handoff.

After browser feedback, retain released strokes in their original appearance and accept new strokes while earlier writes save. Use one in-memory queue per editor tab, preserve a stroke's UUID key on retry, and dispatch in order. Keep routine saves quiet and show one delayed notice after two seconds, or actionable failure/uncertainty feedback. This supersedes the dashed pending stroke and per-save feedback designs.

## Trade-offs and consequences

The frontend adds a Node build pipeline. Konva handles rendering while project code owns persistence and history. The queue keeps input responsive but unsent work is lost when the tab is discarded. Failed or uncertain saves stop later dispatch until the oldest write is resolved. Durable offline storage is outside the current browser increment.

## Verification and follow-up

Four Playwright journeys passed through both Spring and Vite for the merged implementation. They cover viewer permissions, reload, pinned history, slow saves, and retry after a lost touch-save response. The [P04-M02 ledger](../phases/04-browser-workspace.md#p04-m02) records the follow-up decision and checks for the browser camera. Phase 04 also owns browser forks, broader interaction checks, and browser CI.
