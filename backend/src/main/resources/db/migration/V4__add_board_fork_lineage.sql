ALTER TABLE whiteboard.boards
    ADD COLUMN parent_board_id UUID REFERENCES whiteboard.boards (id),
    ADD COLUMN forked_at_sequence BIGINT,
    ADD CONSTRAINT valid_fork_lineage CHECK (
        (parent_board_id IS NULL AND forked_at_sequence IS NULL)
        OR (parent_board_id IS NOT NULL AND forked_at_sequence IS NOT NULL AND forked_at_sequence >= 0)
    );
