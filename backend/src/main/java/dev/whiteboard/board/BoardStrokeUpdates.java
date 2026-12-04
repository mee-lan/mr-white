package dev.whiteboard.board;

import java.io.IOException;
import java.time.Duration;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Component
class BoardStrokeUpdates {

    private final ConcurrentHashMap<UUID, Set<SseEmitter>> subscribers = new ConcurrentHashMap<>();
    private final JsonMapper json;

    BoardStrokeUpdates(JsonMapper json) {
        this.json = json;
    }

    SseEmitter subscribe(UUID boardId) throws IOException {
        SseEmitter subscriber = new SseEmitter(Duration.ofMinutes(5).toMillis());
        subscriber.onCompletion(() -> remove(boardId, subscriber));
        subscriber.onTimeout(() -> remove(boardId, subscriber));
        subscriber.onError(error -> remove(boardId, subscriber));
        subscribers.compute(boardId, (id, boardSubscribers) -> {
            if (boardSubscribers == null) {
                boardSubscribers = ConcurrentHashMap.newKeySet();
            }
            boardSubscribers.add(subscriber);
            return boardSubscribers;
        });

        // Send an initial event so the client knows the subscription is active.
        try {
            subscriber.send(SseEmitter.event().name("ready").data("connected"));
        } catch (IOException | IllegalStateException exception) {
            remove(boardId, subscriber);
            throw exception;
        }
        return subscriber;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    void publishCommittedStroke(StrokeAdded event) {
        Set<SseEmitter> boardSubscribers = subscribers.get(event.boardId());
        if (boardSubscribers == null) {
            return;
        }

        JsonNode stroke = json.readTree(event.payload());
        for (SseEmitter subscriber : boardSubscribers) {
            try {
                subscriber.send(SseEmitter.event().id(Long.toString(event.sequence()))
                        .name("StrokeAdded").data(stroke, MediaType.APPLICATION_JSON));
            } catch (IOException | IllegalStateException exception) {
                remove(event.boardId(), subscriber);
            }
        }
    }

    private void remove(UUID boardId, SseEmitter subscriber) {
        subscribers.computeIfPresent(boardId, (id, boardSubscribers) -> {
            boardSubscribers.remove(subscriber);
            return boardSubscribers.isEmpty() ? null : boardSubscribers;
        });
    }
}
