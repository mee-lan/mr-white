# Milestone 00 — Product Discovery

- **Checkpoint and revision** — 3 December 2026. Local documentation on `docs/build-in-public`, with merged API behavior reviewed at `main` revision `e5b33cd`.
- **What changed** — The discovery report defines the first browser workspace, editor and viewer journeys, feedback states and the API decisions to review before wireframing. [Product discovery report](../design/workspace.md)
- **Decision and trade-off** — A proposed board response that pairs the initial strokes with their committed sequence would help the single-instance browser establish its starting point. Starting from the planned catch-up endpoint could use the same event path for first load and recovery, with a change to checkpoint order.
- **Concept to keep** — When Maya views version `2` and the green circle commits at `3`, the historical canvas stays at `2`. The server head and the last version applied by the live client can also differ.
- **Challenge and resolution** — This checkout predates keyed stroke retries. Comparing it with local `main` and the Phase 5 plan confirmed which retry behavior belongs in the merged baseline.
- **Verification** — Checked the ten requested sections, local source links and heading anchors, whitespace, and the documentation-only change scope. Backend behavior was reviewed in source and existing tests. The Maven suite was outside this documentation check.
- **Sharing decision** — Devlog only. The next design review can supply an approved walkthrough and clearer evidence for a later update.

Historical record of the 3 December review. Later stack and save-feedback decisions are recorded in [ADR 0004](../adr/0004-react-konva-workspace.md), and current behavior is in the [workspace specification](../design/workspace.md).
