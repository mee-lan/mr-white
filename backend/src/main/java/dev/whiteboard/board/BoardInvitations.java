package dev.whiteboard.board;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
class BoardInvitations {

    private static final Pattern SHARE_CODE = Pattern.compile("[A-Za-z0-9_-]{43}");
    private final SecureRandom random = new SecureRandom();
    private final JdbcTemplate jdbc;
    private final BoardDirectory directory;

    BoardInvitations(JdbcTemplate jdbc, BoardDirectory directory) {
        this.jdbc = jdbc;
        this.directory = directory;
    }

    @Transactional
    public Created create(UUID boardId, UUID caller, String kind, String username, String role) {
        directory.lockForManagement(boardId, caller);
        String grant = BoardDirectory.invitedRole(role);
        UUID target = null;
        String code = null;
        Duration lifetime;
        if ("USERNAME".equals(kind) && username != null && !username.isBlank() && username.length() <= 128) {
            target = jdbc.queryForList("""
                    SELECT id FROM whiteboard.accounts WHERE username = ? AND password_hash IS NOT NULL
                    """, UUID.class, username.strip()).stream().findFirst()
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Account not found"));
            lifetime = Duration.ofDays(7);
        } else if ("LINK".equals(kind) && username == null) {
            byte[] secret = new byte[32];
            random.nextBytes(secret);
            code = Base64.getUrlEncoder().withoutPadding().encodeToString(secret);
            lifetime = Duration.ofDays(1);
        } else {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Provide a username or choose a share link");
        }

        UUID id = UUID.randomUUID();
        OffsetDateTime expiresAt = jdbc.queryForObject("""
                INSERT INTO whiteboard.board_invitations (id, board_id, target_account_id, link_digest, role, expires_at)
                VALUES (?, ?, ?, ?, ?, clock_timestamp() + make_interval(secs => ?))
                RETURNING expires_at
                """, OffsetDateTime.class, id, boardId, target, code == null ? null : digest(code), grant, lifetime.toSeconds());
        return new Created(id, code, expiresAt);
    }

    @Transactional
    public List<Outgoing> outgoing(UUID boardId, UUID caller) {
        directory.lockForManagement(boardId, caller);
        return jdbc.query("""
                SELECT invite.id, invite.role, account.username, invite.expires_at
                FROM whiteboard.board_invitations invite
                LEFT JOIN whiteboard.accounts account ON account.id = invite.target_account_id
                WHERE invite.board_id = ? AND invite.accepted_by IS NULL
                    AND invite.revoked_at IS NULL AND invite.expires_at > clock_timestamp()
                ORDER BY invite.expires_at, invite.id
                """, (row, index) -> new Outgoing(row.getObject("id", UUID.class), row.getString("role"),
                row.getString("username"), row.getObject("expires_at", OffsetDateTime.class)), boardId);
    }

    @Transactional
    public void revoke(UUID boardId, UUID caller, UUID invitationId) {
        directory.lockForManagement(boardId, caller);
        int changed = jdbc.update("""
                UPDATE whiteboard.board_invitations SET revoked_at = clock_timestamp()
                WHERE id = ? AND board_id = ? AND accepted_by IS NULL AND revoked_at IS NULL
                    AND expires_at > clock_timestamp()
                """, invitationId, boardId);
        if (changed == 0) {
            throw unavailable();
        }
    }

    List<Incoming> incoming(UUID account) {
        return jdbc.query("""
                SELECT invite.id, board.id AS board_id, %s AS board_name, invite.role, invite.expires_at
                FROM whiteboard.board_invitations invite
                JOIN whiteboard.boards board ON board.id = invite.board_id
                WHERE invite.target_account_id = ? AND invite.accepted_by IS NULL AND invite.revoked_at IS NULL
                    AND invite.expires_at > clock_timestamp()
                ORDER BY invite.expires_at, invite.id
                """.formatted(BoardDirectory.NAME_SQL), (row, index) -> new Incoming(
                row.getObject("id", UUID.class), row.getObject("board_id", UUID.class), row.getString("board_name"),
                row.getString("role"), row.getObject("expires_at", OffsetDateTime.class)), account);
    }

    @Transactional
    public UUID accept(UUID id, UUID account) {
        UUID boardId = jdbc.queryForList("""
                SELECT board_id FROM whiteboard.board_invitations WHERE id = ? AND target_account_id = ?
                """, UUID.class, id, account).stream().findFirst().orElseThrow(this::unavailable);
        return consume(boardId, id, account, false);
    }

    @Transactional
    public UUID redeem(String code, UUID account) {
        if (code == null || !SHARE_CODE.matcher(code).matches()) {
            throw unavailable();
        }
        Pending link = jdbc.query("""
                SELECT id, board_id FROM whiteboard.board_invitations WHERE link_digest = ?
                """, (row, index) -> new Pending(row.getObject("id", UUID.class), row.getObject("board_id", UUID.class)),
                digest(code)).stream().findFirst().orElseThrow(this::unavailable);
        return consume(link.boardId(), link.id(), account, true);
    }

    private UUID consume(UUID boardId, UUID id, UUID account, boolean link) {
        // Revocation, membership changes and redemption all take this lock before checking their preconditions.
        if (!BoardLock.acquire(jdbc, boardId)) {
            throw unavailable();
        }
        String role = jdbc.queryForList("""
                SELECT role FROM whiteboard.board_invitations
                WHERE id = ? AND accepted_by IS NULL AND revoked_at IS NULL AND expires_at > clock_timestamp()
                """, String.class, id).stream().findFirst().orElseThrow(this::unavailable);

        int joined = jdbc.update("""
                INSERT INTO whiteboard.board_memberships (board_id, account_id, role) VALUES (?, ?, ?)
                ON CONFLICT (board_id, account_id) DO NOTHING
                """, boardId, account, role);
        if (joined == 1 || !link) {
            jdbc.update("UPDATE whiteboard.board_invitations SET accepted_by = ? WHERE id = ?", account, id);
        }
        return boardId;
    }

    private ResponseStatusException unavailable() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "This invitation is unavailable");
    }

    private byte[] digest(String code) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(code.getBytes(StandardCharsets.US_ASCII));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 unavailable", exception);
        }
    }

    private record Pending(UUID id, UUID boardId) {
    }

    record Created(UUID invitationId, String code, OffsetDateTime expiresAt) {
        @Override
        public String toString() {
            return "Created[invitationId=" + invitationId + ", expiresAt=" + expiresAt + "]";
        }
    }

    record Outgoing(UUID invitationId, String role, String username, OffsetDateTime expiresAt) {
    }

    record Incoming(UUID invitationId, UUID boardId, String boardName, String role, OffsetDateTime expiresAt) {
    }
}
