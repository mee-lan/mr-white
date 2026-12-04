package dev.whiteboard.board;

import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

@Component
@Profile("snapshot")
class BoardSnapshotCommand implements ApplicationRunner {

    private static final Logger logger = LoggerFactory.getLogger(BoardSnapshotCommand.class);

    private final BoardSnapshotStore snapshots;
    private final UUID boardId;
    private final long cutoff;
    private final long interval;

    BoardSnapshotCommand(BoardSnapshotStore snapshots, @Value("${whiteboard.snapshot.board-id}") UUID boardId,
            @Value("${whiteboard.snapshot.cutoff}") long cutoff,
            @Value("${whiteboard.snapshot.interval}") long interval) {
        this.snapshots = snapshots;
        this.boardId = boardId;
        this.cutoff = cutoff;
        this.interval = interval;
    }

    @Override
    public void run(ApplicationArguments arguments) {
        snapshots.generate(boardId, cutoff, interval);
        logger.info("Snapshot at sequence {} is available for board {}", cutoff, boardId);
    }
}
