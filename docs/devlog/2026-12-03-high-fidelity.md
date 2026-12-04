# Milestone 05 — High-fidelity whiteboard

- **What changed** — Built the editor, viewer, replay, fork, save, reconnect, and board entry states as editable Figma frames. [Frame handoff](../design/05-high-fidelity.md)
- **Decision and trade-off** — Kept the canvas visually dominant, used icon controls with supporting detail, and kept the short state and recovery cues that users need to act.
- **What we learned** — Selecting the latest version and returning live lead to the same drawing, and only the second action resumes editing for an editor.
- **Challenge and fix** — Added explicit destinations for each visible version and a separate rejection state so the walkthrough can distinguish a failed save from a lost reply.
- **Verification** — Checked 74 native frames for layer bounds and required controls. Visually inspected representative desktop and narrow Light and Dark frames and their critical states.
- **Sharing decision** — Devlog only. Pair the polished frames with an interactive walkthrough after prototype review.
