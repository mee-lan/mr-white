CREATE TABLE whiteboard.accounts (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    username TEXT NOT NULL UNIQUE,
    password_hash TEXT
);

-- A NULL password reserves an old identity without granting login.
INSERT INTO whiteboard.accounts (username)
SELECT username FROM whiteboard.board_memberships
UNION SELECT request_username FROM whiteboard.board_events WHERE request_username IS NOT NULL
UNION SELECT 'maya'
UNION SELECT 'lee';

ALTER TABLE whiteboard.board_memberships ADD COLUMN account_id UUID REFERENCES whiteboard.accounts (id);
UPDATE whiteboard.board_memberships membership SET account_id = account.id
FROM whiteboard.accounts account WHERE membership.username = account.username;
ALTER TABLE whiteboard.board_memberships DROP COLUMN username,
    ALTER COLUMN account_id SET NOT NULL, ADD PRIMARY KEY (board_id, account_id);

ALTER TABLE whiteboard.board_events ADD COLUMN request_account_id UUID REFERENCES whiteboard.accounts (id);
UPDATE whiteboard.board_events event SET request_account_id = account.id
FROM whiteboard.accounts account WHERE event.request_username = account.username;
ALTER TABLE whiteboard.board_events DROP COLUMN request_username,
    ADD CONSTRAINT board_event_request_account_scope CHECK ((request_key IS NULL) = (request_account_id IS NULL));
CREATE UNIQUE INDEX unique_board_event_account_request_key
    ON whiteboard.board_events (board_id, request_account_id, request_key) WHERE request_key IS NOT NULL;

CREATE TABLE whiteboard.account_sessions (
    id UUID PRIMARY KEY,
    account_id UUID NOT NULL REFERENCES whiteboard.accounts (id),
    expires_at TIMESTAMPTZ NOT NULL,
    revoked_at TIMESTAMPTZ
);

CREATE TABLE whiteboard.refresh_tokens (
    digest BYTEA PRIMARY KEY,
    session_id UUID NOT NULL REFERENCES whiteboard.account_sessions (id) ON DELETE CASCADE,
    used_at TIMESTAMPTZ
);
CREATE INDEX refresh_tokens_by_session ON whiteboard.refresh_tokens (session_id);
