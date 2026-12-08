CREATE INDEX board_clear_sequences
    ON whiteboard.board_events (board_id, sequence)
    WHERE event_type = 'BoardCleared';
