package dev.whiteboard.board;

import java.util.UUID;

record BoardEvent(UUID boardId, long sequence, String type, String payload) {

    static final String STROKE_ADDED = "StrokeAdded";
    static final String BOARD_CLEARED = "BoardCleared";
}
