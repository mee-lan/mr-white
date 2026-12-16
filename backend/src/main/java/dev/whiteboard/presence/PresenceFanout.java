package dev.whiteboard.presence;

import java.io.IOException;
import java.net.SocketTimeoutException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import dev.whiteboard.operations.OperationalMetrics;
import dev.whiteboard.board.BoardMemberships;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Profile;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.dao.DataAccessException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import tools.jackson.databind.json.JsonMapper;

import static dev.whiteboard.presence.RedisPresenceLeases.Status.APPLIED;

@Component
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@Profile("redis")
final class PresenceFanout {

    private static final Logger LOG = LoggerFactory.getLogger(PresenceFanout.class);
    private static final long RECONCILE_NANOS = 5_000_000_000L;
    static final CloseStatus DENIED = CloseStatus.POLICY_VIOLATION.withReason("Presence access ended");
    static final CloseStatus UNAVAILABLE = CloseStatus.SERVER_ERROR.withReason("Presence unavailable");

    private final Map<UUID, BoardDelivery> boards = new ConcurrentHashMap<>();
    private final RedisPresenceLeases leases;
    private final BoardMemberships memberships;
    private final RedisPresenceNotices notices;
    private final JsonMapper json;
    private final Executor senders;
    private final OperationalMetrics metrics;

    PresenceFanout(RedisPresenceLeases leases, BoardMemberships memberships, RedisPresenceNotices notices,
            JsonMapper json, @Qualifier("presenceSenders") Executor senders, OperationalMetrics metrics) {
        this.metrics = metrics;
        this.leases = leases;
        this.memberships = memberships;
        this.notices = notices;
        this.json = json;
        this.senders = senders;
    }

    void joined(PresencePeer peer) {
        UUID boardId = peer.binding.boardId();
        boards.compute(boardId, (id, current) -> {
            var board = current == null ? new BoardDelivery() : current;
            board.peers.put(peer.session.getId(), peer);
            return board;
        });
        if (!peer.session.isOpen()) {
            disconnected(peer);
        }
        changed(boardId);
    }

    void disconnected(PresencePeer peer) {
        boards.computeIfPresent(peer.binding.boardId(), (id, board) -> {
            board.peers.remove(peer.session.getId());
            return board.peers.isEmpty() ? null : board;
        });
    }

    void changed(UUID boardId) {
        invalidate(boardId);
        notices.publish(boardId);
    }

    void invalidate(UUID boardId) {
        var board = boards.get(boardId);
        if (board != null) {
            board.dirty.set(true);
        }
    }

    @Scheduled(fixedDelayString = "PT0.05S", scheduler = "presenceClock")
    void flush() {
        boards.forEach(this::flushBoard);
    }

    private void flushBoard(UUID boardId, BoardDelivery board) {
        long now = System.nanoTime();
        if (now - board.nextSend < 0) {
            return;
        }
        boolean reconcile = now - board.nextReconcile >= 0;
        boolean expireCursors = board.nextCursorExpiry != null && now - board.nextCursorExpiry >= 0;
        boolean dirty = board.dirty.getAndSet(false);
        if (!reconcile && !expireCursors && !dirty
                && board.peers.values().stream().noneMatch(peer -> peer.pendingCursor.get() != null)) {
            return;
        }
        var peers = List.copyOf(board.peers.values());
        long started = System.nanoTime();
        boolean success = false;
        try {
            var snapshot = leases.snapshot(boardId);
            var accounts = new HashSet<UUID>();
            snapshot.leases().forEach(lease -> accounts.add(lease.accountId()));
            peers.forEach(peer -> accounts.add(peer.binding.caller().accountId()));
            var names = memberships.currentMembers(boardId, accounts);
            var valid = authorizedPeers(boardId, peers, snapshot, names);
            boolean updated = false;
            for (PresencePeer peer : valid) {
                updated |= applyCursor(boardId, peer);
            }
            if (updated) {
                notices.publish(boardId);
                snapshot = leases.snapshot(boardId);
            }
            board.nextSend = now + 1_000_000_000L / snapshot.cursorHz();
            // Quiet cursors disappear near their own deadline, even between periodic reconciliations.
            board.nextCursorExpiry = snapshot.cursorExpiryInMillis() > 0
                    ? System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(snapshot.cursorExpiryInMillis()) : null;
            if (reconcile) {
                board.nextReconcile = now + RECONCILE_NANOS;
            }
            if (reconcile || expireCursors || dirty || updated) {
                var frame = new TextMessage(json.writeValueAsString(roster(snapshot, names)));
                var generations = generations(snapshot);
                for (PresencePeer peer : valid) {
                    if (ownsLease(peer, generations)) {
                        peer.pendingSnapshot.set(frame);
                        scheduleSend(peer);
                    }
                }
            }
            success = true;
        } catch (DataAccessException exception) {
            metrics.failure(OperationalMetrics.Operation.PRESENCE_STATE);
            peers.forEach(peer -> peer.close(UNAVAILABLE));
        } finally {
            metrics.finished(OperationalMetrics.Operation.PRESENCE_STATE, started, success);
        }
    }

    private List<PresencePeer> authorizedPeers(UUID boardId, List<PresencePeer> peers,
            RedisPresenceLeases.Snapshot snapshot, Map<UUID, String> names) {
        var generations = generations(snapshot);
        var valid = new ArrayList<PresencePeer>();
        for (PresencePeer peer : peers) {
            if (!names.containsKey(peer.binding.caller().accountId())) {
                if (leases.leave(boardId, peer.binding.owner(), peer.lease) == APPLIED) {
                    // Redis peers will also rebuild their roster after observing the membership change.
                    notices.publish(boardId);
                }
                peer.close(DENIED);
            } else if (peer.binding.caller().isExpired() || !ownsLease(peer, generations)) {
                peer.close(DENIED);
            } else if (peer.session.isOpen()) {
                valid.add(peer);
            }
        }
        return valid;
    }

    private boolean applyCursor(UUID boardId, PresencePeer peer) {
        var cursor = peer.pendingCursor.getAndSet(null);
        if (cursor == null || !peer.session.isOpen() || peer.binding.caller().isExpired()) {
            return false;
        }
        var result = leases.updateCursor(boardId, peer.binding.owner(), peer.lease, cursor.counter(), cursor.position());
        switch (result) {
            case APPLIED -> { return true; }
            case RATE_LIMITED -> peer.queueCursor(cursor);
            case STALE_CURSOR -> { }
            default -> peer.close(DENIED);
        }
        return false;
    }

    private Map<UUID, Long> generations(RedisPresenceLeases.Snapshot snapshot) {
        var result = new HashMap<UUID, Long>();
        snapshot.leases().forEach(lease -> result.put(lease.leaseId(), lease.generation()));
        return result;
    }

    private boolean ownsLease(PresencePeer peer, Map<UUID, Long> generations) {
        return Long.valueOf(peer.lease.generation()).equals(generations.get(peer.lease.leaseId()));
    }

    private SnapshotFrame roster(RedisPresenceLeases.Snapshot snapshot, Map<UUID, String> names) {
        var roster = new TreeMap<UUID, List<Tab>>();
        for (var lease : snapshot.leases()) {
            if (names.containsKey(lease.accountId())) {
                roster.computeIfAbsent(lease.accountId(), ignored -> new ArrayList<>())
                        .add(new Tab(PresencePeer.cursorId(lease.leaseId()), lease.cursor()));
            }
        }
        List<Member> members = roster.entrySet().stream()
                .map(entry -> new Member(entry.getKey(), names.get(entry.getKey()), entry.getValue())).toList();
        return new SnapshotFrame("snapshot", snapshot.cursorHz(), members);
    }

    private void scheduleSend(PresencePeer peer) {
        if (!peer.session.isOpen() || !peer.sending.compareAndSet(false, true)) {
            return;
        }
        try {
            senders.execute(() -> sendLatest(peer));
        } catch (RejectedExecutionException exception) {
            peer.sending.set(false);
            peer.close(UNAVAILABLE);
        }
    }

    private void sendLatest(PresencePeer peer) {
        long started = System.nanoTime();
        boolean success = false;
        try {
            var frame = peer.pendingSnapshot.getAndSet(null);
            if (frame != null) {
                peer.send(frame);
            }
            success = true;
        } catch (IOException | IllegalStateException exception) {
            if (NestedExceptionUtils.getMostSpecificCause(exception) instanceof SocketTimeoutException) {
                LOG.debug("Presence snapshot send timed out");
            } else {
                LOG.debug("Presence snapshot send failed", exception);
            }
            peer.close(UNAVAILABLE);
        } finally {
            metrics.finished(OperationalMetrics.Operation.PRESENCE_SEND, started, success);
            peer.sending.set(false);
            if (peer.pendingSnapshot.get() != null) {
                scheduleSend(peer);
            }
        }
    }

    private static final class BoardDelivery {
        private final Map<String, PresencePeer> peers = new ConcurrentHashMap<>();
        private final AtomicBoolean dirty = new AtomicBoolean();
        private long nextSend = System.nanoTime();
        private long nextReconcile = nextSend;
        private Long nextCursorExpiry;
    }

    private record SnapshotFrame(String type, int cursorHz, List<Member> members) {
    }

    private record Member(UUID accountId, String username, List<Tab> tabs) {
    }

    private record Tab(UUID cursorId, RedisPresenceLeases.Cursor cursor) {
    }
}
