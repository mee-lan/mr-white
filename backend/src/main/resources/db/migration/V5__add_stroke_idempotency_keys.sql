ALTER TABLE whiteboard.board_events
    ADD COLUMN request_username TEXT,
    ADD COLUMN request_key UUID,
    ADD CONSTRAINT board_event_request_key_scope CHECK ((request_key IS NULL) = (request_username IS NULL));

CREATE UNIQUE INDEX unique_board_event_request_key
    ON whiteboard.board_events (board_id, request_username, request_key)
    WHERE request_key IS NOT NULL;
