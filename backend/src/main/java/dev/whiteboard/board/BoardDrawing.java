package dev.whiteboard.board;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

final class BoardDrawing {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private final Map<String, Shape> shapes = new LinkedHashMap<>();

    void restore(JsonNode value) {
        Shape shape = JSON.treeToValue(value, Shape.class);
        shapes.put(shape.id(), shape);
    }

    void apply(long sequence, String type, int version, JsonNode payload) {
        if (!payload.isObject() || version != BoardEvent.versionFor(type)) {
            throw new IllegalArgumentException("Unsupported board event payload or version");
        }
        switch (type) {
            case BoardEvent.STROKE_ADDED -> {
                JsonNode origin = payload.path("points").path(0);
                Shape stroke = new Shape("legacy-" + sequence, "STROKE", origin.path("x").asDouble(),
                        origin.path("y").asDouble(), payload);
                shapes.put(stroke.id(), stroke);
            }
            case BoardEvent.BOARD_CLEARED -> shapes.clear();
            case BoardEvent.SHAPE_CREATED -> restore(payload);
            case BoardEvent.SHAPE_MOVED -> {
                Shape shape = requirePresent(payload);
                Shape moved = new Shape(shape.id(), shape.kind(), payload.path("x").asDouble(),
                        payload.path("y").asDouble(), shape.data());
                // Reject translations that cannot be represented as finite world coordinates.
                if (moved.kind().equals("STROKE")) {
                    moved.stroke();
                }
                shapes.put(shape.id(), moved);
            }
            case BoardEvent.SHAPE_DELETED -> shapes.remove(requirePresent(payload).id());
            default -> throw new IllegalArgumentException("Unknown board event type " + type);
        }
    }

    private Shape requirePresent(JsonNode payload) {
        Shape shape = shapes.get(payload.path("id").asString());
        if (shape == null) {
            throw new IllegalArgumentException("Object is no longer on the board");
        }
        return shape;
    }

    List<Shape> shapes() {
        return List.copyOf(shapes.values());
    }

    List<JsonNode> strokes() {
        return shapes.values().stream().filter(shape -> shape.kind().equals("STROKE")).map(Shape::stroke).toList();
    }

    record Shape(String id, String kind, double x, double y, JsonNode data) {

        JsonNode stroke() {
            JsonNode origin = data.path("points").path(0);
            double dx = x - origin.path("x").asDouble();
            double dy = y - origin.path("y").asDouble();
            if (dx == 0 && dy == 0) {
                return data;
            }
            ObjectNode translated = (ObjectNode) data.deepCopy();
            for (JsonNode point : translated.path("points")) {
                double nextX = point.path("x").asDouble() + dx;
                double nextY = point.path("y").asDouble() + dy;
                if (!Double.isFinite(nextX) || !Double.isFinite(nextY)) {
                    throw new IllegalArgumentException("Object position exceeds the coordinate range");
                }
                ((ObjectNode) point).put("x", nextX).put("y", nextY);
            }
            return translated;
        }
    }
}
