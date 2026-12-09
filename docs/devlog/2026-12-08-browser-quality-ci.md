# Browser quality and continuous integration

On 8 December 2026, [P04-M04](../phases/04-browser-workspace.md#p04-m04) reached local verification on `feature/browser-ci`, based on the merged browser-fork revision `58c0e90`. The new pull request job runs the existing Playwright suite against Spring and a disposable PostgreSQL database. Maven verification remains a separate job. [CI workflow](../../.github/workflows/ci.yml)

The two-editor test uses separate browser sessions for Maya and Lee. Both tabs submit a stroke, and the test holds both requests until they have arrived. After release, the two replies must represent versions 1 and 2. Both tabs must display the two strokes without reloading, and an API read checks the stored order against the receipts. This demonstrates overlapping browser requests and convergence. The backend transaction test separately verifies waiting on the database lock. [Browser test](../../frontend/e2e/live-board.spec.ts) · [Database test](../../backend/src/test/java/dev/whiteboard/board/BoardEventStoreTest.java)

The original port override check expected Vite at 15173 and found the hardcoded port 5173. The runner now supports alternate Vite and Spring ports. Ten checks passed through both Spring and Vite from a clean source copy using `npm ci`, Playwright Chromium, and disposable PostgreSQL. Local verification also covered the standard Maven job and Markdown links. [Run commands](../../frontend/README.md#verify-the-browser-flow)

Sharing decision is Devlog only for this checkpoint. A later portfolio demonstration can use the collaboration check alongside fork and recovery evidence.
