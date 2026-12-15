# Browser presence, History, and the canvas camera

## Where this fits

Real-time interfaces often separate **session lifetime**, **message delivery**, and **screen projection**. The session defines when a tab participates. The transport supplies data. The view decides how those data are rendered. A whiteboard makes this distinction visible because two people can look at the same point through different cameras.

Maya may have a wide monitor while Lee is zoomed into a phone-sized viewport. If Maya sends screen pixels, Lee would see the pointer at the wrong place. Maya sends a point in board coordinates. Lee uses his own camera to place it.

## Session lifetime

```mermaid
sequenceDiagram
    participant B as Lee's browser
    participant S as Spring workspace
    participant L as Redis lease
    rect rgb(219, 234, 254)
        B->>S: Authorized board read advertises presence
        B->>S: Open WebSocket and join the live board
        S->>L: Acquire lease
        S-->>B: Joined and roster snapshot
    end
    rect rgb(243, 232, 255)
        Note over B: Lee selects a History version
        B->>S: Leave and close the presence socket
        S->>L: Release current lease
        Note over B,S: Durable catch-up continues over HTTP and SSE
        B->>S: Return to Live and join again
        S-->>B: Fresh roster snapshot
    end
```

`Workspace` runs presence only when an authorized board response enables it and no History version is selected. Opening the History rail alone leaves the tab live. Selecting a version removes presence from the render immediately and cancels the session's timers and handlers. Return to Live starts a new lease after the drawing session catches up. A transport failure during a live session can resume the same lease, preserving the tab's cursor counter. [Workspace integration](../../../frontend/src/Workspace.tsx) · [Browser presence session](../../../frontend/src/board-presence.ts)

The browser WebSocket reports how much application data is waiting to be written through `bufferedAmount`. At the snapshot's 20 or 10 Hz rate, the client sends its latest pending sample when that buffer is empty. A better sample replaces an older pending sample. The app clears a stale roster if the transport closes or stops producing snapshots, and retries with capped jittered backoff. [WebSocket standard](https://websockets.spec.whatwg.org/#dom-websocket-bufferedamount)

## Coordinate data flow

```mermaid
flowchart LR
    A["Maya's pointer in viewport pixels"] --> I["Inverse of Maya's camera"]
    I --> W["World point shared on the board"]
    W --> P["Lee's camera projection"]
    P --> B["Lee's labeled cursor in viewport pixels"]
    classDef browser fill:#dbeafe,stroke:#2563eb,color:#1e3a8a
    classDef transform fill:#f3e8ff,stroke:#7e22ce,color:#581c87
    class A,B browser
    class I,W,P transform
```

`BoardCanvas` subtracts the canvas origin and divides by scale to get a world point. The receiving canvas multiplies the point by its scale and adds its origin. This is the same transform used to place the Konva layer.

```typescript
return { x: (point.x - left) / scale, y: (point.y - top) / scale };
```

The remote cursor label lives in a separate DOM overlay, so its text stays the same screen size at every zoom. Pointer events pass through it. The browser shows one roster entry per account, and the public cursor ID from the join reply lets the tab hide its own cursor. Pointer exit, touch end, and cancellation enqueue an ordered clear. [Canvas implementation](../../../frontend/src/BoardCanvas.tsx)

## Failure and verification

| Scenario | What the browser does |
| --- | --- |
| Lee loses the live presence connection | Clear the roster and cursor information, show presence status, and wait for an authoritative replacement snapshot. |
| Lee selects History while Maya continues drawing | End Lee's presence participation while keeping the selected drawing pinned. Durable catch-up can advance behind it. |
| Lee returns Live | Finish the durable return flow, then join presence and replace the old view with a fresh snapshot. |
| The backend runs with PostgreSQL only | Use the capability header to leave presence disabled and continue drawing through HTTP and SSE. |

Rendering cursors in Konva could reuse the camera group directly. That would scale the label with the drawing unless each label compensates for zoom. The screen-space overlay keeps the labels legible with an explicit projection. The browser tests check that projection at narrow width and a different zoom, History and fork boundaries, same-account tabs, viewer touch, and recovery. [Playwright tests](../../../frontend/e2e/live-board.spec.ts)

## Knowledge check

- If Maya's zoom doubles, what should happen to the world coordinate she publishes for the same board point?
- Why does merely opening the History rail leave presence active?
- How does coalescing cursor frames change the result of congestion compared with queueing every move?
- Run the History browser scenario and add a breakpoint in `reportPointer`. Compare the world value it produces with the position rendered by the other viewport.

The transferable pattern is to share coordinates in a common space and let each client own its camera and participation lifetime.
