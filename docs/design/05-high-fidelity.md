# Milestone 05 — High-fidelity workspace

Use the [approved wireframes](03-wireframing.md) and [theme and component system](04-design-system.md). The workspace at desktop and narrow sizes keeps History, save state, and board identity distinct.

## Figma evidence

| State | Desktop | Narrow |
| --- | --- | --- |
| Live editor | [Light](https://www.figma.com/design/x1TH4xTpyyfPWdSkUHz1AC/Time-Travel-Whiteboard?node-id=30-2) | [Dark](https://www.figma.com/design/x1TH4xTpyyfPWdSkUHz1AC/Time-Travel-Whiteboard?node-id=30-2670) |
| Historical editor | [Light](https://www.figma.com/design/x1TH4xTpyyfPWdSkUHz1AC/Time-Travel-Whiteboard?node-id=30-85) | [Light](https://www.figma.com/design/x1TH4xTpyyfPWdSkUHz1AC/Time-Travel-Whiteboard?node-id=30-1152) |
| Read-only viewer | [Light](https://www.figma.com/design/x1TH4xTpyyfPWdSkUHz1AC/Time-Travel-Whiteboard?node-id=30-232) | [Dark](https://www.figma.com/design/x1TH4xTpyyfPWdSkUHz1AC/Time-Travel-Whiteboard?node-id=30-2778) |
| Fork confirmation and child | [Confirmation](https://www.figma.com/design/x1TH4xTpyyfPWdSkUHz1AC/Time-Travel-Whiteboard?node-id=30-443) | [New child](https://www.figma.com/design/x1TH4xTpyyfPWdSkUHz1AC/Time-Travel-Whiteboard?node-id=30-1563) |
| Save and connection | [Dark reconnecting](https://www.figma.com/design/x1TH4xTpyyfPWdSkUHz1AC/Time-Travel-Whiteboard?node-id=30-2433) | [Unconfirmed save](https://www.figma.com/design/x1TH4xTpyyfPWdSkUHz1AC/Time-Travel-Whiteboard?node-id=30-1683) |

## Decisions for owner review

- Keep the dot grid quiet and bind it to a theme role. The same editable stroke fixtures and workspace controls work in Light and Dark.
- Use recognizable icon controls for History, Pen, and theme. Keep concise live, replay, read-only, and recovery cues visible. Put optional control descriptions and child lineage in supporting detail. Keep the fork source and version visible in confirmation because they affect the decision.
- Separate selecting version `3` from returning live. Replay stays historical even when the selected version matches the latest one. The editor's Pen becomes available on returning live.
- Distinguish a confirmed rejection from an uncertain save. Both can retain the pending stroke, but only the uncertain state needs to say that the prior write may have succeeded. In both cases a retry preserves the intended stroke and its key.

## Verification

Checked 74 native Figma frames at `1440 × 900` and `390 × 844`, including explicit Dark review frames for the core paths and feedback. The additional states share the same Theme bindings. Checked native layers, linked components, text bounds, role-specific controls, and representative renders for live, history, fork confirmation, save uncertainty, and reconnect. The prototype adds the navigation and supporting detail interactions in Milestone 06.
