# Milestone 02 — UI exploration and visual direction

Explore how to emphasize the drawing and its history. Use the [product discovery journeys](00-product-discovery.md#5-primary-user-journeys) and the [shared fixture](../phase-5/ui-design-plan.md#pass-1--design-the-interaction-in-grayscale).

## 02.1 · Agree on the comparison

Maya is viewing the parent board at version `2`, with a blue L and a red line. The latest version is `3`, which adds a green circle. The study shows the historical canvas, board identity, selected version, latest version, and **Return to live** and **Fork this version** actions. Test control placement and the narrow layout during wireframing.

| Direction | Visual treatment | Trade-off |
| --- | --- | --- |
| Canvas first | Quiet header and history bar, with strong text for the selected version and clear action labels. | Gives drawing visual priority. The history controls need enough emphasis for someone to find them quickly. |
| History first | A distinct history surface with the selected version and playback controls grouped and emphasized. | Makes replay easier to spot. The history bar can draw attention away from the strokes during regular drawing. |

The owner selected **Canvas first** for the first study. It gives the drawing priority in both modes. Revisit the history treatment if the review shows that someone misses the selected version or cannot find **Return to live** without prompting.

## 02.2 · Build the Figma study

Built **Canvas first · Historical replay** on Page 1 of the Design file. The `1440 × 900` frame uses Auto Layout, native text, and two editable vector strokes. The controls are grayscale, and the strokes retain their fixture colors. **Workshop board** is a fixture name. Codex checked the layer types, absence of image fills, and the full-frame preview.

## 02.3 · Review the direction

Use these questions to review the study and carry the same tasks into wireframing.

1. Which board and version are on screen? What is the latest version?
2. Where would you return to live? Will the green circle appear when you do?
3. Which version would **Fork this version** copy? After confirmation, where would a new stroke belong?

The owner approved **Canvas first** on 3 December 2026. Keep the drawing visually dominant and give the selected version and **Return to live** enough emphasis to find quickly. The task-by-task walkthrough is pending for the desktop and narrow wireframes. Revisit the history treatment if it is hard to find in that review. [Decision and verification](../devlog/2026-12-03-canvas-first.md)
