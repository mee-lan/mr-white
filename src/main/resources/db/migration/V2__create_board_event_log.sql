CREATE TABLE whiteboard.boards (
    id UUID PRIMARY KEY,
    last_sequence BIGINT NOT NULL DEFAULT 0 CHECK (last_sequence >= 0)
);

CREATE TABLE whiteboard.board_events (
    board_id UUID NOT NULL REFERENCES whiteboard.boards (id),
    sequence BIGINT NOT NULL CHECK (sequence > 0),
    event_type TEXT NOT NULL,
    payload JSONB NOT NULL,
    PRIMARY KEY (board_id, sequence)
);
