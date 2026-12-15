package dev.whiteboard.presence;

import java.io.IOException;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import dev.whiteboard.operations.OperationalMetrics;
import dev.whiteboard.board.BoardMemberships;
import dev.whiteboard.presence.PresenceWebSocketConfiguration.Binding;
import jakarta.websocket.Session;
import org.apache.tomcat.websocket.Constants;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataAccessException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.adapter.NativeWebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static dev.whiteboard.presence.PresenceFanout.DENIED;
import static dev.whiteboard.presence.PresenceFanout.UNAVAILABLE;
import static dev.whiteboard.presence.PresenceWebSocketConfiguration.BINDING_ATTRIBUTE;
import static dev.whiteboard.presence.RedisPresenceLeases.Status.APPLIED;
import static dev.whiteboard.presence.RedisPresenceLeases.Status.LIMIT_REACHED;

@Component
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@Profile("redis")
final class PresenceWebSocket extends TextWebSocketHandler {

    private final BoardMemberships memberships;
    private final RedisPresenceLeases leases;
    private final PresenceFanout fanout;
    private final JsonMapper json;
    private final Map<String, PresencePeer> peers = new ConcurrentHashMap<>();

    PresenceWebSocket(BoardMemberships memberships, RedisPresenceLeases leases, PresenceFanout fanout, JsonMapper json, OperationalMetrics metrics) {
        metrics.connections("presence", peers, Map::size);
        this.memberships = memberships;
        this.leases = leases;
        this.fanout = fanout;
        this.json = json;
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        session.setTextMessageSizeLimit(1024);
        if (session instanceof NativeWebSocketSession nativeSession) {
            Session transport = nativeSession.getNativeSession(Session.class);
            if (transport != null) {
                transport.getUserProperties().put(Constants.BLOCKING_SEND_TIMEOUT_PROPERTY, 2_000L);
            }
        }
        var binding = (Binding) session.getAttributes().get(BINDING_ATTRIBUTE);
        peers.put(session.getId(), new PresencePeer(binding, session));
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) throws IOException {
        PresencePeer peer = peers.get(session.getId());
        if (peer == null || !session.isOpen()) {
            return;
        }
        try {
            JsonNode payload = json.readTree(message.getPayload());
            if (payload == null || !payload.isObject() || !payload.path("type").isTextual()) {
                throw new IllegalArgumentException("Expected a presence message");
            }
            String type = payload.path("type").asText();
            if ("cursor".equals(type)) {
                queueCursor(peer, payload);
                return;
            }
            if ("heartbeat".equals(type) && peer.lease != null && !peer.heartbeatDue()) {
                return;
            }
            if (!checkAccess(peer)) {
                return;
            }
            switch (type) {
                case "join" -> join(peer, payload.get("leaseId"));
                case "heartbeat" -> heartbeat(peer);
                case "leave" -> leave(peer);
                default -> session.close(CloseStatus.POLICY_VIOLATION.withReason("Unknown presence message"));
            }
        } catch (JacksonException | IllegalArgumentException exception) {
            session.close(CloseStatus.BAD_DATA.withReason("Invalid presence message"));
        } catch (DataAccessException exception) {
            session.close(UNAVAILABLE);
        }
    }

    private void queueCursor(PresencePeer peer, JsonNode payload) {
        if (peer.lease == null || peer.binding.caller().isExpired()) {
            peer.close(DENIED);
            return;
        }
        JsonNode counter = payload.path("counter");
        JsonNode position = payload.path("position");
        if (!counter.isIntegralNumber() || !counter.canConvertToLong()
                || counter.asLong() < 1 || counter.asLong() > 9_007_199_254_740_991L
                || !(position.isNull() || (position.path("x").isNumber() && position.path("y").isNumber()))) {
            throw new IllegalArgumentException("Expected a cursor counter and position");
        }
        var cursor = position.isNull() ? null
                : new RedisPresenceLeases.Cursor(position.path("x").asDouble(), position.path("y").asDouble());
        peer.queueCursor(new PresencePeer.CursorUpdate(counter.asLong(), cursor));
    }

    private void join(PresencePeer peer, JsonNode requestedLease) throws IOException {
        if (peer.lease != null) {
            peer.session.close(CloseStatus.POLICY_VIOLATION.withReason("Already joined"));
            return;
        }
        UUID board = peer.binding.boardId();
        var owner = peer.binding.owner();
        var result = requestedLease == null ? leases.join(board, owner)
                : leases.resume(board, owner, parseLease(requestedLease));
        if (result.status() != APPLIED) {
            String code = result.status() == LIMIT_REACHED ? "capacity" : "lease-unavailable";
            send(peer, Map.of("type", "error", "code", code));
            peer.session.close(CloseStatus.POLICY_VIOLATION.withReason(code));
            return;
        }
        peer.lease = result.connection();
        send(peer, Map.of("type", "joined", "leaseId", peer.lease.leaseId(),
                "cursorId", PresencePeer.cursorId(peer.lease.leaseId())));
        fanout.joined(peer);
    }

    private UUID parseLease(JsonNode node) {
        if (!node.isTextual()) {
            throw new IllegalArgumentException("Expected a lease UUID");
        }
        return UUID.fromString(node.asText());
    }

    private void heartbeat(PresencePeer peer) throws IOException {
        if (peer.lease == null || leases.heartbeat(peer.binding.boardId(), peer.binding.owner(), peer.lease) != APPLIED) {
            peer.session.close(DENIED);
            return;
        }
        send(peer, Map.of("type", "heartbeat"));
    }

    private void leave(PresencePeer peer) throws IOException {
        boolean removed = peer.lease != null && leases.leave(peer.binding.boardId(), peer.binding.owner(), peer.lease) == APPLIED;
        peer.session.close(CloseStatus.NORMAL);
        if (removed) {
            fanout.changed(peer.binding.boardId());
        }
    }

    private boolean checkAccess(PresencePeer peer) throws IOException {
        if (peer.binding.caller().isExpired()) {
            peer.session.close(DENIED);
            return false;
        }
        if (!memberships.findMembership(peer.binding.boardId(), peer.binding.caller().accountId()).orElse(false)) {
            removeRevokedLease(peer);
            peer.session.close(DENIED);
            return false;
        }
        if (peer.lease == null && System.nanoTime() - peer.joinDeadline >= 0) {
            peer.session.close(CloseStatus.POLICY_VIOLATION.withReason("Join timeout"));
            return false;
        }
        return true;
    }

    private void removeRevokedLease(PresencePeer peer) {
        var lease = peer.lease;
        if (lease != null) {
            try {
                if (leases.leave(peer.binding.boardId(), peer.binding.owner(), lease) == APPLIED) {
                    fanout.changed(peer.binding.boardId());
                }
            } catch (DataAccessException ignored) {
                // The lease expires if Redis cannot be reached.
            }
        }
    }

    private void send(PresencePeer peer, Map<String, ?> payload) throws IOException {
        peer.send(new TextMessage(json.writeValueAsString(payload)));
    }

    @Scheduled(fixedDelayString = "PT5S", initialDelayString = "PT5S", scheduler = "presenceClock")
    void checkIdleConnections() {
        for (PresencePeer peer : peers.values()) {
            if (peer.lease != null) {
                // Joined sockets are checked with the other participants in each board snapshot.
                continue;
            }
            try {
                checkAccess(peer);
            } catch (DataAccessException exception) {
                try {
                    peer.session.close(UNAVAILABLE);
                } catch (IOException ignored) {
                    peers.remove(peer.session.getId(), peer);
                }
            } catch (IOException exception) {
                peers.remove(peer.session.getId(), peer);
            }
        }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        // A transport close leaves the lease available for reconnect. An explicit leave removes it.
        var peer = peers.remove(session.getId());
        if (peer != null) {
            fanout.disconnected(peer);
        }
    }
}
