# Milestone 04 — Design system

- **Checkpoint and revision** — 3 December 2026. Verified Figma assets, local documentation on `docs/build-in-public`. [Design system brief](../design/04-design-system.md)
- **What changed** — Added Light and Dark semantic color modes, shared primitives and layout values, four typography styles, reusable controls, and composed History and fork patterns.
- **Decision and trade-off** — Own the whiteboard patterns and semantic roles, and use Lucide for standard icons. Palette aliases add a layer of naming and let the same components change with a theme or a future project's palette.
- **What we learned** — Interaction variants define control behavior and affordances. The enclosing frame's variable mode defines the theme. A selected version and a primary confirmation can share a color role and still have independent component states.
- **Challenge and fix** — Focus initially increased component bounds because the stroke participated in Auto Layout. Excluding it held the target size steady in both themes. The narrow fork example retains the source version through success, confirmed failure, and uncertainty.
- **Verification** — Checked 19 color pairs in each theme, scoped variable bindings, shared typography, instance swaps, linked controls, and desktop and narrow previews. Temporarily changing the Light primary alias changed the selected version and confirmation button while Dark kept its own value. Restored the alias after the check.
- **Sharing decision** — Devlog only. Show the system alongside the later walkthrough.
