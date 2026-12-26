package dev.whiteboard.board;

import java.time.Duration;
import dev.whiteboard.operations.OperationalMetrics;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.OptionalLong;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.stream.LongStream;

import dev.whiteboard.support.PostgreSqlTestConfiguration;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@Import(PostgreSqlTestConfiguration.class)
class BoardEventStoreTest {

    @Autowired
    private BoardEventStore events;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private BoardSnapshotStore snapshots;

    @Autowired
    private BoardForkStore forks;

    @Autowired
    private PlatformTransactionManager transactions;

    @Test
    void migratesLegacyMembershipsAndPreservesPreviouslyCommittedSaveKeys() {
        try (PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17")) {
            postgres.start();
            var dataSource = new DriverManagerDataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
            Flyway.configure().dataSource(dataSource).target("7").load().migrate();
            JdbcTemplate legacy = new JdbcTemplate(dataSource);
            UUID board = UUID.randomUUID();
            UUID workshop = UUID.fromString("11111111-1111-4111-8111-111111111111");
            UUID oldFork = UUID.randomUUID();
            UUID key = UUID.randomUUID();
            String payload = """
                    {"points":[{"x":1,"y":2},{"x":3,"y":4}],"color":"#123456","width":3}
                    """;
            legacy.update("INSERT INTO whiteboard.boards (id, last_sequence) VALUES (?, 1)", board);
            legacy.update("INSERT INTO whiteboard.boards (id) VALUES (?)", workshop);
            legacy.update("INSERT INTO whiteboard.boards (id, parent_board_id, forked_at_sequence) VALUES (?, ?, 0)",
                    oldFork, board);
            legacy.update("""
                    INSERT INTO whiteboard.board_memberships (board_id, username, role)
                    VALUES (?, 'maya', 'EDITOR'), (?, 'legacy-reader', 'VIEWER')
                    """, board, board);
            legacy.update("INSERT INTO whiteboard.board_memberships (board_id, username, role) VALUES (?, 'lee', 'EDITOR')",
                    oldFork);
            legacy.update("""
                    INSERT INTO whiteboard.board_events (board_id, sequence, event_type, payload, request_username, request_key)
                    VALUES (?, 1, 'StrokeAdded', CAST(? AS jsonb), 'maya', ?)
                    """, board, payload, key);

            Flyway.configure().dataSource(dataSource).load().migrate();

            assertThat(legacy.queryForObject("SELECT password_hash FROM whiteboard.accounts WHERE username = 'legacy-reader'",
                    String.class)).isNull();
            BoardEventStore migrated = new BoardEventStore(legacy, ignored -> { },
                    new BoardWriteLimits(legacy, new OperationalMetrics(new SimpleMeterRegistry()), false, 20, 40, 100, 200),
                    new OperationalMetrics(new SimpleMeterRegistry()));
            assertThat(migrated.findBoardStrokes(board, "legacy-reader", null).orElseThrow().role()).isEqualTo("VIEWER");
            assertThat(migrated.findBoardStrokes(board, "maya", null).orElseThrow().role()).isEqualTo("EDITOR");
            assertThat(migrated.findBoardStrokes(oldFork, "lee", null).orElseThrow().role()).isEqualTo("EDITOR");
            var workshopRead = migrated.findBoardStrokes(workshop, "maya", null).orElseThrow();
            assertThat(workshopRead.role()).isEqualTo("OWNER");
            assertThat(workshopRead.name()).isEqualTo("Workshop board");
            var transaction = new TransactionTemplate(new DataSourceTransactionManager(dataSource));
            OptionalLong retried = transaction.execute(status -> migrated.appendStroke(board, "maya", payload, key));
            assertThat(retried).hasValue(1L);
            assertThat(legacy.queryForObject("SELECT count(*) FROM whiteboard.board_events WHERE board_id = ?",
                    Long.class, board)).isEqualTo(1L);
        }
    }

    @Test
    void lastCommittedMoveWinsAcrossReplaySnapshotAndFork() throws Exception {
        UUID board = createBoardWithEditors();
        String id = UUID.randomUUID().toString();
        JsonMapper json = JsonMapper.builder().build();
        var shape = json.readTree("""
                {"id":"%s","kind":"RECTANGLE","x":1,"y":2,"data":{"width":40,"height":20,"color":"blue"}}
                """.formatted(id));
        assertThat(events.appendShapeEdit(board, "maya", BoardEvent.SHAPE_CREATED, shape, UUID.randomUUID())).hasValue(1L);
        var first = json.createObjectNode().put("id", id).put("x", 10).put("y", 20);
        var second = json.createObjectNode().put("id", id).put("x", 30).put("y", 40);
        UUID retryKey = UUID.randomUUID();
        assertThat(saveWhileFirstTransactionHoldsTheLock(2,
                () -> events.appendShapeEdit(board, "maya", BoardEvent.SHAPE_MOVED, first, UUID.randomUUID()),
                () -> events.appendShapeEdit(board, "lee", BoardEvent.SHAPE_MOVED, second, retryKey))).hasValue(3L);

        var full = read(board, 3L);
        assertThat(full.shapes()).singleElement().satisfies(object -> {
            assertThat(object.x()).isEqualTo(30);
            assertThat(object.y()).isEqualTo(40);
        });
        snapshots.generate(board, 2, 1);
        var fromSnapshot = read(board, 3L);
        assertThat(fromSnapshot.shapes()).isEqualTo(full.shapes());
        assertThat(fromSnapshot.snapshotSequence()).isEqualTo(2);
        assertThat(fromSnapshot.eventSequences()).containsExactly(3L);

        UUID child = forks.fork(board, 3, "maya").orElseThrow();
        assertThat(read(child, null).shapes()).isEqualTo(full.shapes());
        var delete = json.createObjectNode().put("id", id);
        assertThat(events.appendShapeEdit(child, "maya", BoardEvent.SHAPE_DELETED, delete, UUID.randomUUID())).hasValue(4L);
        assertThat(read(child, null).shapes()).isEmpty();
        assertThat(read(board, null).shapes()).isEqualTo(full.shapes());
        assertThat(events.appendShapeEdit(board, "lee", BoardEvent.SHAPE_MOVED, second, retryKey)).hasValue(3L);
        assertThatThrownBy(() -> events.appendShapeEdit(child, "maya", BoardEvent.SHAPE_CREATED, shape, UUID.randomUUID()))
                .isInstanceOf(BoardEventStore.ShapeConflictException.class);
    }

    @Test
    void shapeAppearanceReplaysAcrossSnapshotsAndForksAndRespectsUndoConflicts() {
        UUID board = createBoardWithEditors();
        String id = UUID.randomUUID().toString();
        JsonMapper json = JsonMapper.builder().build();
        var shape = json.readTree("""
                {"id":"%s","kind":"DIAMOND","x":1,"y":2,
                 "data":{"width":40,"height":20,"color":"blue","filled":false,"outlineWidth":6}}
                """.formatted(id));
        var fill = json.createObjectNode().put("id", id).put("filled", true);
        var rotate = json.createObjectNode().put("id", id).put("rotation", 30);
        assertThat(events.appendShapeEdit(board, "maya", BoardEvent.SHAPE_CREATED, shape, UUID.randomUUID())).hasValue(1L);
        assertThat(events.appendShapeEdit(board, "maya", BoardEvent.SHAPE_FILL_CHANGED, fill, UUID.randomUUID())).hasValue(2L);
        assertThat(events.appendShapeEdit(board, "lee", BoardEvent.SHAPE_ROTATED, rotate, UUID.randomUUID())).hasValue(3L);
        assertThatThrownBy(() -> events.compensate(board, "maya", false, UUID.randomUUID()))
                .isInstanceOf(BoardEventStore.ShapeConflictException.class);
        var full = read(board, null);
        assertThat(full.displayedSequence()).isEqualTo(3);
        assertThat(full.shapes().getFirst().data().path("outlineWidth").asDouble()).isEqualTo(6);
        snapshots.generate(board, 2, 1);
        var fromSnapshot = read(board, null);
        assertThat(fromSnapshot.snapshotSequence()).isEqualTo(2);
        assertThat(fromSnapshot.shapes()).isEqualTo(full.shapes());

        UUID child = forks.fork(board, 2, "maya").orElseThrow();
        assertThat(read(child, null).shapes()).isEqualTo(read(board, 2L).shapes());
        assertThat(read(child, null).shapes().getFirst().data().has("rotation")).isFalse();
        assertThat(events.appendShapeEdit(child, "maya", BoardEvent.SHAPE_ROTATED, rotate, UUID.randomUUID())).hasValue(3L);
        assertThat(events.compensate(child, "maya", false, UUID.randomUUID())).hasValue(4L);
        assertThat(read(child, null).shapes()).isEqualTo(read(board, 2L).shapes());
        assertThat(read(board, null).shapes()).isEqualTo(full.shapes());
    }

    @Test
    void compensationRestoresLayerOrderAndRespectsSnapshotForkClearAndRedoBoundaries() {
        UUID board = createBoardWithEditors();
        String stroke = """
                {"points":[{"x":1,"y":2},{"x":3,"y":4}],"color":"#123456","width":3}
                """;
        assertThat(events.appendStroke(board, "maya", stroke, UUID.randomUUID())).hasValue(1L);
        assertThat(events.appendStroke(board, "lee", stroke, UUID.randomUUID())).hasValue(2L);
        var shapes = read(board, 2L).shapes();
        var delete = JsonMapper.builder().build().createObjectNode().put("id", "legacy-1");
        assertThat(events.appendShapeEdit(board, "maya", BoardEvent.SHAPE_DELETED, delete, UUID.randomUUID())).hasValue(3L);
        assertThat(events.appendStroke(board, "lee", stroke, UUID.randomUUID())).hasValue(4L);
        UUID undoKey = UUID.randomUUID();
        assertThat(events.compensate(board, "maya", false, undoKey)).hasValue(5L);
        var restored = read(board, 5L).shapes();
        assertThat(restored.subList(0, 2)).isEqualTo(shapes);
        assertThat(restored).extracting(BoardDrawing.Shape::id).containsExactly("legacy-1", "legacy-2", "legacy-4");
        assertThat(read(board, 4L).shapes()).hasSize(2);
        snapshots.generate(board, 4, 1);
        assertThat(read(board, 5L).shapes()).isEqualTo(restored);
        assertThat(read(board, 5L).snapshotSequence()).isEqualTo(4);

        UUID child = forks.fork(board, 5, "maya").orElseThrow();
        assertThat(read(child, null).shapes()).isEqualTo(restored);
        assertThatThrownBy(() -> events.compensate(child, "maya", false, UUID.randomUUID()))
                .isInstanceOf(BoardEventStore.ShapeConflictException.class);
        assertThat(events.activity(child, "maya", null).orElseThrow().entries()).allSatisfy(entry -> {
            assertThat(entry.inherited()).isTrue();
            assertThat(entry.actor()).isNull();
            assertThat(entry.recordedAt()).isNull();
        });

        assertThat(events.compensate(board, "maya", true, UUID.randomUUID())).hasValue(6L);
        assertThat(read(board, 6L).shapes()).hasSize(2);
        assertThat(events.compensate(board, "maya", false, UUID.randomUUID())).hasValue(7L);
        assertThat(events.appendStroke(board, "maya", stroke, UUID.randomUUID())).hasValue(8L);
        assertThatThrownBy(() -> events.compensate(board, "maya", true, UUID.randomUUID()))
                .isInstanceOf(BoardEventStore.ShapeConflictException.class);
        assertThat(events.appendClear(board, "lee", UUID.randomUUID())).hasValue(9L);
        assertThatThrownBy(() -> events.compensate(board, "maya", false, UUID.randomUUID()))
                .isInstanceOf(BoardEventStore.ShapeConflictException.class);
        assertThat(events.compensate(board, "maya", false, undoKey)).hasValue(5L);
        assertThat(read(board, null).shapes()).isEmpty();
    }

    @Test
    void activityPaginatesBySequenceAndOnlyUsesRecordedLegacyAttribution() {
        UUID board = createBoardWithEditors();
        jdbc.update("""
                INSERT INTO whiteboard.board_events (board_id, sequence, event_type, payload)
                SELECT ?, number, 'BoardCleared', '{}'::jsonb FROM generate_series(1, 52) AS number
                """, board);
        jdbc.update("UPDATE whiteboard.boards SET last_sequence = 52 WHERE id = ?", board);
        jdbc.update("""
                UPDATE whiteboard.board_events
                SET request_account_id = (SELECT id FROM whiteboard.accounts WHERE username = 'lee'), request_key = ?
                WHERE board_id = ? AND sequence = 1
                """, UUID.randomUUID(), board);

        var newest = events.activity(board, "maya", null).orElseThrow();
        assertThat(newest.entries()).hasSize(50);
        assertThat(newest.entries().getFirst().sequence()).isEqualTo(52);
        assertThat(newest.nextBeforeSequence()).isEqualTo(3L);
        var older = events.activity(board, "maya", newest.nextBeforeSequence()).orElseThrow();
        assertThat(older.entries()).extracting(BoardEventStore.ActivityEntry::sequence).containsExactly(2L, 1L);
        assertThat(older.entries().getFirst().actor()).isNull();
        assertThat(older.entries().getLast().actor()).isEqualTo("lee");
        assertThat(older.entries().getLast().recordedAt()).isNull();
        assertThat(older.nextBeforeSequence()).isNull();
    }

    @Test
    void rebuildsAnOlderStrokeSnapshotWithoutLosingLegacyIds() {
        UUID board = createBoardWithEditors();
        appendStrokes(board, 2);
        var full = read(board, 2L);
        jdbc.update("""
                INSERT INTO whiteboard.board_snapshots (board_id, sequence, strokes)
                VALUES (?, 2, '[]'::jsonb)
                """, board);
        assertThat(read(board, 2L).snapshotSequence()).isZero();
        assertThat(read(board, 2L).shapes()).isEqualTo(full.shapes());
        snapshots.generate(board, 2, 2);
        assertThat(read(board, 2L).snapshotSequence()).isEqualTo(2);
        assertThat(read(board, 2L).shapes()).isEqualTo(full.shapes());
        assertThat(read(board, 2L).shapes()).extracting(BoardDrawing.Shape::id).containsExactly("legacy-1", "legacy-2");
    }

    @Test
    void reconstructsHistoryFromSnapshotAndOnlyTheRequiredTail() {
        UUID boardId = createBoardWithEditors();
        appendStrokes(boardId, 3);
        List<BoardEventStore.BoardRead> fullReplay = List.of(
                read(boardId, 0L), read(boardId, 1L), read(boardId, 2L), read(boardId, 3L));
        seedSnapshot(boardId, 2);

        assertReplay(read(boardId, 3L), fullReplay.get(3), 2, 3L);
        assertReplay(read(boardId, 2L), fullReplay.get(2), 2);
        assertReplay(read(boardId, 0L), fullReplay.get(0), 0);
        assertReplay(read(boardId, 1L), fullReplay.get(1), 0, 1L);
        assertReplay(read(boardId, null), fullReplay.get(3), 2, 3L);
    }

    @Test
    void usesTheNewestEligibleSnapshotForTheRequestedBoard() {
        UUID boardId = createBoardWithEditors();
        UUID otherBoard = createBoardWithEditors();
        appendStrokes(boardId, 5);
        appendStrokes(otherBoard, 4);
        var versionThree = read(boardId, 3L);
        var versionFive = read(boardId, 5L);
        seedSnapshot(boardId, 2);
        seedSnapshot(otherBoard, 4);

        assertReplay(read(boardId, 5L), versionFive, 2, 3L, 4L, 5L);
        seedSnapshot(boardId, 4);
        assertReplay(read(boardId, 3L), versionThree, 2, 3L);
        assertReplay(read(boardId, 5L), versionFive, 4, 5L);
    }

    @Test
    void generatesAnEquivalentSnapshotOnceAtACommittedBoundary() {
        UUID boardId = createBoardWithEditors();
        appendStrokes(boardId, 2);
        var versionTwo = read(boardId, 2L);

        snapshots.generate(boardId, 2, 2);
        assertThat(events.appendStroke(boardId, "maya", versionTwo.strokePayloads().getFirst())).hasValue(3L);
        snapshots.generate(boardId, 2, 2);
        assertReplay(read(boardId, 2L), versionTwo, 2);

        assertThatThrownBy(() -> snapshots.generate(boardId, 3, 2))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("boundary");
        assertThatThrownBy(() -> snapshots.generate(boardId, 0, 2))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("boundary");
        assertThatThrownBy(() -> snapshots.generate(boardId, 2, 0))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("interval");
        assertThatThrownBy(() -> snapshots.generate(boardId, 4, 2))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("committed head");
        assertThatThrownBy(() -> snapshots.generate(UUID.randomUUID(), 2, 2))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("unknown");
        assertThat(jdbc.queryForList("SELECT sequence FROM whiteboard.board_snapshots WHERE board_id = ?",
                Long.class, boardId)).containsExactly(2L);
    }

    @Test
    @EnabledIfSystemProperty(named = "whiteboard.measureRecovery", matches = "true")
    void measuresFullAndSnapshotReplay() {
        int boardSize = 1_000;
        int cutoff = 900;
        UUID fullBoard = createBoardWithEditors();
        UUID snapshotBoard = createBoardWithEditors();
        appendStrokes(fullBoard, boardSize);
        appendStrokes(snapshotBoard, boardSize);
        snapshots.generate(snapshotBoard, cutoff, 100);

        BoardEventStore.BoardRead full = read(fullBoard, (long) boardSize);
        BoardEventStore.BoardRead fromSnapshot = read(snapshotBoard, (long) boardSize);
        assertThat(full.strokePayloads()).hasSize(boardSize);
        assertReplay(full, full, 0, LongStream.rangeClosed(1, boardSize).boxed().toArray(Long[]::new));
        assertReplay(fromSnapshot, full, cutoff,
                LongStream.rangeClosed(cutoff + 1L, boardSize).boxed().toArray(Long[]::new));
        assertThat(full.displayedSequence()).isEqualTo(boardSize);
        assertThat(fromSnapshot.displayedSequence()).isEqualTo(boardSize);

        for (int warmup = 0; warmup < 5; warmup++) {
            read(fullBoard, (long) boardSize);
            read(snapshotBoard, (long) boardSize);
        }
        long[] fullTimes = new long[21];
        long[] snapshotTimes = new long[21];
        for (int sample = 0; sample < fullTimes.length; sample++) {
            if (sample % 2 == 0) {
                fullTimes[sample] = timeReplay(fullBoard, boardSize);
                snapshotTimes[sample] = timeReplay(snapshotBoard, boardSize);
            } else {
                snapshotTimes[sample] = timeReplay(snapshotBoard, boardSize);
                fullTimes[sample] = timeReplay(fullBoard, boardSize);
            }
        }
        reportReplay(full, fullTimes);
        reportReplay(fromSnapshot, snapshotTimes);
    }

    private long timeReplay(UUID boardId, long version) {
        long start = System.nanoTime();
        read(boardId, version);
        return System.nanoTime() - start;
    }

    private void reportReplay(BoardEventStore.BoardRead result, long[] times) {
        Arrays.sort(times);
        System.out.printf(Locale.ROOT,
                "P5-D3 version=%d snapshot=%d event_rows=%d runs=%d median_ms=%.3f min_ms=%.3f max_ms=%.3f%n",
                result.displayedSequence(), result.snapshotSequence(), result.eventSequences().size(), times.length,
                times[times.length / 2] / 1_000_000.0, times[0] / 1_000_000.0, times[times.length - 1] / 1_000_000.0);
    }

    private void appendStrokes(UUID boardId, int count) {
        for (int number = 1; number <= count; number++) {
            String stroke = """
                    {"points":[{"x":%d,"y":10},{"x":20,"y":%d}],"color":"#0000ff","width":%d}
                    """.formatted(number, number, number);
            assertThat(events.appendStroke(boardId, "maya", stroke)).hasValue(number);
        }
    }

    private void seedSnapshot(UUID boardId, long cutoff) {
        snapshots.generate(boardId, cutoff, 1);
    }

    private BoardEventStore.BoardRead read(UUID boardId, Long cutoff) {
        return events.findBoardStrokes(boardId, "maya", cutoff).orElseThrow();
    }

    private void assertReplay(BoardEventStore.BoardRead actual, BoardEventStore.BoardRead fullReplay,
            long snapshotSequence, Long... eventSequences) {
        assertThat(actual.strokePayloads()).as("ordered strokes match full replay")
                .containsExactlyElementsOf(fullReplay.strokePayloads());
        assertThat(actual.eventSequences()).as("event sequences fetched from the log").containsExactly(eventSequences);
        assertThat(actual.snapshotSequence()).as("selected snapshot sequence, or 0 for full replay")
                .isEqualTo(snapshotSequence);
    }

    @Test
    void allocatesConsecutiveSequencesWhileAnotherEditorWaitsForTheBoardLock() throws Exception {
        UUID boardId = createBoardWithEditors();
        String blueStroke = """
                {"points": [{"x": 10, "y": 10}, {"x": 10, "y": 30}, {"x": 40, "y": 30}],
                 "color": "#0000ff", "width": 4}
                """;
        String redStroke = """
                {"points": [{"x": 1, "y": 2}, {"x": 3, "y": 4}], "color": "#ff0000", "width": 2}
                """;
        assertThat(saveWhileFirstTransactionHoldsTheLock(1,
                () -> events.appendStroke(boardId, "maya", blueStroke),
                () -> events.appendStroke(boardId, "lee", redStroke))).hasValue(2L);

        assertThat(jdbc.query("""
                SELECT sequence, payload ->> 'color' AS color
                FROM whiteboard.board_events WHERE board_id = ? ORDER BY sequence
                """, (row, index) -> Map.entry(row.getLong("sequence"), row.getString("color")), boardId))
                .containsExactly(Map.entry(1L, "#0000ff"), Map.entry(2L, "#ff0000"));
        assertThat(jdbc.queryForObject("SELECT last_sequence FROM whiteboard.boards WHERE id = ?",
                Long.class, boardId)).isEqualTo(2L);
    }

    @Test
    void concurrentRetriesShareTheSameSequence() throws Exception {
        UUID boardId = createBoardWithEditors();
        UUID requestKey = UUID.randomUUID();
        String stroke = """
                {"points": [{"x": 10, "y": 10}, {"x": 10, "y": 30}], "color": "#0000ff", "width": 4}
                """;
        Supplier<OptionalLong> save = () -> events.appendStroke(boardId, "maya", stroke, requestKey);

        assertThat(saveWhileFirstTransactionHoldsTheLock(1, save, save)).hasValue(1L);
        assertThat(jdbc.queryForList("SELECT sequence FROM whiteboard.board_events WHERE board_id = ?",
                Long.class, boardId)).containsExactly(1L);
        assertThat(jdbc.queryForObject("SELECT last_sequence FROM whiteboard.boards WHERE id = ?",
                Long.class, boardId)).isEqualTo(1L);
    }

    @Test
    void scopesKeysToTheBoardAndEditor() {
        UUID firstBoard = createBoardWithEditors();
        UUID secondBoard = createBoardWithEditors();
        UUID requestKey = UUID.randomUUID();
        String stroke = """
                {"points": [{"x": 10, "y": 10}], "color": "#0000ff", "width": 4}
                """;

        assertThat(events.appendStroke(firstBoard, "maya", stroke, requestKey)).hasValue(1L);
        assertThat(events.appendStroke(firstBoard, "lee", stroke, requestKey)).hasValue(2L);
        assertThat(events.appendStroke(secondBoard, "maya", stroke, requestKey)).hasValue(1L);

        jdbc.update("UPDATE whiteboard.board_memberships SET role = 'VIEWER' WHERE board_id = ? AND account_id = (SELECT id FROM whiteboard.accounts WHERE username = 'maya')",
                firstBoard);
        assertThat(events.appendStroke(firstBoard, "maya", stroke, requestKey)).isEmpty();
    }

    private OptionalLong saveWhileFirstTransactionHoldsTheLock(long firstSequence, Supplier<OptionalLong> firstSave,
            Supplier<OptionalLong> secondSave) throws Exception {
        TransactionTemplate transaction = new TransactionTemplate(transactions);
        CompletableFuture<Integer> secondPid = new CompletableFuture<>();

        try (ExecutorService executor = Executors.newSingleThreadExecutor()) {
            Future<OptionalLong> result = transaction.execute(firstTransaction -> {
                int firstPid = databasePid();
                assertThat(firstSave.get()).hasValue(firstSequence);

                Future<OptionalLong> pending = executor.submit(() -> transaction.execute(secondTransaction -> {
                    jdbc.execute("SET LOCAL lock_timeout = '15s'");
                    secondPid.complete(databasePid());
                    return secondSave.get();
                }));

                // Poll while the first transaction still holds the board lock.
                await("the second save is blocked in PostgreSQL").pollInSameThread().atMost(Duration.ofSeconds(8))
                        .until(() -> {
                            Integer pid = secondPid.getNow(null);
                            return pid != null && Boolean.TRUE.equals(jdbc.queryForObject(
                                    "SELECT ? = ANY(pg_blocking_pids(?))", Boolean.class, firstPid, pid));
                        });
                return pending;
            });

            return result.get(5, TimeUnit.SECONDS);
        }
    }

    private UUID createBoardWithEditors() {
        UUID boardId = UUID.randomUUID();
        jdbc.update("INSERT INTO whiteboard.boards (id) VALUES (?)", boardId);
        jdbc.update("""
                INSERT INTO whiteboard.board_memberships (board_id, account_id, role)
                SELECT ?, id, 'EDITOR' FROM whiteboard.accounts WHERE username IN ('maya', 'lee')
                """, boardId);
        return boardId;
    }

    private int databasePid() {
        return jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class);
    }

    @Test
    void reusesTheSequenceAfterAnAppendRollsBack() {
        UUID boardId = UUID.randomUUID();
        jdbc.update("INSERT INTO whiteboard.boards (id) VALUES (?)", boardId);
        jdbc.update("""
                INSERT INTO whiteboard.board_memberships (board_id, account_id, role)
                SELECT ?, id, 'EDITOR' FROM whiteboard.accounts WHERE username = 'maya'
                """, boardId);

        // Malformed JSON makes the insert fail after the counter update.
        assertThatThrownBy(() -> events.appendStroke(boardId, "maya", "{"))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM whiteboard.board_events WHERE board_id = ?", Long.class, boardId))
                .as("events after the rejected append").isZero();


        // The rolled-back sequence is available to the next valid save.
        String stroke = """
                {"points": [{"x": 10, "y": 10}, {"x": 10, "y": 30}, {"x": 40, "y": 30}],
                 "color": "#0000ff", "width": 4}
                """;
        assertThat(events.appendStroke(boardId, "maya", stroke))
                .as("sequence after the rejected append").hasValue(1L);
        assertThat(jdbc.queryForObject("""
                SELECT payload = CAST(? AS jsonb)
                FROM whiteboard.board_events
                WHERE board_id = ? AND sequence = 1 AND event_type = 'StrokeAdded'
                """, Boolean.class, stroke, boardId)).as("the saved stroke payload").isTrue();
    }

    @Test
    void leavesTheCounterUntouchedWhenTheCallerIsAViewer() {
        UUID boardId = UUID.randomUUID();
        jdbc.update("INSERT INTO whiteboard.boards (id) VALUES (?)", boardId);
        jdbc.update("""
                INSERT INTO whiteboard.board_memberships (board_id, account_id, role)
                SELECT ?, id, 'VIEWER' FROM whiteboard.accounts WHERE username = 'lee'
                """, boardId);

        assertThat(events.appendStroke(boardId, "lee", "{}")).isEmpty();
        assertThat(jdbc.queryForObject("SELECT last_sequence FROM whiteboard.boards WHERE id = ?",
                Long.class, boardId)).isZero();
    }
}
