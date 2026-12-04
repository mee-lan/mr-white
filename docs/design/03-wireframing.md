# Milestone 03 — Low-fidelity wireframing

Use the approved [Canvas first direction](02-visual-direction.md#023--review-the-direction) and the [Phase 5 UI design plan](../phase-5/ui-design-plan.md). Review the structure and behavior of one reusable workspace at `1440 × 900` and `390 × 844`.

## 03.1 · Choose a history layout to wireframe

Use the same fixture at both sizes. At version `2`, Maya sees the blue L and red line on the parent board. Returning live to version `3` adds the green circle. Start with the historical editor view so we can check the version controls, **Return to live**, and **Fork this version** together.

| Placement | Trade-off |
| --- | --- |
| Bottom timeline | Preserves canvas width. At the narrow size, the timeline and actions can stack into two rows, using more height. |
| Collapsible side panel | Gives history a dedicated area on desktop. At the narrow size, an overlay can cover part of the drawing, and a closed panel adds a step to reach history. |

Use a **collapsible right-side History panel**. The owner wants the bottom area available for live editor drawing tools. A shared footer could work if pen controls and history took turns, with a mode switch to reach the other controls. A side panel gives editors and viewers a consistent History entry point in the header. Keep the displayed and latest versions and **Return to live** in the header, and place version selection and the editor's fork action in the panel.

Codex built and inspected four editable historical-editor wireframes on Page 1, covering desktop and narrow with history open and closed. The desktop panel docks beside the drawing. The narrow panel overlays its upper-right edge. The rendered frames kept the board name, displayed version, latest version, and **Return to live** legible in both states. In the narrow fixture, the open panel fits inside the viewport and clears the sample strokes. The owner approved the layout on 3 December 2026.

## 03.2 · Wireframe the editor, viewer, and fork flow

Use the approved workspace layout for the live editor, live viewer, historical editor and viewer, fork confirmation, and child board. Show the Pen in the bottom area of the live editor and keep the History entry point consistent for both roles. Use fixture values for board identity, role, head, and lineage while the [API questions](00-product-discovery.md#8-api-contracts-and-ui-implications) await review.

Check at desktop and narrow sizes that Maya can go from live at parent version `3` to historical version `2`, then return live or confirm a fork. The confirmation names the source board and version. The child workspace shows its own identity and inherited drawing, so Maya can tell where the next stroke will go. Check that Lee can inspect history and return live with read-only access throughout the flow.

Built and inspected six editable frames per size on Page 1: **Live editor**, **Live viewer**, **Viewer in history**, **Fork confirmation**, **New child board**, and **Child after first stroke**. Use the earlier **History open** frame for Maya's historical view. Parent version `3` has the green circle. The child opens at version `2` with the inherited strokes, and its version `3` adds a purple stroke. The layer check confirmed the role-specific controls, fork source and child lineage, native vectors, and text bounds. Rendered frame checks passed at both sizes. The owner approved proceeding to the feedback checkpoint, and the full walkthrough remains part of milestone review.

## 03.3 · Wireframe feedback and review

Built five editable feedback frames at each size. The status banner sits between the workspace header and canvas and keeps the board identity and version visible.

| Frame | What to verify |
| --- | --- |
| **Saving stroke** | Maya sees the dashed green circle on top of the last confirmed version `2`. |
| **Save unconfirmed** | The circle stays dashed, and **Retry save** represents the same intended stroke. The original request may already have committed. |
| **Stroke saved** | A confirmed save shows the circle solid at version `3`. |
| **Reconnecting** | Read-only Lee stays at historical version `2`. The header labels `3` as the latest known version and the banner offers **Refresh board**. |
| **Board refreshed** | A confirmed read refreshes the latest-version information while keeping Lee on historical version `2`. **Return to live** remains a separate action. |

Codex checked native layers, action labels, frame bounds, and rendered previews at both sizes. It also removed two duplicate **Return to live** layers outside the earlier desktop frames. The owner approved the wireframes on 3 December 2026. The task-by-task interaction walkthrough belongs to the prototype review.

### Other outcomes to annotate

- On first load, identify the board when possible and wait for its data and role before offering drawing. On a historical read in progress, keep the last correctly labelled picture. A failed load can offer a retry when the failure is recoverable.
- Distinguish an empty live board from historical version `0`. Live editors can start drawing, live viewers see an empty-board message, and historical users can return live.
- Keep board contents hidden when access is denied. Show a distinct missing-board state when the board is unavailable.
- For a confirmed save rejection, explain the failure. For a conflicting retry, keep the intended stroke available for review. The uncertain result uses the same save key and payload on retry.
- While a fork is pending, show its source version and prevent duplicate confirmation. On failure or an uncertain result, leave the historical view in place. Explain when the child may already exist.

The [discovery state table](00-product-discovery.md#6-loading-empty-error-offline-and-permission-states) remains the source for these outcomes. Carry the owner's request for fewer persistent explanations into the [final-design guidance](../phase-5/ui-design-plan.md#final-design-copy-and-disclosure).
