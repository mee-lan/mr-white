# Milestone 01 — Figma workspace and MCP setup

- **Checkpoint and revision** — 3 December 2026. Setup verified in Figma. The handoff is on the local `docs/build-in-public` branch, with the design roadmap introduced in `30024e5`. [Design tracker](../design/README.md#recorded-verification)
- **What changed** — The owner created the Time-Travel Whiteboard Design file in an Education team folder. Codex read Page 1 and created **MCP setup check**, a native Auto Layout frame containing an editable **Live** label.
- **Decision and trade-off** — An Education team folder gives the design file a stable home. A draft would have been quicker to start and would have needed a move if adopted as the project file.
- **What we learned** — A successful MCP sign-in establishes account access. Reading and writing the target file verify access to that file. In the test frame, a longer label makes the frame wider because its width hugs its content.
- **Challenge and fix** — The first identity check returned a Starter team. After switching to Education, `whoami` returned the `student` tier. MCP file creation still returned `Invalid planKey` for the key it supplied. The owner created the blank file in Figma's browser interface and shared the file link for the read and write checks.
- **Verification** — `whoami` confirmed the Education team, the metadata read returned Page 1, and the write returned a horizontal `FRAME` with a native `TEXT` child. The owner edited the label in Figma and confirmed the frame widened. To reproduce, expand **MCP setup check** in Layers and replace its label with a longer string.
- **Sharing decision** — Devlog only. Group this setup with a later design milestone once there is an approved whiteboard flow to demonstrate.
