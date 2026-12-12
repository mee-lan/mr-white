ALTER TABLE whiteboard.board_events
    ADD COLUMN schema_version INTEGER NOT NULL DEFAULT 1 CHECK (schema_version > 0),
    ADD COLUMN actor_account_id UUID REFERENCES whiteboard.accounts (id),
    ADD COLUMN recorded_at TIMESTAMPTZ;

CREATE UNIQUE INDEX shape_creation_identity
    ON whiteboard.board_events (board_id, (payload->>'id'))
    WHERE event_type = 'ShapeCreated';

-- NULL marks a v1 snapshot. It lacks creation sequences and cannot restore stable object IDs.
ALTER TABLE whiteboard.board_snapshots ADD COLUMN drawing JSONB
    CHECK (drawing IS NULL OR jsonb_typeof(drawing) = 'array');
