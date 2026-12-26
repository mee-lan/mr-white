# ADR 0018 — Save shape appearance edits

**Status** — Accepted for P07-M04 on 26 December 2026.

Rectangles and ellipses support two schema-2 edits. `ShapeFillChanged` sets the absolute boolean `filled`. `ShapeRotated` sets an absolute clockwise angle in degrees from 0 inclusive to 360 exclusive. Rotation uses the rectangle or ellipse center. The stored world position and dimensions keep their meaning. Each action changes one property and the board's commit order determines the final value of conflicting writes to that property.

Use the existing editor authorization, board lock, idempotency receipt, event projection, and snapshot paths. A deleted object or an unsupported kind produces an edit conflict. Keep the undo conflict rule in [ADR 0013](0013-compensate-board-actions-per-user.md). Another editor's later change to the same object blocks compensation even when the two edits affect different properties. Forks inherit the event prefix and its appearance.

The workspace explicitly sets `filled: false` on new geometries. Older creation events, snapshots, and API callers can omit the field to retain their existing solid appearance. Absent rotation defaults to zero. New freehand geometry uses the existing stroke point format, with gentle bends rounded during capture so replay uses the same geometry as the preview.

Each app instance needs readers that support the two new event types before this build accepts shape appearance edits. An older release cannot replay logs containing those events without a compatibility backport.

## Diamond and outline width

P07-M05 adds diamonds to the same event payload and editing rules. A diamond uses the four side midpoints of its bounds and rotates around their center. An omitted fill on a new diamond means an outline. An optional `outlineWidth` on geometric creation persists the selected board-unit width. An outline without a width uses the previous default of 3. New readers can replay existing boards. Readers must support the new kind before any runtime accepts diamond creation.

[Phase plan](../phases/07-drawing-and-history-tools.md#p07-m04)
