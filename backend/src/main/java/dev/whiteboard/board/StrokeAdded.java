package dev.whiteboard.board;

import java.util.UUID;

record StrokeAdded(UUID boardId, long sequence, String payload) {
}
