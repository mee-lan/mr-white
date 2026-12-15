package dev.whiteboard.presence;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import dev.whiteboard.presence.PresenceWebSocketConfiguration.Binding;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

final class PresencePeer {

    private static final long JOIN_TIMEOUT_NANOS = 5_000_000_000L;
    private static final long MIN_HEARTBEAT_NANOS = 1_000_000_000L;

    final Binding binding;
    final WebSocketSession session;
    final AtomicReference<CursorUpdate> pendingCursor = new AtomicReference<>();
    final AtomicReference<TextMessage> pendingSnapshot = new AtomicReference<>();
    final AtomicBoolean sending = new AtomicBoolean();
    final long joinDeadline = System.nanoTime() + JOIN_TIMEOUT_NANOS;
    volatile RedisPresenceLeases.Connection lease;
    private long nextHeartbeat = System.nanoTime();

    PresencePeer(Binding binding, WebSocketSession session) {
        this.binding = binding;
        this.session = session;
    }

    static UUID cursorId(UUID leaseId) {
        // The shared tab identifier cannot be presented as its private resume ID.
        return UUID.nameUUIDFromBytes(leaseId.toString().getBytes(StandardCharsets.UTF_8));
    }

    void queueCursor(CursorUpdate update) {
        pendingCursor.accumulateAndGet(update,
                (current, incoming) -> current == null || incoming.counter() > current.counter() ? incoming : current);
    }

    boolean heartbeatDue() {
        long now = System.nanoTime();
        if (now - nextHeartbeat < 0) {
            return false;
        }
        nextHeartbeat = now + MIN_HEARTBEAT_NANOS;
        return true;
    }

    synchronized void send(TextMessage frame) throws IOException {
        if (session.isOpen() && !binding.caller().isExpired()) {
            session.sendMessage(frame);
        }
    }

    void close(CloseStatus status) {
        try {
            session.close(status);
        } catch (IOException ignored) {
            // The transport is already failing. Lease expiry covers abandoned connections.
        }
    }

    record CursorUpdate(long counter, RedisPresenceLeases.Cursor position) {
    }
}
