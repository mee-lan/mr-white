# P07-M02 — From a canvas gesture to a drawing event

Maya drags across the canvas to make a rectangle. While she moves the pointer, the browser can show a draft immediately. When she releases, the browser measures the rectangle in world coordinates and queues a single `ShapeCreated` command. Lee sees the shape after the server commits that command and his browser catches up.

```mermaid
flowchart LR
    Pointer["Pointer position on screen"] --> World["Convert to world coordinates"]
    World --> Draft["Show a local preview"]
    Draft --> Release["Release or confirm"]
    Release --> Queue["Queue one command and retry key"]
    Queue --> Commit["Server assigns a board sequence"]
    Commit --> Replay["Clients apply the committed event"]
```

## Draw, select, and move

A drag in either direction defines a box. Taking the smaller coordinates makes the top-left independent of which corner Maya started from. Rectangles and ellipses use the same bounds. For text, the browser keeps the placement while Maya types, then commits when she confirms. [Canvas gestures](../../../frontend/src/BoardCanvas.tsx) · [Bounds helper](../../../frontend/src/drawing-tools.ts)

```ts
return { x: Math.min(start.x, end.x), y: Math.min(start.y, end.y),
  width: Math.abs(end.x - start.x), height: Math.abs(end.y - start.y) };
```

The Konva hit test returns the topmost committed object at the pointer. Its group carries the stable ID. Dragging updates the local preview of that object, then sends its ID and final world position in a `ShapeMoved` command. Delete sends `ShapeDeleted` for the same ID. Earlier versions still contain the original event that created the object. [Stable ID and event rules](../p07-m01-drawing-events/README.md)

If the move response is lost, the queue keeps the command and its idempotency key. Resending the same move can return the first receipt without adding another event. If Lee deleted the object before the server got a new move, the server returns 409 and the browser catches up to the committed drawing. [Save queue](../../../frontend/src/board-session.ts)

## Keep the point under the mouse

At the default fit, think of the pointer as 200 pixels right of center. At one pixel per world unit, it points 200 world units right of the camera center. At two pixels per world unit, that same screen offset covers only 100 world units. To keep the same world point under the pointer, the camera center moves 100 world units to the right as it zooms.

```ts
const offset = { x: anchor.x - viewport.width / 2, y: anchor.y - viewport.height / 2 };
const shift = 1 / (fit * camera.zoom) - 1 / (fit * zoom);
return { zoom, center: { x: camera.center.x + offset.x * shift, y: camera.center.y + offset.y * shift } };
```

With the zoom buttons, the anchor is the viewport center, so `offset` is zero and the camera center stays put. With Ctrl+wheel, the anchor is the pointer. Both change how the browser draws the objects. The next pointer gesture uses the inverse transform before it saves, so the board log still contains world coordinates. [Camera math](../../../frontend/src/drawing-tools.ts) · [Decision record](../../adr/0012-canvas-gestures-and-camera-zoom.md)

## Try explaining it

- Why does a dragged object produce one move event even though the pointer sends many move updates?
- How does the camera preserve the point under the mouse while zooming, and why does that produce no edit event?
