package dev.whiteboard.board;

import java.util.Optional;

import dev.whiteboard.operations.OperationalMetrics;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
class CommittedBoardEvents {

    private final OperationalMetrics metrics;
    private final BoardUpdates updates;
    private final Optional<RedisBoardNotices> redis;

    CommittedBoardEvents(BoardUpdates updates, Optional<RedisBoardNotices> redis, OperationalMetrics metrics) {
        this.metrics = metrics;
        this.updates = updates;
        this.redis = redis;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    void deliver(BoardEvent event) {
        metrics.committed();
        if (redis.isPresent()) {
            // The originating instance receives its own publication through the subscriber.
            redis.get().publish(event);
        } else {
            updates.publishCommittedEvent(event);
        }
    }
}
