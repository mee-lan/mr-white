package dev.whiteboard.board;

import java.util.UUID;

import io.swagger.v3.oas.annotations.media.Schema;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

record ShapeEdit(
        @Schema(allowableValues = {"ShapeCreated", "ShapeMoved", "ShapeDeleted", "ShapeFillChanged", "ShapeRotated"})
        String type,
        String id, @Schema(allowableValues = {"RECTANGLE", "ELLIPSE", "DIAMOND", "TEXT"}) String kind,
        Double x, Double y, Double width, Double height, String text, String color,
        @Schema(description = "Fill state for geometric shape creation or a fill change. Omitted on legacy creation.")
        Boolean filled,
        @Schema(description = "Absolute clockwise angle in degrees in [0, 360). Used for rotation edits.")
        Double rotation,
        @Schema(description = "Optional positive, finite outline width in board units for geometric shape creation.")
        Double outlineWidth) {

    JsonNode payload(JsonMapper json) {
        if (id == null || type == null) {
            throw new IllegalArgumentException("Object ID and event type are required");
        }
        ObjectNode payload = json.createObjectNode();
        if (BoardEvent.SHAPE_CREATED.equals(type)) {
            UUID shapeId = UUID.fromString(id);
            if (!shapeId.toString().equals(id)) {
                throw new IllegalArgumentException("New object IDs must be canonical UUIDs");
            }
            payload.put("id", id);
            setPosition(payload);
            if (kind == null || color == null || color.isBlank() || color.length() > 80) {
                throw new IllegalArgumentException("Object kind and color are required");
            }
            payload.put("kind", kind);
            ObjectNode data = payload.putObject("data").put("color", color);
            switch (kind) {
                case "RECTANGLE", "ELLIPSE", "DIAMOND" -> {
                    if (!finite(width) || !finite(height) || width <= 0 || height <= 0) {
                        throw new IllegalArgumentException("Width and height must be positive and finite");
                    }
                    data.put("width", width).put("height", height);
                    if (filled != null) {
                        data.put("filled", filled);
                    } else if ("DIAMOND".equals(kind)) {
                        data.put("filled", false);
                    }
                    if (outlineWidth != null) {
                        if (!finite(outlineWidth) || outlineWidth <= 0) {
                            throw new IllegalArgumentException("Outline width must be positive and finite");
                        }
                        data.put("outlineWidth", outlineWidth);
                    }
                }
                case "TEXT" -> {
                    if (text == null || text.isBlank() || text.length() > 1000) {
                        throw new IllegalArgumentException("Text must contain 1–1000 characters");
                    }
                    data.put("text", text);
                }
                default -> throw new IllegalArgumentException("Unknown object kind");
            }
        } else {
            if (!id.matches("legacy-[1-9][0-9]{0,18}") && !UUID.fromString(id).toString().equals(id)) {
                throw new IllegalArgumentException("Invalid object ID");
            }
            payload.put("id", id);
            switch (type) {
                case BoardEvent.SHAPE_MOVED -> setPosition(payload);
                case BoardEvent.SHAPE_DELETED -> { }
                case BoardEvent.SHAPE_FILL_CHANGED -> {
                    if (filled == null) {
                        throw new IllegalArgumentException("Fill state is required");
                    }
                    payload.put("filled", filled);
                }
                case BoardEvent.SHAPE_ROTATED -> {
                    if (!finite(rotation) || rotation < 0 || rotation >= 360) {
                        throw new IllegalArgumentException("Rotation must be in [0, 360) degrees");
                    }
                    payload.put("rotation", rotation);
                }
                default -> throw new IllegalArgumentException("Unknown shape edit type");
            }
        }
        return payload;
    }

    private void setPosition(ObjectNode payload) {
        if (!finite(x) || !finite(y)) {
            throw new IllegalArgumentException("Position must have finite coordinates");
        }
        payload.put("x", x).put("y", y);
    }

    private static boolean finite(Double value) {
        return value != null && Double.isFinite(value);
    }
}
