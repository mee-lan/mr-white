# Whiteboard frontend

This is the React workspace at `/workspace/{boardId}`. It uses TypeScript and Vite for the app, Konva for the canvas, and Spring Boot and PostgreSQL for saved drawing events and board history.

[What we built](#what-we-built) · [How it works](#how-it-works) · [Where to read the code](#where-to-read-the-code) · [Run the workspace](#run-the-workspace) · [Verify the browser flow](#verify-the-browser-flow)

## What we built

| Checkpoint | What you can do |
| --- | --- |
| Live drawing and viewer access | Maya opens a board as an editor, draws with a mouse, pen, or touch, and saves on release. Lee opens the same board as a viewer and sees the saved stroke without reloading. It is still there after a refresh. The viewer has no drawing controls, and Spring returns `403` if Lee submits a save directly. |
| Save queue and recovery | Released strokes keep their original appearance while queued, and you can keep drawing while they save in order. A save still in progress after two seconds shows one board-level message. An unconfirmed save hides its optimistic stroke. **Retry save** resends the oldest failed or unconfirmed stroke with its original idempotency key. |
| History and Return to live | All board members can open History and select a version, including the empty version `0`. The drawing stays pinned while others make edits. **Return to live** catches up the live drawing and restores the editor’s drawing tools. A failed history read keeps the last drawing visible and offers a retry. |
| Workspace design | The Slate frost layout has light and dark themes, a floating header and pen tray, and a History panel that overlays the canvas. History supports arrow keys, Home, End, Enter, and Escape. |
| Full-viewport drawing and panning | Draw anywhere on the exposed canvas. Use **Hand** or hold Space and drag with the mouse to move the view. Hand also works with one finger. Viewers and replay can drag directly. Focus the canvas to pan with the arrow keys. **Reset view** restores the starting frame. |
| Drawing tools and zoom | Draw rectangles, ellipses, and diamonds, place text, and select an object to move or delete it. Use Ctrl+wheel at the pointer or the zoom buttons to zoom from the viewport center. |
| Undo, redo, and Activity | A live editor can use Undo and Redo for their own actions. Board members can open **Menu → Activity** to see the committed actions and any available author and time. |
| Clear the live board | An editor can use the **Clear board** icon in the header and confirm to clear the live drawing for everyone. Earlier versions remain available in History. |
| Fork a board version | An owner or editor can select a version in History and choose **Fork this version**. Confirmation opens a new board with the selected drawing. The child header shows its origin to readers who can also open the parent. |

See the [Phase 07 plan](../docs/phases/07-drawing-and-history-tools.md) for drawing tools, zoom, and per-user undo.

## How it works

1. **Open.** The browser reads `GET /boards/{boardId}`. The response includes the drawing objects, the caller’s `role`, the latest committed `headSequence`, and the `displayedSequence` represented by the drawing. The response header supplies the CSRF token for writes.
2. **Draw and save.** Konva previews a gesture while Maya moves the pointer. The camera transform positions ink on screen, and its inverse converts the pointer position into saved world coordinates. The browser queues each completed action and posts it with the CSRF token and a generated idempotency key. Applying the sequence in the save receipt replaces the preview with the committed drawing. Unsent edits live in the current tab, so keep it open until they save.
3. **Follow live updates.** The initial board read supplies the browser's applied sequence. SSE readiness, board event notices, and a check every two seconds trigger `GET /boards/{boardId}/catch-up?afterSequence=N`. The browser applies contiguous events to the live drawing. A notice that arrives during a read queues a follow-up, and a periodic check can find a missed final notice while the stream stays open.
4. **Replay.** Selecting a History row reads `GET /boards/{boardId}?atSequence=N`. The session keeps the historical result separate from the live board. If Lee views version `1` while Maya saves through version `3`, Lee’s displayed version stays at `1` and Latest advances to `3`. If Lee makes another selection while a read is pending, only the current selection can replace the drawing.

See the [board API reference](../docs/api.md) for request examples, authentication, and status codes.

## Where to read the code

| File | What to look for |
| --- | --- |
| [`src/main.tsx`](src/main.tsx) | The browser entry point. Reads the board ID from the workspace URL and mounts React. |
| [`src/Workspace.tsx`](src/Workspace.tsx) | The workspace UI. Connects the session to the canvas, theme, role controls, and save and connection feedback. |
| [`src/BoardCanvas.tsx`](src/BoardCanvas.tsx) | Camera controls, pointer capture, coordinate conversion, and Konva rendering of draft, pending, and saved drawing objects. |
| [`src/drawing-tools.ts`](src/drawing-tools.ts) | Camera anchoring, bounds, and rendering queued edits over the committed drawing. |
| [`src/board-session.ts`](src/board-session.ts) | Live reads, SSE refreshes, ordered saves and retries, and the transition between live and replay. |
| [`src/board-api.ts`](src/board-api.ts) | Typed board and stroke data, HTTP requests, CSRF headers, and the event stream URL. |
| [`src/HistoryPanel.tsx`](src/HistoryPanel.tsx) | The newest-first History rail, focused and selected rows, and keyboard navigation. |
| [`src/workspace.css`](src/workspace.css) and [`src/assets/`](src/assets) | Slate frost layouts, theme colors, the canvas grid, and icons. |
| [`vite.config.ts`](vite.config.ts) and [`WorkspaceController.java`](../backend/src/main/java/dev/whiteboard/board/WorkspaceController.java) | Vite proxies board API calls during development. Spring serves the built workspace when you open a board URL. |
| [`e2e/live-board.spec.ts`](e2e/live-board.spec.ts) | Browser checks for concurrent editors, edge drawing, camera gestures and reset, permissions, slow saves, touch recovery, History, and forks. |

## Run the workspace

For everyday development with Vite and the local monitoring stack, follow [Run the dev environment](../DEVELOPMENT.md#run-the-dev-environment). The steps below build the workspace for Spring to serve and set up the optional Workshop board.

With Node 22.12 or later, build the workspace from the repository root.

```sh
npm --prefix frontend ci
npm --prefix frontend run build
```

Start PostgreSQL and Spring Boot using the [local backend instructions](../README.md#run-with-local-postgresql). Build the frontend before starting Spring so Maven copies its files into the app. Configure both local account passwords on the Spring process.

Once Spring has run the migrations, add the demo board and its members from the repository root.

```sh
docker compose exec -T postgres psql -v ON_ERROR_STOP=1 -U whiteboard -d whiteboard <<'SQL'
INSERT INTO whiteboard.boards (id, name) VALUES ('11111111-1111-4111-8111-111111111111', 'Workshop board')
ON CONFLICT DO NOTHING;
INSERT INTO whiteboard.board_memberships (board_id, account_id, role)
SELECT '11111111-1111-4111-8111-111111111111'::uuid, id,
       CASE username WHEN 'maya' THEN 'OWNER' ELSE 'VIEWER' END
FROM whiteboard.accounts WHERE username IN ('maya', 'lee')
ON CONFLICT DO NOTHING;
SQL
```

Open [Workshop board](http://localhost:8080/workspace/11111111-1111-4111-8111-111111111111) in separate browser profiles so each can sign in with its own account. Choose **Pen** in Maya’s editor and draw a stroke. Confirm the stroke appears in Lee’s viewer without a reload, then reload Lee’s view. The viewer can follow updates and inspect the board version, and the pen is available to the editor.

From **My boards**, create and reopen a named board. Its owner can choose **Menu → Manage access**, invite Lee by username as an editor, or create a one-use viewer link. Lee can accept a username invite in **My boards** or open the link and accept after signing in. Check that a demotion hides the pen on the open board and removal clears the drawing.

Draw several strokes quickly as Maya. Each stroke should stay solid after release, the pen should stay available, and normal saves should pass quietly. With network throttling enabled, a sustained save shows **Changes still saving**. If a save fails or its response is lost, **Retry save** resolves that stroke before sending the later ones.

On a narrow viewport, draw above the center of the board and reload once the stroke saves. The stroke appears in the same place. Select **Hand** and drag the sketch aside, or hold Space and drag while using Pen. Select a History version and use **Return to live** to see that the view stays put. **Reset view** and reload both restore the starting frame. Panning leaves the board version unchanged.

With Maya and Lee both live, select the **Clear board** icon as Maya and confirm. Both live canvases become empty. Select the previous version in History to see the drawing again. **Return to live** returns to the empty board. If the clear response is lost, **Retry clear** uses the original key.

As Maya, select an earlier version in History, use **Fork this version**, and confirm. The child opens with that version's drawing and shows the origin in its header. Choose **Pen**, add another stroke on the child, and reopen the parent to see that its drawing and version are independent. If fork creation is unconfirmed, use **Back to history** to stay on the source version.

Draw a second stroke as Maya. Open **History** as Lee and select the first stroke’s version. Maya can save a third stroke while Lee stays at the selected version. Check that the clock details and History show the latest version, then use **Return to live** to see all three strokes. In History, arrow keys move focus, Home and End jump to the latest and earliest rows, Enter selects a version, and Escape returns focus to the History button.

For Vite development, keep Spring running and use `npm --prefix frontend run dev`. Open the same workspace path on Vite’s printed URL. The development server proxies `/boards/**` and `/auth/**` to Spring on port 8080. Set `WHITEBOARD_API_URL` before starting Vite if Spring uses another port.

Editable boards open with **Select** active. Use **Rectangle**, **Ellipse**, or **Diamond** to draw an outline. Each valid shape returns to Select. Choose a color for Pen, shapes, or Text and use the stroke width slider for Pen or shapes. Right-click the edge of a shape, or select it and open **Shape options**, to add fill or rotate by 90°. Drag the rotation handle to turn it freely. With **Text** active, click to type directly on the board, then press Shift+Enter to add a line or Enter to save. Scroll to pan, or use Ctrl+wheel to zoom around the pointer. The zoom buttons use the center, and **Reset view** restores default pan and zoom. [Workspace interaction](../docs/design/workspace.md)

Draw as Maya and use **Undo** in the header or Ctrl+Z to remove the stroke. Check that Lee sees the new version. Reload Maya's workspace and use **Redo** or Ctrl+Y to restore it. Open **Menu → Activity** from either account to see the create, undo, and redo entries. Choose the undo version in History to see the board as it was then. [Undo and activity design](../docs/adr/0013-compensate-board-actions-per-user.md)

To try live presence, use the [Redis profile setup](../README.md#run-two-instances-with-redis-notices) and open the same board as Maya and Lee in separate browser profiles. Move on the board and check that the other window shows a labeled cursor and a header badge. Hover, focus, or tap the badge to see the full username. Select a version in **History**, then choose **Return to live** to see the roster and cursors return. The Vite development proxy also supports WebSocket upgrades on `/boards/**`.

## Verify the browser flow

From the repository root, install the Playwright Chromium browser and run the tests with JDK 21 and Docker available.

```sh
npm --prefix frontend ci
npm --prefix frontend exec -- playwright install chromium
npm --prefix frontend run test:e2e
```

Set `WHITEBOARD_E2E_BROWSER=chrome` on the test command to use installed Google Chrome. The runner starts disposable PostgreSQL, Redis, and Spring Boot on port 8085. Isolated browser sessions verify drawing, History, fork recovery, live presence, and Redis state and notification failure. Set `WHITEBOARD_E2E_BACKEND_PORT` when 8085 is occupied. Set `WHITEBOARD_E2E_PRESENCE=0` to use PostgreSQL only and run the case that verifies drawing works with presence disabled.

Set `WHITEBOARD_E2E_USE_VITE=1` to run the same checks through the Vite development proxy. The default Vite port is 5173. This command uses alternate ports for both servers.

```sh
WHITEBOARD_E2E_USE_VITE=1 WHITEBOARD_E2E_BACKEND_PORT=18085 WHITEBOARD_E2E_VITE_PORT=15173 \
  npm --prefix frontend run test:e2e
```

The pull request workflow defines a separate **Browser E2E (Chromium)** job. It installs Playwright's Chromium build and system dependencies, then runs `npm run test:e2e` against Spring and disposable PostgreSQL and Redis. On failure, check the job log and the `browser-test-results` artifact for available screenshots and error context. [CI workflow](../.github/workflows/ci.yml) · [Playwright CI setup](https://playwright.dev/docs/ci)
