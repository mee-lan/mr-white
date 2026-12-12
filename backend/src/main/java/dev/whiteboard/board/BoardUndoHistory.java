package dev.whiteboard.board;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

final class BoardUndoHistory {

    private final BoardDrawing drawing = new BoardDrawing();
    private final ArrayDeque<Change> undo = new ArrayDeque<>();
    private final ArrayDeque<Undone> redo = new ArrayDeque<>();
    private final Map<String, Long> originalLayers = new HashMap<>();
    private final Map<String, Long> otherEdits = new HashMap<>();

    void apply(long sequence, String type, int version, JsonNode payload, boolean mine) {
        String id = BoardEvent.STROKE_ADDED.equals(type) ? "legacy-" + sequence : payload.path("id").asString();
        BoardDrawing.Shape before = drawing.current(id);
        drawing.apply(sequence, type, version, payload);
        if (BoardEvent.STROKE_ADDED.equals(type) || BoardEvent.SHAPE_CREATED.equals(type)) {
            originalLayers.put(id, sequence);
        }
        if (!mine) {
            otherEdits.put(id, sequence);
            return;
        }
        switch (type) {
            case BoardEvent.ACTION_UNDONE -> redo.push(new Undone(take(undo.poll(), payload), sequence));
            case BoardEvent.ACTION_REDONE -> {
                Undone reverted = redo.poll();
                undo.push(take(reverted == null ? null : reverted.change(), payload));
            }
            default -> {
                undo.push(new Change(sequence, id, before, drawing.current(id)));
                redo.clear();
            }
        }
    }

    private Change take(Change change, JsonNode payload) {
        if (change == null || change.sequence() != payload.path("targetSequence").asLong()) {
            throw new IllegalStateException("Compensation does not match the actor's history");
        }
        return change;
    }

    JsonNode compensation(boolean redoing, JsonMapper json) {
        Undone reverted = redo.peek();
        Change change = redoing ? (reverted == null ? null : reverted.change()) : undo.peek();
        if (change == null) {
            throw new BoardEventStore.ShapeConflictException(redoing ? "Nothing to redo" : "Nothing to undo");
        }
        long reference = redoing ? reverted.atSequence() : change.sequence();
        if (otherEdits.getOrDefault(change.id(), 0L) > reference) {
            throw new BoardEventStore.ShapeConflictException("Another editor changed this object");
        }
        BoardDrawing.Shape after = redoing ? change.after() : change.before();
        var result = json.createObjectNode().put("targetSequence", change.sequence()).put("id", change.id());
        result.set("shape", json.valueToTree(after));
        if (after != null && drawing.current(change.id()) == null) {
            long originalLayer = originalLayers.get(change.id());
            drawing.shapes().stream()
                    .filter(shape -> originalLayers.get(shape.id()) > originalLayer)
                    .findFirst().ifPresent(shape -> result.put("beforeId", shape.id()));
        }
        return result;
    }

    private record Change(long sequence, String id, BoardDrawing.Shape before, BoardDrawing.Shape after) { }

    private record Undone(Change change, long atSequence) { }
}
