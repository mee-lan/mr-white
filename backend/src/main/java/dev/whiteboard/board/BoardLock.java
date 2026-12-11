package dev.whiteboard.board;

import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;

final class BoardLock {

    private BoardLock() {
    }

    static boolean acquire(JdbcTemplate jdbc, UUID boardId) {
        return !jdbc.queryForList("SELECT id FROM whiteboard.boards WHERE id = ? FOR UPDATE", UUID.class, boardId)
                .isEmpty();
    }
}
