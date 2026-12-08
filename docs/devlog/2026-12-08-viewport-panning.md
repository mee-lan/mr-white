# Full-viewport drawing and panning

On 8 December 2026, [P04-M02](../phases/04-browser-workspace.md#p04-m02) reached browser verification on `feature/viewport-panning`, based on merged revision `9e54313`. Select **Hand** and drag to move the board, then select **Pen** and draw in the newly exposed area. Reset view restores the starting frame and leaves the saved drawing intact.

The default view still fits the original reference frame. At a 1:1 scale a 200 px drag moves a line at world x = 100 to viewport x = 300. The browser uses the inverse camera transform to draw over that line at its original world x. Keeping the camera in the browser lets each editor or viewer pan independently through live and historical versions. [Workspace interaction specification](../design/workspace.md#canvas-navigation)

The first new browser check dragged above the old input rectangle and observed version 0. With the viewport transform, the same drag saves negative world y coordinates and the line reappears in place after reload. Chrome's touch emulation also exposed taps that finished without a click after canvas interaction. The controls now share the touch activation handling used by Retry save.

Seven Playwright checks passed through Spring and seven through the Vite proxy with installed Chrome and disposable PostgreSQL. Port 5173 was occupied, so the Vite run used a temporary Playwright configuration on port 15173. The checks exercise saved world coordinates, panning, resize, themes, emulated touch cancellation, replay, viewer permissions, and the ordered save queue. Desktop light and narrow dark screenshots were inspected. [Browser checks](../../frontend/e2e/live-board.spec.ts) · [Run commands](../../frontend/README.md#verify-the-browser-flow)

Sharing decision is Devlog only. The full draw, replay, and fork browser flow can demonstrate panning alongside the history behavior once the fork milestone is integrated.

## Icon controls and shared clear

After the viewport checkpoint was committed at `f3b830d`, the owner requested icons for Hand and Reset view and confirmed that Clear board should affect the shared live board. A clear appends `BoardCleared`. A fork from before that version still contains the original strokes, and retrying a clear after another stroke commits returns the original clear sequence. [Clear decision](../adr/0005-clear-board-as-an-event.md)

The new checks initially found the text Hand control and a missing clear endpoint. The final Maven Wrapper verification passed 33 tests, and all eight Chrome journeys passed through Spring and Vite. The Vite run used local port 15173. The narrow dialog screenshot showed the header icon, readable confirmation, and initial Cancel focus. [Phase ledger](../phases/04-browser-workspace.md#p04-m02)
