package dev.whiteboard.board;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.json.JsonMapper;

class BoardShapeAppearanceTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String CREATE = """
            {"id":"shape","kind":"RECTANGLE","x":10,"y":20,
             "data":{"width":60,"height":40,"color":"blue","filled":false}}
            """;
    private static final String FILL = """
            {"id":"shape","filled":true}
            """;
    private static final String ROTATE = """
            {"id":"shape","rotation":45}
            """;

    @Test
    void styleEditsPreservePositionAndUndoOnlyTheLatestChange() {
        var history = new BoardUndoHistory();
        history.apply(1, "ShapeCreated", 2, JSON.readTree(CREATE), true);
        history.apply(2, "ShapeFillChanged", 2, JSON.readTree(FILL), true);
        history.apply(3, "ShapeRotated", 2, JSON.readTree(ROTATE), true);

        var undo = history.compensation(false, JSON);
        var shape = undo.path("shape");
        assertThat(undo.path("targetSequence").asLong()).isEqualTo(3);
        assertThat(shape.path("x").asDouble()).isEqualTo(10);
        assertThat(shape.path("data").path("filled").asBoolean()).isTrue();
        assertThat(shape.path("data").has("rotation")).isFalse();

        history.apply(4, "ActionUndone", 3, undo, true);
        var redo = history.compensation(true, JSON);
        assertThat(redo.path("shape").path("data").path("rotation").asDouble()).isEqualTo(45);
    }

    @Test
    void anotherEditorsRotationBlocksUndoOfMyFill() {
        var history = new BoardUndoHistory();
        history.apply(1, "ShapeCreated", 2, JSON.readTree(CREATE), true);
        history.apply(2, "ShapeFillChanged", 2, JSON.readTree(FILL), true);
        history.apply(3, "ShapeRotated", 2, JSON.readTree(ROTATE), false);

        assertThatThrownBy(() -> history.compensation(false, JSON))
                .isInstanceOf(BoardEventStore.ShapeConflictException.class)
                .hasMessage("Another editor changed this object");
    }
}
