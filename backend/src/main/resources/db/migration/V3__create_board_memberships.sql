CREATE TABLE whiteboard.board_memberships (
    board_id UUID NOT NULL REFERENCES whiteboard.boards (id),
    username TEXT NOT NULL,
    role TEXT NOT NULL CHECK (role IN ('EDITOR', 'VIEWER')),
    PRIMARY KEY (board_id, username)
);
