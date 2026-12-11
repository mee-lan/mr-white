package dev.whiteboard.board;

import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
class BoardDirectory {

    static final String NAME_SQL = "COALESCE(board.name, 'Board ' || LEFT(board.id::text, 8))";
    private final JdbcTemplate jdbc;

    BoardDirectory(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    List<Summary> list(UUID account) {
        return jdbc.query("""
                SELECT board.id, %s AS name, membership.role
                FROM whiteboard.board_memberships membership
                JOIN whiteboard.boards board ON board.id = membership.board_id
                WHERE membership.account_id = ? ORDER BY name, board.id
                """.formatted(NAME_SQL), (row, index) -> new Summary(
                row.getObject("id", UUID.class), row.getString("name"), row.getString("role")), account);
    }

    @Transactional
    public Summary create(UUID owner, String requestedName) {
        String name = requestedName == null ? "" : requestedName.strip();
        if (name.isEmpty() || name.codePointCount(0, name.length()) > 80 || name.codePoints().anyMatch(Character::isISOControl)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Enter a board name up to 80 characters");
        }
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO whiteboard.boards (id, name) VALUES (?, ?)", id, name);
        jdbc.update("INSERT INTO whiteboard.board_memberships (board_id, account_id, role) VALUES (?, ?, 'OWNER')",
                id, owner);
        return new Summary(id, name, "OWNER");
    }

    @Transactional
    public List<Member> members(UUID boardId, UUID caller) {
        lockForManagement(boardId, caller);
        return jdbc.query("""
                SELECT account.id, account.username, membership.role
                FROM whiteboard.board_memberships membership
                JOIN whiteboard.accounts account ON account.id = membership.account_id
                WHERE membership.board_id = ? ORDER BY account.username
                """, (row, index) -> new Member(row.getObject("id", UUID.class),
                row.getString("username"), row.getString("role")), boardId);
    }

    @Transactional
    public void editMember(UUID boardId, UUID caller, UUID member, String role) {
        lockForManagement(boardId, caller);
        checkCanChangeMember(caller, member);
        int changed = jdbc.update("""
                UPDATE whiteboard.board_memberships SET role = ?
                WHERE board_id = ? AND account_id = ? AND role <> 'OWNER'
                """, invitedRole(role), boardId, member);
        requireMember(changed);
    }

    @Transactional
    public void removeMember(UUID boardId, UUID caller, UUID member) {
        lockForManagement(boardId, caller);
        checkCanChangeMember(caller, member);
        int deleted = jdbc.update("""
                DELETE FROM whiteboard.board_memberships WHERE board_id = ? AND account_id = ? AND role <> 'OWNER'
                """, boardId, member);
        requireMember(deleted);
        jdbc.update("""
                UPDATE whiteboard.board_invitations SET revoked_at = clock_timestamp()
                WHERE board_id = ? AND target_account_id = ? AND accepted_by IS NULL AND revoked_at IS NULL
                """, boardId, member);
    }

    void lockForManagement(UUID boardId, UUID caller) {
        if (!BoardLock.acquire(jdbc, boardId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Board not found");
        }
        if (!Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM whiteboard.board_memberships
                WHERE board_id = ? AND account_id = ? AND role = 'OWNER')
                """, Boolean.class, boardId, caller))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Board owner required");
        }
    }

    static String invitedRole(String role) {
        if ("EDITOR".equals(role) || "VIEWER".equals(role)) {
            return role;
        }
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Role must be EDITOR or VIEWER");
    }

    private void checkCanChangeMember(UUID owner, UUID member) {
        if (owner.equals(member)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The board owner must keep ownership");
        }
    }

    private void requireMember(int count) {
        if (count == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Member not found");
        }
    }

    record Summary(UUID boardId, String name, String role) {
    }

    record Member(UUID accountId, String username, String role) {
    }
}
