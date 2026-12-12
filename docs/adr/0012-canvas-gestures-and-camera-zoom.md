# ADR 0012 — Convert canvas gestures into committed edits

**Status** — Accepted by the owner for P07-M02 on 12 December 2026.

Use the existing Konva canvas and render the ordered objects from [ADR 0011](0011-identify-and-replay-board-objects.md). The Pen keeps the stroke endpoint. Rectangles and ellipses preview their world bounds until release. Text uses a labeled input after placement and commits on confirmation. Selection picks the topmost committed object. Dragging records an absolute position for one move, and the delete control or Delete key makes one removal request. Selection and previews stay local.

Queue each completed edit with a UUID idempotency key. Receipts and catch-up retire the same preview. A lost response hides the preview until the write is resolved. A definitive object conflict drops that edit, requests catch-up, and leaves other queued edits eligible to send. Removing an object while it is being dragged cancels that draft.

Ctrl+wheel zooms around the pointer. Zoom buttons anchor at the viewport center and are accessible by keyboard and touch. Use bounded steps from 50% to 400% of the responsive fit. Reset view resets zoom and pan. Keep the camera when switching between live and History. No gesture for touch pinch zoom is added in this milestone.

The camera transforms both rendering and pointer input. A zoom changes the screen mapping, and no request is sent for it. Shape geometry is still stored in world units. Finish or cancel a draft before changing its transform.

[Phase plan](../phases/07-drawing-and-history-tools.md#p07-m02) · [Learning README](../learning/p07-m02-drawing-and-zoom/README.md)
