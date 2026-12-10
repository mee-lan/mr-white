# Workspace interaction specification

The [Workspace page](https://www.figma.com/design/x1TH4xTpyyfPWdSkUHz1AC/Time-Travel-Whiteboard?node-id=29-562) holds all 164 editable Slate frost workspace frames. Use the [desktop and narrow state matrix](README.md), the [ten native prototype starts](README.md), and the [theme and component system](design-system.md). The migration verified frame bounds, representative renders, and the prototype route graph. Presenter playback remains unverified. The Figma drawing interaction is a click fixture.

## Canvas navigation

- Use the whole drawing viewport beneath the floating controls. The default camera fits and centers the original 1440 × 900 frame so existing strokes retain their starting placement and proportions. Input and rendering extend beyond that frame. Convert viewport positions to world points before saving and keep stroke widths in world units.
- Live editors draw with Pen and drag to pan with Hand, using either mouse or one finger. With the canvas focused or before a control takes focus, holding Space temporarily enables mouse drag to pan. Viewers and historical views can drag to pan directly. With canvas focus, arrow keys navigate the board. History keeps its own keyboard navigation. A cancelled Pen gesture discards its draft.
- Reset view restores the default responsive framing. Resize recomputes the fit while preserving the inspected world center. The viewport stays put through History selections and Return to live. A reload starts at the default frame. User-controlled zoom is planned in [P07-M02-T03](../phases/07-drawing-and-history-tools.md#p07-m02).

## Layout and controls

- Use an edge-to-edge drawing viewport at 1440 × 900 and 390 × 844. Float the desktop header and History with a 24 px inset and the narrow controls with a 12 px inset. The header is 52 px tall on desktop and 50 px for live or 98 px for replay at narrow width. History is 272 px wide on desktop and 248 px at narrow width. Opening History keeps the canvas size and pointer-to-board transform stable. The canvas tray floats at bottom center with named Pen and Hand icon buttons for live editors, and a Reset view icon button in every loaded board view.
- Map the [Slate frost Theme roles](design-system.md) to the Light and Dark palettes. Keep the neutral drawing surface and restrained workspace wash. Use 12 px backdrop blur for floating controls and History. Fork confirmation and recovery use solid `surface/panel`. Use Inter 18/24 and 16/22 for workspace headings, 13 px for compact actions, 14/20 for standard labels and body, and 12/16 for metadata.
- Carry over **Button**, **Icon button**, their compact variants, **History graph**, **Status indicator**, **Supporting detail**, **History panel**, and **Fork confirmation**. Compact controls have 44 px minimum targets around 36 px visual surfaces, and History rows are 48 px tall. Focus styling fits inside the same target footprint. The sample blue L, red line, and green circle belong to a seeded local board.
- **Fork lanes** orders events newest first and uses event labels for replay selection. A filled marker and **Live** identify the head. An outlined marker, highlighted row, and **Viewing** identify replay, including replay of the head. A side connector can show a known child at its source event. Keep the sequence as the replay identifier and in fork confirmation where it disambiguates the source. [Desktop editor](https://www.figma.com/design/x1TH4xTpyyfPWdSkUHz1AC/Time-Travel-Whiteboard?node-id=30-85) · [Narrow viewer](https://www.figma.com/design/x1TH4xTpyyfPWdSkUHz1AC/Time-Travel-Whiteboard?node-id=30-2778)
- **Sketch study** is a sample existing child in Figma. Parent History needs data about children the caller can see before it can draw their branch lanes. The planned board response provides parent lineage on the child. Use the single parent rail when visible child lineage is unavailable and review any additional API work during implementation planning.
- Keep the board identity and actionable recovery cues visible. During replay, show **Return to live** and a plain clock with a dot when a newer known version exists. Use the arrow-clock to open History, the eye to indicate viewer permissions, and a live dot for the live state. Give each icon an accessible name. Show exact versions, viewer permissions, and optional details on hover, keyboard focus, and tap. Reveal the full child-board name when truncated. Use dialog focus containment and restore focus on dismissal. Version navigation needs arrow keys, Home and End, and explicit selection.

## State and API contract

| User action or state | Browser behavior and server contract |
| --- | --- |
| Open known board | Serve the shell from Spring Boot at `/workspace/{boardId}`. Load `GET /boards/{boardId}` with the browser's same-origin Basic credentials and session cookie. Show loading, empty editor/viewer, denied, missing, and retryable unavailable states. |
| Identify the board and its head | The board response includes role, committed head, and displayed sequence. It includes the parent board ID and fork cutoff for readers who can also read the parent. Read both fields and the strokes from the same statement. Board names are presentation labels for the demo UUID and child identities. |
| Draw and save | Convert pointer input to world coordinates using the viewport transform. Keep stroke geometry and widths in world units. Store the stroke and one UUID key before the first request. Send `POST /boards/{boardId}/strokes` with the existing stroke schema, `Idempotency-Key`, and a fresh CSRF token. Keep queued strokes solid with their original color and width. Accept subsequent strokes immediately and dispatch writes in order. Routine saves are quiet, with one notice after two seconds of sustained saving. A confirmed rejection can be retried with the same stroke and key. When the result is uncertain, hide that optimistic copy and keep its stroke and key for Retry save. Reconcile confirmed saves by their returned sequence against the applied live drawing. |
| Clear the board | Show the Clear board icon in the live editor's header. A modal explains that clearing affects everyone and retains earlier versions in History. Initial focus is on Cancel. Escape cancels and focus returns to the trigger. Enable clearing once there is saved ink and previous saves have settled. On confirmation, send the keyed clear request. Pause drawing until the clear resolves and offer same-key retry if necessary. Mark the resulting History row **Board cleared**. |
| See a live update or reconnect | Use the existing same-origin EventSource. On `ready`, `StrokeAdded`, `BoardCleared`, or a two-second periodic check, request events after the last sequence applied to the live drawing. Coalesce overlapping read requests. Keep the prior canvas visible during a transient interruption and update the live cache after recovery. |
| Replay and return live | Read `GET /boards/{boardId}?atSequence=N` with an inclusive cutoff. Separate selected history from the committed head, including when both match. Ignore superseded history requests. A committed update may advance Latest while historical strokes remain pinned. Return to live catches up the live drawing and restores the editor's tool selection. |
| Fork | Show **Fork this version** in the History panel after the editor's selected version has loaded. Confirm the source board and version in a modal with initial focus on Cancel. Submit `POST /boards/{boardId}/forks` with `{atSequence}` and CSRF. On success, navigate to the returned child UUID. Show permitted lineage through the child's header detail. A rejection preserves selection and offers **Try again**. An uncertain result offers **Back to history**, since a retry could create a duplicate child. |
| Viewer | The role comes from the server for this board. Replay and live remain available. Omit drawing and fork controls. Exercise direct viewer writes against both API endpoints in verification. |

## Engineering and verification

The implemented stack is React, TypeScript, Vite, and Konva, with built assets served by Spring. [ADR 0004](../adr/0004-react-konva-workspace.md) records the approved change from native modules and dashed pending ink.

Use real PostgreSQL for the snapshot gate and browser journeys. Compare actual Chromium behavior at both review sizes and themes, including editor/viewer sessions, keyboard focus and navigation, touch, delayed and uncertain writes, reconnect, and fork isolation. Compare the screenshots with the Figma renders. Run Maven verification for server changes. Snapshots and the initial browser slice are integrated. The [browser phase](../phases/04-browser-workspace.md) owns the next increments and their evidence.

## Entry and error behavior

Load the board and its role before enabling drawing. Distinguish loading, empty, unknown, denied, and transient-unavailable states. Keep the prior historical canvas during a failed or superseded selection. Expose retry for recoverable failures. Keep the board hidden when access is denied. A live viewer can replay and return live but cannot draw or fork.

For stroke failures, retain the intended stroke and its key. An uncertain result may already have committed. A retry resolves the oldest queued write before later dispatch. Browser tab persistence is not implemented. Fork failure preserves the selected version, and an uncertain creation offers Back to history because the child may already exist.

## Copy, access, and review fixture

Keep the drawing dominant. Use concise control labels and meaningful status feedback. Expose secondary details through hover, keyboard focus, and tap, with accessible names and visible focus. Keep recovery, Return to live, and fork source/version discoverable.

Use the same fixture for review. Version 0 is empty, 1 adds a blue L, 2 adds a red line, and 3 adds a green circle. Replay 2 while live advances, then fork 2 and add a different child stroke. Verify board identity and independence. The known-board demo uses preconfigured Basic accounts. Account onboarding belongs to Phase 06.

## Approved evolution

The earlier desktop docked History panel was replaced by the floating overlay. Quiet solid queued strokes replace the earlier dashed pending and saving/saved frames. Figma retains illustrative historical states, so use this specification and ADR 0004 for current save behavior. The browser adds Hand and Reset view icons to the pen tray, and a Clear board icon and confirmation. The Figma prototypes cover the earlier controls.
