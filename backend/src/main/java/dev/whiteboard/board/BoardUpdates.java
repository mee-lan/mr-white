package dev.whiteboard.board;

import java.io.IOException;
import java.time.Duration;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;

import dev.whiteboard.operations.OperationalMetrics;
import org.springframework.http.MediaType;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Component
class BoardUpdates {

    private final ConcurrentHashMap<UUID, Set<Subscription>> subscribers = new ConcurrentHashMap<>();
    private final JsonMapper json;
    private final OperationalMetrics metrics;

    BoardUpdates(JsonMapper json, OperationalMetrics metrics) {
        this.metrics = metrics;
        metrics.connections("sse", subscribers, state -> state.values().stream().mapToInt(Set::size).sum());
        this.json = json;
    }

    SseEmitter subscribe(UUID boardId, BooleanSupplier allowed) throws IOException {
        SseEmitter emitter = new SseEmitter(Duration.ofMinutes(5).toMillis());
        var subscriber = new Subscription(emitter, allowed);
        emitter.onCompletion(() -> remove(boardId, subscriber));
        emitter.onTimeout(() -> remove(boardId, subscriber));
        emitter.onError(error -> remove(boardId, subscriber));
        subscribers.compute(boardId, (id, boardSubscribers) -> {
            if (boardSubscribers == null) {
                boardSubscribers = ConcurrentHashMap.newKeySet();
            }
            boardSubscribers.add(subscriber);
            return boardSubscribers;
        });

        // Send an initial event so the client knows the subscription is active.
        try {
            emitter.send(SseEmitter.event().name("ready").data("connected"));
        } catch (IOException | IllegalStateException exception) {
            remove(boardId, subscriber);
            throw exception;
        }
        return emitter;
    }

    void publishCommittedEvent(BoardEvent event) {
        Set<Subscription> boardSubscribers = subscribers.get(event.boardId());
        if (boardSubscribers == null) {
            return;
        }

        JsonNode payload = json.readTree(event.payload());
        for (Subscription subscriber : boardSubscribers) {
            sendIfAuthorized(event.boardId(), subscriber, SseEmitter.event().id(Long.toString(event.sequence()))
                    .name(event.type()).data(payload, MediaType.APPLICATION_JSON));
        }
    }

    @Scheduled(fixedDelayString = "PT10S", initialDelayString = "PT10S")
    void checkIdleSubscriptions() {
        subscribers.forEach((board, connections) -> connections.forEach(connection -> authorized(board, connection)));
    }

    private void sendIfAuthorized(UUID boardId, Subscription subscriber, SseEmitter.SseEventBuilder frame) {
        if (!authorized(boardId, subscriber)) {
            return;
        }
        long started = System.nanoTime();
        boolean success = false;
        try {
            subscriber.emitter().send(frame);
            success = true;
        } catch (IOException | IllegalStateException exception) {
            close(boardId, subscriber);
        } finally {
            metrics.finished(OperationalMetrics.Operation.SSE_SEND, started, success);
        }
    }

    private boolean authorized(UUID boardId, Subscription subscriber) {
        try {
            if (subscriber.allowed().getAsBoolean()) {
                return true;
            }
        } catch (RuntimeException exception) {
            // Fail closed when authorization cannot be checked.
        }
        close(boardId, subscriber);
        return false;
    }

    private void close(UUID boardId, Subscription subscriber) {
        remove(boardId, subscriber);
        subscriber.emitter().complete();
    }

    private void remove(UUID boardId, Subscription subscriber) {
        subscribers.computeIfPresent(boardId, (id, boardSubscribers) -> {
            boardSubscribers.remove(subscriber);
            return boardSubscribers.isEmpty() ? null : boardSubscribers;
        });
    }

    private record Subscription(SseEmitter emitter, BooleanSupplier allowed) {
    }
}
