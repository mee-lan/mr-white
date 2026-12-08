# Browser forks and lineage

On 8 December 2026, [P04-M03](../phases/04-browser-workspace.md#p04-m03) reached verification on `feature/browser-forks`, based on the merged viewport revision `34e580e`. Select a version in History, choose **Fork this version**, and confirm. The child opens at that version with its own editable history.

If a board has a blue stroke at version 1 and a red stroke at version 2, a fork of version 1 copies only the blue stroke. Adding a stroke to the child advances its own sequence while the parent still has the blue and red strokes. The child displays its origin to readers who can also read the parent. [Lineage decision](../adr/0006-protect-fork-lineage.md)

A rejected request allows a deliberate retry. A lost response can follow a successful commit, so the confirmation offers **Back to history** and preserves the selection. The browser check forwards a fork request to Spring, verifies the `201`, then drops the reply and checks that the browser stays on the source version. [Browser check](../../frontend/e2e/live-board.spec.ts)

The initial checks found the missing fork button and missing lineage fields. Maven Wrapper verification passed 34 tests, including a reader who can open a child and gains parent access later. The browser suite passed through Spring and Vite with Chrome and disposable PostgreSQL. The narrow confirmation screenshot was inspected. [Browser run commands](../../frontend/README.md#verify-the-browser-flow)

Sharing decision is Devlog only at this branch handoff. The end-to-end drawing, replay, and fork demonstration can be reviewed after integration.
