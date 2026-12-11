ALTER TABLE whiteboard.boards ADD COLUMN name TEXT
    CHECK (name IS NULL OR char_length(btrim(name)) BETWEEN 1 AND 80);

ALTER TABLE whiteboard.board_memberships DROP CONSTRAINT board_memberships_role_check,
    ADD CONSTRAINT board_memberships_role_check CHECK (role IN ('OWNER', 'EDITOR', 'VIEWER'));
CREATE UNIQUE INDEX one_owner_per_board ON whiteboard.board_memberships (board_id) WHERE role = 'OWNER';
CREATE INDEX memberships_by_account ON whiteboard.board_memberships (account_id, board_id);

UPDATE whiteboard.boards SET name = 'Workshop board' WHERE id = '11111111-1111-4111-8111-111111111111';
INSERT INTO whiteboard.board_memberships (board_id, account_id, role)
SELECT board.id, account.id, 'OWNER'
FROM whiteboard.boards board CROSS JOIN whiteboard.accounts account
WHERE board.id = '11111111-1111-4111-8111-111111111111' AND account.username = 'maya'
ON CONFLICT (board_id, account_id) DO UPDATE SET role = EXCLUDED.role;

CREATE TABLE whiteboard.board_invitations (
    id UUID PRIMARY KEY,
    board_id UUID NOT NULL REFERENCES whiteboard.boards (id),
    target_account_id UUID REFERENCES whiteboard.accounts (id),
    link_digest BYTEA UNIQUE,
    role TEXT NOT NULL CHECK (role IN ('EDITOR', 'VIEWER')),
    expires_at TIMESTAMPTZ NOT NULL,
    accepted_by UUID REFERENCES whiteboard.accounts (id),
    revoked_at TIMESTAMPTZ,
    CHECK ((target_account_id IS NULL) <> (link_digest IS NULL)),
    CHECK (accepted_by IS NULL OR target_account_id IS NULL OR accepted_by = target_account_id),
    CHECK (accepted_by IS NULL OR revoked_at IS NULL)
);
CREATE INDEX board_invitations_by_board ON whiteboard.board_invitations (board_id);
CREATE INDEX board_invitations_by_target ON whiteboard.board_invitations (target_account_id);
