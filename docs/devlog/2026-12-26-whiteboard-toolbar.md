# Whiteboard toolbar and drawing styles

P07-M05 follows the merge of [PR #36](https://github.com/mee-lan/mr-white/pull/36). Presence, undo, and redo now share the header. Draw an outlined diamond with a green 10-unit edge, then fill and rotate it. A fork from before the rotation retains the same color and width with its earlier angle. [Phase verification](../phases/07-drawing-and-history-tools.md#p07-m05)

## Pen preview flicker

1. Open a board in two Chromium sessions with presence enabled. Choose Pen in the editor and drag a horizontal segment while holding the mouse button.
2. Keep the editor pointer still. Observe the middle of the active segment after two animation frames. Move the viewer pointer onto the board and wait for its remote cursor to appear. Check the same pixel again.
3. Move the editor pointer again, then release and check the saved board. Observe the active pen path and Konva line in the debugger, or add a temporary layout-effect probe for an active path with two or more samples and an empty Konva `points()` array.

On the merged PR #36 code, the probe reported four React commits with an active gesture and empty line points. The sampled pixel alpha was 0 after both the quiet pause and the viewer move. Ink could return on the next editor move and saved on release. The gesture stayed active.

The renderer supplies a fresh `points={[]}` during React updates. React Konva sees the changed array reference and overwrites the data written by the pointer handler. In a disposable comparison build, omitting that prop produced zero resets and pixel alpha 255 in both checks. The preview continued to save normally on release.

The follow-up fix removes the React line points prop, so the gesture code alone writes and clears the preview points. A Chromium regression first measured zero alpha mid-stroke, then confirmed the dot and line stayed visible during collaborator updates, release saved the stroke, and Escape canceled the next stroke. [Preview component](../../frontend/src/BoardCanvas.tsx)

**Sharing.** Devlog only. The regression captures the render-time reset and the verified fix.
