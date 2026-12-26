# Whiteboard editing and navigation

**Checkpoint.** P07-M04 on `feature/whiteboard-editing-navigation`, 26 December 2026. This is a branch checkpoint for review. [Phase record](../phases/07-drawing-and-history-tools.md#p07-m04)

**Demonstration.** Open an editable board and scroll to pan. Hold Ctrl and scroll to inspect one point without moving it on screen. Type a two-line label on the board. Draw a rectangle around it, then use the outline to select, fill, and rotate the shape. Fork the version before rotation to keep the filled rectangle upright.

**Design.** The camera keeps a local screen mapping. Fill and rotation go through the existing ordered event log and save queue. This makes History and forks show what collaborators saw at the chosen version, and keeps undo subject to the existing same-object rule. Each change updates one shape property. Older readers need support for the two event types before they can replay those edits. [Appearance ADR](../adr/0018-save-shape-appearance-edits.md)

**Challenge.** Starting in Select exposed tests that relied on Pen being active by default. Those scenarios now choose Pen explicitly. The shape test also caught a transparent interior intercepting clicks on a note. Konva paints a separate hit canvas for selection, so outline-only shapes disable fill there as well.

**Pen path.** The existing Konva tension option smooths a whole line. A small capture-time path rounds gentle bends and retains sharp corners. Saving those same points keeps drawing and replay consistent, and older strokes retain their original points.

**Verification.** See the [phase record](../phases/07-drawing-and-history-tools.md#p07-m04) for the Chromium and Maven results. In IntelliJ, run `BoardEventStoreTest` or `StrokeSaveReloadTest` with JDK 21 and Docker.

**Sharing.** Devlog only for this branch checkpoint. The shape sequence fits the broader release demonstration after integration.
