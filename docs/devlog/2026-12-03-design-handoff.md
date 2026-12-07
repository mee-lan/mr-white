# Design-to-code handoff

Milestone 07 links the approved workspace and prototype to the browser and API behavior. Figma MCP supplied renders and structured layouts for desktop live, replay and fork confirmation, and narrow Dark live. The frontend verification will use real pointer input and the two authenticated browser journeys. [Handoff](../design/workspace.md)

The browser separates displayed history, current head, and pending writes. A refresh can discover version 3 while the displayed drawing remains at version 2. Keyed stroke retry and the unconfirmed fork outcome differ because the fork endpoint has no retry key. The same-origin native frontend keeps the local Spring run simple and leaves the durable catch-up protocol to its Phase 5 checkpoint. Snapshot acceptance checks gate the build. Sharing decision is Devlog only.

Historical record of the 3 December review. Later stack and save-feedback decisions are recorded in [ADR 0004](../adr/0004-react-konva-workspace.md), and current behavior is in the [workspace specification](../design/workspace.md).
