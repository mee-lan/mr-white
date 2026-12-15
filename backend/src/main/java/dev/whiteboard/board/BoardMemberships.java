package dev.whiteboard.board;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class BoardMemberships {

    private final JdbcTemplate jdbc;
    private final NamedParameterJdbcTemplate named;

    BoardMemberships(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
        this.named = new NamedParameterJdbcTemplate(jdbc);
    }

    public Optional<Boolean> findMembership(UUID boardId, UUID accountId) {
        return jdbc.queryForList("""
                SELECT EXISTS (
                    SELECT 1 FROM whiteboard.board_memberships membership
                    WHERE membership.board_id = board.id AND membership.account_id = ?
                )
                FROM whiteboard.boards board WHERE board.id = ?
                """, Boolean.class, accountId, boardId).stream().findFirst();
    }

    public Map<UUID, String> currentMembers(UUID boardId, Set<UUID> accounts) {
        if (accounts.isEmpty()) {
            return Map.of();
        }
        return named.query("""
                SELECT account.id, account.username
                FROM whiteboard.board_memberships membership
                JOIN whiteboard.accounts account ON account.id = membership.account_id
                WHERE membership.board_id = :board AND membership.account_id IN (:accounts)
                """, Map.of("board", boardId, "accounts", accounts), rows -> {
                    var names = new HashMap<UUID, String>();
                    while (rows.next()) {
                        names.put(rows.getObject("id", UUID.class), rows.getString("username"));
                    }
                    return names;
                });
    }
}
