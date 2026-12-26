package dev.whiteboard.board;

import java.util.UUID;

record BoardEvent(UUID boardId, long sequence, String type, String payload, int schemaVersion) {

    static final String STROKE_ADDED = "StrokeAdded";
    static final String BOARD_CLEARED = "BoardCleared";
    static final String SHAPE_CREATED = "ShapeCreated";
    static final String SHAPE_MOVED = "ShapeMoved";
    static final String SHAPE_DELETED = "ShapeDeleted";
    static final String SHAPE_FILL_CHANGED = "ShapeFillChanged";
    static final String SHAPE_ROTATED = "ShapeRotated";
    static final String ACTION_UNDONE = "ActionUndone";
    static final String ACTION_REDONE = "ActionRedone";

    BoardEvent {
        // A Redis notice from the earlier envelope has no schemaVersion property.
        if (schemaVersion == 0) {
            schemaVersion = 1;
        }
    }

    static int versionFor(String type) {
        return switch (type) {
            case SHAPE_CREATED, SHAPE_MOVED, SHAPE_DELETED, SHAPE_FILL_CHANGED, SHAPE_ROTATED -> 2;
            case ACTION_UNDONE, ACTION_REDONE -> 3;
            default -> 1;
        };
    }
}
