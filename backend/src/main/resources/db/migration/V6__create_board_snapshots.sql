CREATE TABLE whiteboard.board_snapshots (
    board_id UUID NOT NULL REFERENCES whiteboard.boards (id),
    sequence BIGINT NOT NULL CHECK (sequence > 0),
    strokes JSONB NOT NULL CHECK (jsonb_typeof(strokes) = 'array'),
    PRIMARY KEY (board_id, sequence)
);
