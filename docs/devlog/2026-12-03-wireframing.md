# Milestone 03 — Low-fidelity whiteboard wireframes

- **Checkpoint and revision** — 3 December 2026. The owner approved the wireframes in Figma. The documentation handoff is local on `docs/build-in-public`. [Wireframing brief](../design/workspace.md)
- **What changed** — The editable desktop and narrow wireframes cover the editor and viewer workspace, replay, fork confirmation and child board, save feedback, and reconnect and refresh states.
- **Decision and trade-off** — A collapsible History panel gives drawing tools their own space at the bottom. It docks beside the desktop canvas and overlays part of the narrow canvas when open. Board identity, displayed version, and **Return to live** stay in the header during replay.
- **What we learned** — An unconfirmed save and an interrupted live connection communicate different uncertainties. The dashed stroke shows that confirmation is pending. The connection banner explains freshness while Lee's historical view stays on version `2`.
- **Challenge and fix** — Two duplicate **Return to live** layers from the desktop build appeared outside the frames. The later layer check located and removed them. The owner also found the static explanations too prominent for the final UI. [Final-design guidance](../design/workspace.md)
- **Verification** — Checked editable layers, role-specific controls, source and child labels, text bounds, and rendered previews at both sizes. The owner approved the visible wireframes. The task-by-task interaction walkthrough is planned for the prototype review.
- **Sharing decision** — Devlog only. Group the wireframes and final visual treatment with a later prototype walkthrough.

Historical record of the 3 December review. Later stack and save-feedback decisions are recorded in [ADR 0004](../adr/0004-react-konva-workspace.md), and current behavior is in the [workspace specification](../design/workspace.md).
