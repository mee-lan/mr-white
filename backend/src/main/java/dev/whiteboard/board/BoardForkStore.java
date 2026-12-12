package dev.whiteboard.board;

import java.util.Optional;
import java.util.UUID;

import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
class BoardForkStore {

    private final JdbcTemplate jdbc;

    BoardForkStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional
    public Optional<UUID> fork(UUID parentId, long atSequence, String username) {
        if (!BoardLock.acquire(jdbc, parentId)) {
            throw new EmptyResultDataAccessException(1);
        }
        // Keep the permission and cutoff check inside the transaction that creates the child.
        ForkAttempt attempt = jdbc.queryForObject("""
                WITH source AS (
                    SELECT board.id, board.last_sequence, COALESCE(membership.role IN ('OWNER', 'EDITOR'), false) AS editor
                    FROM whiteboard.boards board
                    LEFT JOIN whiteboard.board_memberships membership
                        ON membership.board_id = board.id AND membership.account_id = (SELECT id FROM whiteboard.accounts WHERE username = ?)
                    WHERE board.id = ?
                ), created AS (
                    INSERT INTO whiteboard.boards (id, last_sequence, parent_board_id, forked_at_sequence)
                    SELECT ?, ?, source.id, ? FROM source WHERE source.editor AND ? <= source.last_sequence
                    RETURNING id
                )
                SELECT source.editor, created.id AS fork_id FROM source LEFT JOIN created ON true
                """, (row, index) -> new ForkAttempt(row.getBoolean("editor"), row.getObject("fork_id", UUID.class)),
                username, parentId, UUID.randomUUID(), atSequence, atSequence, atSequence);

        if (!attempt.editor()) {
            return Optional.empty();
        }
        UUID forkId = attempt.forkId();
        if (forkId == null) {
            throw new EmptyResultDataAccessException(1);
        }

        // Preserve sequence numbers so the fork can replay its own history from zero.
        jdbc.update("""
                INSERT INTO whiteboard.board_events (board_id, sequence, event_type, payload, schema_version)
                SELECT ?, sequence, event_type, payload, schema_version
                FROM whiteboard.board_events
                WHERE board_id = ? AND sequence <= ?
                """, forkId, parentId, atSequence);
        jdbc.update("""
                INSERT INTO whiteboard.board_memberships (board_id, account_id, role)
                SELECT ?, id, 'OWNER' FROM whiteboard.accounts WHERE username = ?
                """, forkId, username);
        return Optional.of(forkId);
    }

    private record ForkAttempt(boolean editor, UUID forkId) {
    }
}
