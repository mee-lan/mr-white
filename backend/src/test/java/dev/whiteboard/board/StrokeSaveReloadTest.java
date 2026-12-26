package dev.whiteboard.board;

import java.io.IOException;
import java.net.CookieManager;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.LongStream;
import java.util.stream.Stream;

import dev.whiteboard.support.AccountTestClient;
import dev.whiteboard.support.PostgreSqlTestConfiguration;
import org.json.JSONException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.mockito.ArgumentMatcher;
import org.skyscreamer.jsonassert.JSONAssert;
import org.skyscreamer.jsonassert.JSONCompareMode;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.DefaultTransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "server.shutdown=immediate",
        "whiteboard.auth.secure-cookies=false",
        "whiteboard.auth.provision-demo=true",
        "WHITEBOARD_MAYA_PASSWORD=" + StrokeSaveReloadTest.MAYA_PASSWORD,
        "WHITEBOARD_LEE_PASSWORD=" + StrokeSaveReloadTest.LEE_PASSWORD
})
@Import(PostgreSqlTestConfiguration.class)
class StrokeSaveReloadTest {

    static final String MAYA_PASSWORD = "maya-test-password";
    static final String LEE_PASSWORD = "lee-test-password";

    private static final String CSRF_HEADER = "X-CSRF-TOKEN";
    private static final String STROKE = """
            {
              "points": [{"x": 10, "y": 10}, {"x": 10, "y": 30}, {"x": 40, "y": 30}],
              "color": "#0000ff",
              "width": 4
            }
            """;
    private static final String RED_LINE = """
            {"points": [{"x": 1, "y": 2}, {"x": 3, "y": 4}], "color": "#ff0000", "width": 2}
            """;
    private static final String GREEN_LOOP = """
            {"points": [{"x": 20, "y": 10}, {"x": 30, "y": 20}, {"x": 20, "y": 30},
             {"x": 10, "y": 20}, {"x": 20, "y": 10}], "color": "#008000", "width": 3}
            """;

    private final AccountTestClient accounts = new AccountTestClient();

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    @MockitoSpyBean
    private BoardEventStore events;

    @Autowired
    private BoardSnapshotStore snapshots;

    @Autowired
    private PlatformTransactionManager transactions;

    @MockitoSpyBean
    private BoardUpdates boardUpdates;

    @MockitoSpyBean
    private BoardMemberships memberships;

    @Test
    void authorizesOneNoticeForMultipleTabsWithOneBoardMembershipQuery() throws Exception {
        UUID board = createBoard();
        addMember(board, "lee", "VIEWER");
        doNothing().when(boardUpdates).checkIdleSubscriptions();
        try (HttpClient client = HttpClient.newHttpClient();
                BoardWatcher first = watcher(client, board); BoardWatcher second = watcher(client, board);
                BoardWatcher third = watcher(client, board);
                BoardWatcher.Subscription one = first.connect(); BoardWatcher.Subscription two = second.connect();
                BoardWatcher.Subscription three = third.connect()) {
            one.ready().get(5, TimeUnit.SECONDS);
            two.ready().get(5, TimeUnit.SECONDS);
            three.ready().get(5, TimeUnit.SECONDS);
            clearInvocations(memberships);
            assertThat(events.appendStroke(board, "maya", STROKE)).hasValue(1);
            verify(memberships, times(1)).currentMembers(eq(board), any());
            verify(memberships, times(0)).findMembership(eq(board), any());
            for (BoardWatcher watcher : List.of(first, second, third)) {
                await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> assertWatcherState(watcher, 1, STROKE));
            }
            jdbc.update("DELETE FROM whiteboard.board_memberships WHERE board_id = ? AND account_id = "
                    + "(SELECT id FROM whiteboard.accounts WHERE username = 'lee')", board);
            clearInvocations(memberships);
            assertThat(events.appendStroke(board, "maya", RED_LINE)).hasValue(2);
            verify(memberships, times(1)).currentMembers(eq(board), any());
            one.ended().get(5, TimeUnit.SECONDS);
            two.ended().get(5, TimeUnit.SECONDS);
            three.ended().get(5, TimeUnit.SECONDS);
            for (BoardWatcher watcher : List.of(first, second, third)) {
                assertWatcherState(watcher, 1, STROKE);
            }
        }
    }

    @Test
    void publishesTheBoardOpenApiContractAndSwaggerUi() throws Exception {
        try (HttpClient reader = HttpClient.newHttpClient()) {
            String base = "http://localhost:" + port;
            HttpResponse<String> spec = reader.send(
                    HttpRequest.newBuilder(URI.create(base + "/v3/api-docs")).build(),
                    HttpResponse.BodyHandlers.ofString());
            assertThat(spec.statusCode()).as("OpenAPI JSON status").isEqualTo(200);
            JsonNode document = JsonMapper.builder().build().readTree(spec.body());
            assertThat(document.at("/components/securitySchemes/accessCookie/in").asString()).isEqualTo("cookie");
            assertThat(document.at("/security/0").has("accessCookie")).isTrue();
            JsonNode paths = document.path("paths");
            JsonNode board = paths.path("/boards/{boardId}").path("get");
            JsonNode save = paths.path("/boards/{boardId}/strokes").path("post");
            JsonNode clear = paths.path("/boards/{boardId}/clear").path("post");
            JsonNode fork = paths.path("/boards/{boardId}/forks").path("post");
            JsonNode stream = paths.path("/boards/{boardId}/events").path("get");
            JsonNode catchUp = paths.path("/boards/{boardId}/catch-up").path("get");

            assertThat(board.at("/responses/200/headers").has(CSRF_HEADER)).isTrue();
            assertThat(board.at("/responses/200/headers/X-BOARD-PRESENCE/schema/type").asString()).isEqualTo("boolean");
            String boardSchema = board.at("/responses/200/content/application~1json/schema/$ref").asString();
            assertThat(boardSchema).startsWith("#/components/schemas/");
            JsonNode boardFields = document.at(boardSchema.substring(1) + "/properties");
            assertThat(Stream.of("strokes", "shapes", "name", "role", "headSequence", "displayedSequence", "clearSequences",
                    "parentBoardId", "forkedAtSequence"))
                    .allMatch(boardFields::has);
            assertThat(save.path("parameters").toString()).contains(CSRF_HEADER, "Idempotency-Key")
                    .doesNotContain("csrfToken");
            assertThat(save.at("/requestBody/content/application~1json/schema/$ref").asString())
                    .isEqualTo("#/components/schemas/Stroke");
            assertThat(Stream.of("201", "403", "409")).allMatch(save.path("responses")::has);
            assertThat(clear.path("parameters").toString()).contains(CSRF_HEADER, "Idempotency-Key");
            assertThat(Stream.of("201", "400", "401", "403", "404", "409")).allMatch(clear.path("responses")::has);
            assertThat(Stream.of("Location", CSRF_HEADER)).allMatch(fork.at("/responses/201/headers")::has);
            assertThat(fork.at("/requestBody/content/application~1json/schema/$ref").asString())
                    .isEqualTo("#/components/schemas/ForkRequest");
            assertThat(document.at("/components/schemas/ForkRequest/properties/atSequence/type").asString())
                    .isEqualTo("integer");
            assertThat(stream.at("/responses/200/content").has("text/event-stream")).isTrue();
            assertThat(Stream.of("200", "400", "401", "403", "404")).allMatch(catchUp.path("responses")::has);
            assertThat(catchUp.at("/responses/200/headers").has(CSRF_HEADER)).isTrue();
            assertThat(catchUp.at("/responses/200/headers").has("X-BOARD-ROLE")).isTrue();
            assertThat(paths.path("/boards").path("get").path("responses").has("200")).isTrue();
            assertThat(paths.path("/boards").path("post").path("responses").has("201")).isTrue();
            JsonNode invite = paths.path("/boards/{boardId}/invitations").path("post");
            assertThat(invite.path("parameters").toString()).contains(CSRF_HEADER);
            assertThat(paths.path("/boards/invitations/redeem").path("post").path("responses").has("404")).isTrue();
            assertThat(catchUp.path("parameters").toString()).contains("afterSequence");
            JsonNode edit = paths.path("/boards/{boardId}/shape-edits").path("post");
            assertThat(edit.path("parameters").toString()).contains("Idempotency-Key", CSRF_HEADER);
            assertThat(edit.path("responses").has("409")).isTrue();
            JsonNode editProperties = document.at("/components/schemas/ShapeEdit/properties");
            assertThat(editProperties.at("/kind/enum").toString()).contains("DIAMOND");
            assertThat(editProperties.at("/outlineWidth/type").asString()).isEqualTo("number");
            assertThat(editProperties.at("/type/enum").toString()).contains("ShapeFillChanged", "ShapeRotated");
            assertThat(editProperties.at("/filled/type").asString()).isEqualTo("boolean");
            assertThat(editProperties.at("/rotation/type").asString()).isEqualTo("number");
            assertThat(document.at("/components/schemas/CatchUpEvent/properties/type/enum").toString())
                    .contains("ShapeFillChanged", "ShapeRotated");
            for (String direction : List.of("undo", "redo")) {
                JsonNode compensation = paths.path("/boards/{boardId}/" + direction).path("post");
                assertThat(compensation.path("parameters").toString()).contains("Idempotency-Key", CSRF_HEADER);
                assertThat(Stream.of("201", "403", "409")).allMatch(compensation.path("responses")::has);
            }
            for (String command : List.of("strokes", "clear", "shape-edits", "undo", "redo")) {
                assertThat(paths.path("/boards/{boardId}/" + command).path("post")
                        .at("/responses/429/headers/Retry-After/schema/type").asString()).isEqualTo("integer");
            }
            JsonNode activity = paths.path("/boards/{boardId}/activity").path("get");
            assertThat(activity.path("parameters").toString()).contains("beforeSequence");
            assertThat(Stream.of("200", "403", "404")).allMatch(activity.path("responses")::has);
            assertThat(document.at("/components/schemas/CatchUpPage/properties/headSequence/type").asString())
                    .isEqualTo("integer");
            assertThat(document.at("/components/schemas/CatchUpPage/properties/events/maxItems").asInt())
                    .isEqualTo(100);

            HttpResponse<String> ui = reader.send(
                    HttpRequest.newBuilder(URI.create(base + "/swagger-ui/index.html")).build(),
                    HttpResponse.BodyHandlers.ofString());
            assertThat(ui.statusCode()).as("Swagger UI status").isEqualTo(200);
            assertThat(ui.body()).contains("Swagger UI");

            HttpResponse<String> uiConfig = reader.send(
                    HttpRequest.newBuilder(URI.create(base + "/v3/api-docs/swagger-config")).build(),
                    HttpResponse.BodyHandlers.ofString());
            assertThat(uiConfig.statusCode()).as("Swagger UI config status").isEqualTo(200);
            assertThat(JsonMapper.builder().build().readTree(uiConfig.body()).path("url").asString())
                    .isEqualTo("/v3/api-docs");
        }
    }

    @Test
    void streamsShapeAppearanceEditsAndRejectsInvalidOrViewerWrites() throws Exception {
        UUID board = createBoard();
        addMember(board, "lee", "VIEWER");
        String id = UUID.randomUUID().toString();
        String create = """
                {"type":"ShapeCreated","id":"%s","kind":"DIAMOND","x":10,"y":20,
                 "width":60,"height":40,"color":"blue","filled":false,"outlineWidth":6}
                """.formatted(id);
        String fill = """
                {"type":"ShapeFillChanged","id":"%s","filled":true}
                """.formatted(id);
        String rotate = """
                {"type":"ShapeRotated","id":"%s","rotation":45}
                """.formatted(id);
        try (HttpClient editor = clientWithCookies(); HttpClient viewer = clientWithCookies();
                BoardWatcher watcher = watcher(viewer, board);
                BoardWatcher.Subscription stream = watcher.connect()) {
            stream.ready().get(5, TimeUnit.SECONDS);
            assertThat(sendEdit(editor, board, "maya", MAYA_PASSWORD, create, UUID.randomUUID()).statusCode()).isEqualTo(201);
            assertThat(sendEdit(viewer, board, "lee", LEE_PASSWORD, fill, UUID.randomUUID()).statusCode()).isEqualTo(403);
            assertThat(sendEdit(editor, board, "maya", MAYA_PASSWORD, rotate.replace(":45", ":360"), UUID.randomUUID())
                    .statusCode()).isEqualTo(400);
            assertThat(sendEdit(editor, board, "maya", MAYA_PASSWORD,
                    create.replace(id, UUID.randomUUID().toString()).replace(":6}", ":0}"), UUID.randomUUID())
                    .statusCode()).isEqualTo(400);
            UUID key = UUID.randomUUID();
            assertThat(sendEdit(editor, board, "maya", MAYA_PASSWORD, fill, key).body()).isEqualTo("{\"sequence\":2}");
            assertThat(sendEdit(editor, board, "maya", MAYA_PASSWORD, rotate, UUID.randomUUID()).body())
                    .isEqualTo("{\"sequence\":3}");
            assertThat(sendEdit(editor, board, "maya", MAYA_PASSWORD, fill, key).body()).isEqualTo("{\"sequence\":2}");
            await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> {
                var state = watcher.state().get(5, TimeUnit.SECONDS);
                assertThat(state.cursor()).isEqualTo(3);
                var data = state.shapes().getFirst().path("data");
                assertThat(data.path("outlineWidth").asDouble()).isEqualTo(6);
                assertThat(data.path("filled").asBoolean()).isTrue();
                assertThat(data.path("rotation").asDouble()).isEqualTo(45);
            });
        }
    }

    @Test
    void movingADeletedObjectRejectsTheEditWithoutAdvancingTheBoard() throws Exception {
        UUID boardId = createBoard();
        try (HttpClient editor = clientWithCookies()) {
            assertThat(saveWithKey(editor, boardId, STROKE, UUID.randomUUID().toString()).statusCode()).isEqualTo(201);
            jdbc.update("""
                    INSERT INTO whiteboard.board_events (board_id, sequence, event_type, payload, schema_version)
                    VALUES (?, 2, 'ShapeDeleted', '{"id":"legacy-1"}'::jsonb, 2)
                    """, boardId);
            jdbc.update("UPDATE whiteboard.boards SET last_sequence = 2 WHERE id = ?", boardId);
            String csrf = loadCsrfToken(editor, boardId, "maya", MAYA_PASSWORD);
            HttpRequest move = HttpRequest.newBuilder(URI.create(boardUrl(boardId) + "/shape-edits"))
                    .header("Cookie", accessCookie("maya", MAYA_PASSWORD)).header(CSRF_HEADER, csrf)
                    .header("Idempotency-Key", UUID.randomUUID().toString())
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString("""
                            {"type":"ShapeMoved","id":"legacy-1","x":20,"y":30}
                            """)).build();
            assertThat(editor.send(move, HttpResponse.BodyHandlers.discarding()).statusCode()).isEqualTo(409);
            assertThat(jdbc.queryForObject("SELECT last_sequence FROM whiteboard.boards WHERE id = ?",
                    Long.class, boardId)).isEqualTo(2L);
        }
    }

    @Test
    void streamsVersionedEditsAndKeepsRetriesAndClearInSequenceOrder() throws Exception {
        UUID board = createBoard();
        addMember(board, "lee", "VIEWER");
        try (HttpClient editor = clientWithCookies(); HttpClient viewer = clientWithCookies();
                BoardWatcher watcher = watcher(viewer, board);
                BoardWatcher.Subscription stream = watcher.connect()) {
            stream.ready().get(5, TimeUnit.SECONDS);
            assertThat(saveWithKey(editor, board, STROKE, UUID.randomUUID().toString()).statusCode()).isEqualTo(201);
            String move = """
                    {"type":"ShapeMoved","id":"legacy-1","x":101,"y":102}
                    """;
            UUID key = UUID.randomUUID();
            assertThat(sendEdit(viewer, board, "lee", LEE_PASSWORD, move, key).statusCode()).isEqualTo(403);
            var moved = sendEdit(editor, board, "maya", MAYA_PASSWORD, move, key);
            assertThat(moved.statusCode()).isEqualTo(201);
            assertThat(moved.body()).isEqualTo("{\"sequence\":2}");
            await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> {
                var state = watcher.state().get(5, TimeUnit.SECONDS);
                assertThat(state.cursor()).isEqualTo(2);
                assertThat(state.shapes().getFirst().path("id").asString()).isEqualTo("legacy-1");
                assertThat(state.strokes().getFirst().path("points").get(0).path("x").asDouble()).isEqualTo(101);
            });
            var page = viewer.send(catchUpRequest(board, "1").header("Cookie", accessCookie("lee", LEE_PASSWORD)).build(),
                    HttpResponse.BodyHandlers.ofString());
            JsonNode changed = JsonMapper.builder().build().readTree(page.body()).path("events").get(0);
            assertThat(changed.path("schemaVersion").asInt()).isEqualTo(2);
            assertThat(changed.path("type").asString()).isEqualTo("ShapeMoved");
            assertThat(jdbc.queryForObject("""
                    SELECT account.username FROM whiteboard.board_events event
                    JOIN whiteboard.accounts account ON account.id = event.actor_account_id
                    WHERE board_id = ? AND sequence = 2 AND recorded_at IS NOT NULL
                    """, String.class, board)).isEqualTo("maya");

            assertThat(clearWithKey(editor, board, "maya", MAYA_PASSWORD, UUID.randomUUID().toString()).statusCode())
                    .isEqualTo(201);
            assertThat(sendEdit(editor, board, "maya", MAYA_PASSWORD, move, key).body()).isEqualTo("{\"sequence\":2}");
            assertThat(sendEdit(editor, board, "maya", MAYA_PASSWORD, move, UUID.randomUUID()).statusCode())
                    .isEqualTo(409);
            assertThat(jdbc.queryForObject("SELECT last_sequence FROM whiteboard.boards WHERE id = ?", Long.class, board))
                    .isEqualTo(3L);
            assertThat(viewer.send(loadBoardAtSequence(board, "1", "lee", LEE_PASSWORD),
                    HttpResponse.BodyHandlers.ofString()).body()).contains("legacy-1");
        }
    }

    @Test
    void anInterveningEditorsMoveBlocksUndoWithoutSkippingToAnOlderAction() throws Exception {
        UUID board = createBoard();
        addMember(board, "lee", "EDITOR");
        try (HttpClient maya = clientWithCookies(); HttpClient lee = clientWithCookies()) {
            assertThat(saveWithKey(maya, board, STROKE, UUID.randomUUID().toString()).statusCode()).isEqualTo(201);
            assertThat(saveWithKey(maya, board, STROKE, UUID.randomUUID().toString()).statusCode()).isEqualTo(201);
            assertThat(sendEdit(maya, board, "maya", MAYA_PASSWORD,
                    """
                    {"type":"ShapeMoved","id":"legacy-1","x":10,"y":20}
                    """, UUID.randomUUID()).statusCode()).isEqualTo(201);
            assertThat(sendEdit(lee, board, "lee", LEE_PASSWORD,
                    """
                    {"type":"ShapeMoved","id":"legacy-1","x":30,"y":40}
                    """, UUID.randomUUID()).statusCode()).isEqualTo(201);

            var blocked = sendCompensation(maya, board, "maya", MAYA_PASSWORD, "undo", UUID.randomUUID());
            assertThat(blocked.statusCode()).as("undo conflicts with Lee's later move").isEqualTo(409);
            var live = lee.send(loadBoardRequest(board, "lee", LEE_PASSWORD), HttpResponse.BodyHandlers.ofString());
            var drawing = JsonMapper.builder().build().readTree(live.body());
            assertThat(drawing.path("headSequence").asLong()).isEqualTo(4);
            assertThat(drawing.path("shapes").size()).isEqualTo(2);
            assertThat(drawing.path("shapes").get(0).path("x").asDouble()).isEqualTo(30);

            assertThat(sendCompensation(lee, board, "lee", LEE_PASSWORD, "undo", UUID.randomUUID()).body())
                    .isEqualTo("{\"sequence\":5}");
            assertThat(sendEdit(maya, board, "maya", MAYA_PASSWORD,
                    """
                    {"type":"ShapeMoved","id":"legacy-1","x":50,"y":60}
                    """, UUID.randomUUID()).statusCode()).isEqualTo(201);
            assertThat(sendCompensation(lee, board, "lee", LEE_PASSWORD, "redo", UUID.randomUUID()).statusCode())
                    .isEqualTo(409);
            assertThat(jdbc.queryForObject("SELECT last_sequence FROM whiteboard.boards WHERE id = ?", Long.class, board))
                    .isEqualTo(6L);
        }
    }

    @Test
    void deliversCompensationThroughCatchUpAndRestrictsActivityAndWrites() throws Exception {
        UUID board = createBoard();
        addMember(board, "lee", "VIEWER");
        UUID privateBoard = createBoard();
        try (HttpClient maya = clientWithCookies(); HttpClient lee = clientWithCookies();
                BoardWatcher watcher = watcher(lee, board);
                BoardWatcher.Subscription stream = watcher.connect()) {
            stream.ready().get(5, TimeUnit.SECONDS);
            assertThat(saveWithKey(maya, board, STROKE, UUID.randomUUID().toString()).statusCode()).isEqualTo(201);
            UUID key = UUID.randomUUID();
            assertThat(sendCompensation(lee, board, "lee", LEE_PASSWORD, "undo", key).statusCode()).isEqualTo(403);
            assertThat(sendCompensation(maya, board, "maya", MAYA_PASSWORD, "undo", key).body()).isEqualTo("{\"sequence\":2}");
            assertThat(sendCompensation(maya, board, "maya", MAYA_PASSWORD, "undo", key).body()).isEqualTo("{\"sequence\":2}");
            assertThat(sendCompensation(maya, board, "maya", MAYA_PASSWORD, "redo", key).statusCode()).isEqualTo(409);
            await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> {
                var state = watcher.state().get(5, TimeUnit.SECONDS);
                assertThat(state.cursor()).isEqualTo(2);
                assertThat(state.shapes()).isEmpty();
            });
            assertThat(sendCompensation(maya, board, "maya", MAYA_PASSWORD, "redo", UUID.randomUUID()).body())
                    .isEqualTo("{\"sequence\":3}");
            await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> {
                var state = watcher.state().get(5, TimeUnit.SECONDS);
                assertThat(state.cursor()).isEqualTo(3);
                assertThat(state.shapes().getFirst().path("id").asString()).isEqualTo("legacy-1");
            });
            var activity = lee.send(HttpRequest.newBuilder(URI.create(boardUrl(board) + "/activity"))
                    .header("Cookie", accessCookie("lee", LEE_PASSWORD)).build(), HttpResponse.BodyHandlers.ofString());
            assertThat(activity.statusCode()).isEqualTo(200);
            var newest = JsonMapper.builder().build().readTree(activity.body()).path("entries").get(0);
            assertThat(newest.path("type").asString()).isEqualTo("ActionRedone");
            assertThat(newest.path("actor").asString()).isEqualTo("maya");
            assertThat(newest.path("targetSequence").asLong()).isEqualTo(1);
            assertThat(newest.path("recordedAt").isString()).isTrue();
            var forbidden = lee.send(HttpRequest.newBuilder(URI.create(boardUrl(privateBoard) + "/activity"))
                    .header("Cookie", accessCookie("lee", LEE_PASSWORD)).build(), HttpResponse.BodyHandlers.discarding());
            assertThat(forbidden.statusCode()).isEqualTo(403);
        }
    }

    private HttpResponse<String> sendCompensation(HttpClient client, UUID board, String user, String password,
            String action, UUID key) throws Exception {
        String csrf = loadCsrfToken(client, board, user, password);
        return client.send(HttpRequest.newBuilder(URI.create(boardUrl(board) + "/" + action))
                .header("Cookie", accessCookie(user, password)).header(CSRF_HEADER, csrf)
                .header("Idempotency-Key", key.toString()).POST(HttpRequest.BodyPublishers.noBody()).build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> sendEdit(HttpClient client, UUID board, String user, String password, String body, UUID key)
            throws Exception {
        String csrf = loadCsrfToken(client, board, user, password);
        return client.send(HttpRequest.newBuilder(URI.create(boardUrl(board) + "/shape-edits"))
                .header("Cookie", accessCookie(user, password)).header(CSRF_HEADER, csrf)
                .header("Idempotency-Key", key.toString()).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void requiresAuthenticationToLoadAnExistingBoard() throws Exception {
        UUID boardId = createBoard();

        try (HttpClient reader = HttpClient.newHttpClient()) {
            HttpResponse<Void> response = reader.send(boardRequest(boardId).GET().build(),
                    HttpResponse.BodyHandlers.discarding());
            assertThat(response.statusCode()).as("anonymous board load HTTP status").isEqualTo(401);
        }
    }

    @Test
    void authenticatesBothPreCreatedAccounts() throws Exception {
        UUID boardId = createBoard();
        addMember(boardId, "lee", "VIEWER");

        try (HttpClient reader = HttpClient.newHttpClient()) {
            HttpResponse.BodyHandler<Void> discard = HttpResponse.BodyHandlers.discarding();
            assertThat(reader.send(loadBoardRequest(boardId, "maya", MAYA_PASSWORD), discard).statusCode())
                    .as("Maya's board load HTTP status").isEqualTo(200);
            assertThat(reader.send(loadBoardRequest(boardId, "lee", LEE_PASSWORD), discard).statusCode())
                    .as("Lee's board load HTTP status").isEqualTo(200);
        }
    }

    @Test
    void checksMembershipForTheRequestedBoard() throws Exception {
        UUID sharedBoard = createBoard();
        addMember(sharedBoard, "lee", "VIEWER");
        UUID privateBoard = createBoard();

        try (HttpClient reader = HttpClient.newHttpClient()) {
            HttpResponse.BodyHandler<Void> discard = HttpResponse.BodyHandlers.discarding();
            assertThat(reader.send(loadBoardRequest(sharedBoard, "lee", LEE_PASSWORD), discard).statusCode())
                    .as("viewer board load HTTP status").isEqualTo(200);
            assertThat(reader.send(loadBoardRequest(privateBoard, "lee", LEE_PASSWORD), discard).statusCode())
                    .as("nonmember board load HTTP status").isEqualTo(403);
        }
    }

    @Test
    void rejectsViewerWritesWithoutConsumingASequence() throws Exception {
        UUID boardId = createBoard();
        addMember(boardId, "lee", "VIEWER");

        try (HttpClient editor = clientWithCookies(); HttpClient viewer = clientWithCookies()) {
            HttpResponse.BodyHandler<String> body = HttpResponse.BodyHandlers.ofString();
            String editorToken = loadCsrfToken(editor, boardId, "maya", MAYA_PASSWORD);
            HttpResponse<String> firstSave = editor.send(saveStrokeRequest(boardId, STROKE, editorToken), body);
            assertThat(firstSave.statusCode()).isEqualTo(201);
            JSONAssert.assertEquals("{\"sequence\":1}", firstSave.body(), JSONCompareMode.LENIENT);

            // With a valid token, Lee's request reaches the board permission check.
            String viewerToken = loadCsrfToken(viewer, boardId, "lee", LEE_PASSWORD);
            HttpRequest viewerSave = strokeRequest(boardId, RED_LINE)
                    .header("Cookie", accessCookie("lee", LEE_PASSWORD))
                    .header(CSRF_HEADER, viewerToken).build();
            assertThat(viewer.send(viewerSave, body).statusCode())
                    .as("viewer stroke save HTTP status").isEqualTo(403);

            HttpResponse<String> reloaded = viewer.send(loadBoardRequest(boardId, "lee", LEE_PASSWORD), body);
            assertThat(reloaded.statusCode()).isEqualTo(200);
            JSONAssert.assertEquals("{\"strokes\":[%s]}".formatted(STROKE),
                    reloaded.body(), JSONCompareMode.STRICT_ORDER);

            String nextEditorToken = firstSave.headers().firstValue(CSRF_HEADER).orElseThrow();
            HttpResponse<String> secondSave = editor.send(saveStrokeRequest(boardId, RED_LINE, nextEditorToken), body);
            assertThat(secondSave.statusCode()).isEqualTo(201);
            JSONAssert.assertEquals("{\"sequence\":2}", secondSave.body(), JSONCompareMode.LENIENT);
        }
    }

    @Test
    void requiresAuthenticationAndCsrfBeforeSaving() throws Exception {
        UUID boardId = createBoard();

        try (HttpClient client = clientWithCookies()) {
            String token = loadCsrfToken(client, boardId, "maya", MAYA_PASSWORD);
            HttpResponse.BodyHandler<Void> discard = HttpResponse.BodyHandlers.discarding();
            HttpRequest withoutCredentials = strokeRequest(boardId, STROKE).header(CSRF_HEADER, token).build();
            assertThat(client.send(withoutCredentials, discard).statusCode())
                    .as("stroke save without credentials").isEqualTo(401);

            HttpRequest withoutToken = strokeRequest(boardId, STROKE)
                    .header("Cookie", accessCookie("maya", MAYA_PASSWORD)).build();
            assertThat(client.send(withoutToken, discard).statusCode())
                    .as("stroke save without CSRF token").isEqualTo(403);
        }

        assertThat(jdbc.queryForObject("SELECT last_sequence FROM whiteboard.boards WHERE id = ?",
                Long.class, boardId)).isZero();
    }

    @Test
    void savesStrokeToAnExistingBoard() throws Exception {
        UUID boardId = createBoard();

        try (HttpClient editor = clientWithCookies()) {
            String token = loadCsrfToken(editor, boardId, "maya", MAYA_PASSWORD);
            HttpResponse<String> response = editor.send(saveStrokeRequest(boardId, STROKE, token),
                    HttpResponse.BodyHandlers.ofString());
            assertThat(response.statusCode()).as("save stroke HTTP status").isEqualTo(201);
            JSONAssert.assertEquals("{\"sequence\":1}", response.body(), JSONCompareMode.LENIENT);
        }

        assertThat(jdbc.queryForObject("""
                SELECT payload = CAST(? AS jsonb)
                FROM whiteboard.board_events
                WHERE board_id = ? AND sequence = 1 AND event_type = 'StrokeAdded'
                """, Boolean.class, STROKE, boardId)).as("committed stroke payload").isTrue();
    }

    @Test
    @Timeout(20)
    void retriesAStrokeWithoutAppendingOrBroadcastingItAgain() throws Exception {
        UUID boardId = createBoard();
        addMember(boardId, "lee", "VIEWER");
        UUID key = UUID.randomUUID();

        try (HttpClient editor = clientWithCookies(); HttpClient reader = HttpClient.newHttpClient()) {
            HttpResponse<Stream<String>> subscription = reader.send(boardUpdatesRequest(boardId)
                    .header("Cookie", accessCookie("lee", LEE_PASSWORD)).build(),
                    HttpResponse.BodyHandlers.ofLines());

            try (Stream<String> stream = subscription.body()) {
                assertThat(subscription.statusCode()).isEqualTo(200);
                Iterator<String> lines = stream.iterator();
                assertThat(readEvent(lines)).contains("event:ready");

                assertThat(saveWithKey(editor, boardId, STROKE, key.toString()).statusCode()).isEqualTo(201);
                assertThat(readEvent(lines)).contains("id:1", "event:StrokeAdded");

                // Reloading for a fresh CSRF token models a retry after a lost save response.
                HttpResponse<String> retry = saveWithKey(editor, boardId, STROKE, key.toString());
                assertThat(retry.statusCode()).isEqualTo(201);
                JSONAssert.assertEquals("{\"sequence\":1}", retry.body(), JSONCompareMode.STRICT);

                assertThat(saveWithKey(editor, boardId, RED_LINE, key.toString()).statusCode()).isEqualTo(409);
                assertThat(saveWithKey(editor, boardId, STROKE, "not-a-uuid").statusCode()).isEqualTo(400);

                HttpResponse<String> separateSave = saveWithKey(editor, boardId, STROKE, UUID.randomUUID().toString());
                assertThat(separateSave.statusCode()).isEqualTo(201);
                JSONAssert.assertEquals("{\"sequence\":2}", separateSave.body(), JSONCompareMode.STRICT);
                assertThat(readEvent(lines)).contains("id:2", "event:StrokeAdded");
                assertBoardStrokes(editor, loadBoardRequest(boardId), STROKE + "," + STROKE);
            }
        }
    }

    @Test
    void clearsTheLiveBoardWhilePreservingReplaySnapshotsAndForks() throws Exception {
        UUID boardId = createBoard();
        addMember(boardId, "lee", "VIEWER");
        String clearKey = UUID.randomUUID().toString();
        String strokeKey = UUID.randomUUID().toString();
        try (HttpClient editor = clientWithCookies(); HttpClient viewer = clientWithCookies()) {
            assertThat(saveWithKey(editor, boardId, STROKE, strokeKey).statusCode()).isEqualTo(201);
            snapshots.generate(boardId, 1, 1);
            assertThat(clearWithKey(viewer, boardId, "lee", LEE_PASSWORD, clearKey).statusCode()).isEqualTo(403);
            assertThat(clearWithKey(editor, boardId, "maya", MAYA_PASSWORD, null).statusCode()).isEqualTo(400);
            assertThat(clearWithKey(editor, boardId, "maya", MAYA_PASSWORD, strokeKey).statusCode()).isEqualTo(409);
            HttpResponse<String> clear = clearWithKey(editor, boardId, "maya", MAYA_PASSWORD, clearKey);
            assertThat(clear.statusCode()).isEqualTo(201);
            assertThat(clear.headers().firstValue(CSRF_HEADER)).isPresent();
            JSONAssert.assertEquals("{\"sequence\":2}", clear.body(), JSONCompareMode.STRICT);
            assertBoardStrokes(viewer, loadBoardRequest(boardId, "lee", LEE_PASSWORD), "");
            assertBoardStrokes(editor, loadBoardAtSequence(boardId, "1"), STROKE);
            snapshots.generate(boardId, 2, 1);

            assertThat(saveWithKey(editor, boardId, RED_LINE, clearKey).statusCode()).isEqualTo(409);
            assertThat(saveWithKey(editor, boardId, RED_LINE, UUID.randomUUID().toString()).statusCode()).isEqualTo(201);
            HttpResponse<String> retry = clearWithKey(editor, boardId, "maya", MAYA_PASSWORD, clearKey);
            assertThat(retry.statusCode()).isEqualTo(201);
            assertThat(retry.body()).isEqualTo(clear.body());
            assertBoardStrokes(editor, loadBoardRequest(boardId), RED_LINE);
            assertBoardStrokes(editor, loadBoardAtSequence(boardId, "2"), "");
            HttpResponse<String> current = editor.send(loadBoardRequest(boardId), HttpResponse.BodyHandlers.ofString());
            JSONAssert.assertEquals("{\"headSequence\":3,\"clearSequences\":[2]}", current.body(), JSONCompareMode.LENIENT);
            snapshots.generate(boardId, 3, 1);
            assertBoardStrokes(editor, loadBoardRequest(boardId), RED_LINE);

            for (int cutoff : List.of(1, 2, 3)) {
                String token = loadCsrfToken(editor, boardId, "maya", MAYA_PASSWORD);
                UUID child = createdForkId(editor.send(forkRequest(boardId, "{\"atSequence\":%d}".formatted(cutoff),
                        "maya", MAYA_PASSWORD, token), HttpResponse.BodyHandlers.ofString()));
                assertBoardStrokes(editor, loadBoardRequest(child), List.of(STROKE, "", RED_LINE).get(cutoff - 1));
                assertBoardStrokes(editor, loadBoardAtSequence(child, "1"), STROKE);
            }
        }
    }

    @Test
    void rejectsAnUnknownBoardWithoutCreatingIt() throws Exception {
        UUID existingBoard = createBoard();
        UUID unknownBoard = UUID.randomUUID();

        try (HttpClient editor = clientWithCookies()) {
            String token = loadCsrfToken(editor, existingBoard, "maya", MAYA_PASSWORD);
            HttpResponse<Void> response = editor.send(saveStrokeRequest(unknownBoard, STROKE, token),
                    HttpResponse.BodyHandlers.discarding());
            assertThat(response.statusCode()).as("unknown board HTTP status").isEqualTo(404);
        }

        assertThat(jdbc.queryForObject("SELECT count(*) FROM whiteboard.boards WHERE id = ?",
                Long.class, unknownBoard)).isZero();
    }

    @Test
    void rejectsAnIncompleteStrokeWithoutAllocatingASequence() throws Exception {
        UUID boardId = createBoard();

        try (HttpClient editor = clientWithCookies()) {
            String token = loadCsrfToken(editor, boardId, "maya", MAYA_PASSWORD);
            HttpResponse<Void> response = editor.send(saveStrokeRequest(boardId, "{}", token),
                    HttpResponse.BodyHandlers.discarding());
            assertThat(response.statusCode()).as("incomplete stroke HTTP status").isEqualTo(400);
        }

        assertThat(jdbc.queryForObject("SELECT last_sequence FROM whiteboard.boards WHERE id = ?",
                Long.class, boardId)).isZero();
    }

    @Test
    void reloadsOneStrokeWithItsOriginalPointsColorAndThickness() throws Exception {
        UUID boardId = createBoard();

        try (HttpClient editor = clientWithCookies();
                HttpClient freshReader = HttpClient.newHttpClient()) {
            String token = loadCsrfToken(editor, boardId, "maya", MAYA_PASSWORD);
            HttpRequest saveStroke = saveStrokeRequest(boardId, STROKE, token);
            HttpResponse<String> saveResponse = editor.send(saveStroke, HttpResponse.BodyHandlers.ofString());
            assertThat(saveResponse.statusCode()).as("save stroke HTTP status").isBetween(200, 299);

            HttpResponse<String> boardResponse = freshReader.send(loadBoardRequest(boardId),
                    HttpResponse.BodyHandlers.ofString());
            assertThat(boardResponse.statusCode()).as("load board HTTP status").isEqualTo(200);
            // Check point order while allowing extra response fields.
            JSONAssert.assertEquals("{\"strokes\":[%s]}".formatted(STROKE),
                    boardResponse.body(), JSONCompareMode.STRICT_ORDER);
        }
    }

    @Test
    void reloadsPersistedStrokesInSequenceOrder() throws Exception {
        UUID boardId = createBoard();
        jdbc.update("""
                INSERT INTO whiteboard.board_events (board_id, sequence, event_type, payload)
                VALUES (?, 2, 'StrokeAdded', CAST(? AS jsonb)), (?, 1, 'StrokeAdded', CAST(? AS jsonb))
                """, boardId, RED_LINE, boardId, STROKE);
        jdbc.update("UPDATE whiteboard.boards SET last_sequence = 2 WHERE id = ?", boardId);

        try (HttpClient reader = HttpClient.newHttpClient()) {
            HttpResponse<String> board = reader.send(loadBoardRequest(boardId), HttpResponse.BodyHandlers.ofString());
            assertThat(board.headers().firstValue("X-BOARD-PRESENCE")).contains("false");
            assertThat(board.statusCode()).as("load persisted board HTTP status").isEqualTo(200);
            JSONAssert.assertEquals("""
                    {"strokes":[%s,%s],"name":"Board %s","role":"EDITOR","headSequence":2,"displayedSequence":2,"clearSequences":[],
                    "parentBoardId":null,"forkedAtSequence":null}
                    """.formatted(STROKE, RED_LINE, boardId.toString().substring(0, 8)), strokeOnlyView(board.body()), JSONCompareMode.STRICT);
        }
    }

    @Test
    void loadsHistoricalStrokesThroughTheRequestedSequence() throws Exception {
        UUID boardId = createBoard();
        addMember(boardId, "lee", "VIEWER");

        try (HttpClient editor = clientWithCookies(); HttpClient reader = HttpClient.newHttpClient()) {
            String token = loadCsrfToken(editor, boardId, "maya", MAYA_PASSWORD);
            HttpResponse.BodyHandler<Void> discard = HttpResponse.BodyHandlers.discarding();
            HttpResponse<Void> firstSave = editor.send(saveStrokeRequest(boardId, STROKE, token), discard);
            assertThat(firstSave.statusCode()).isEqualTo(201);
            String nextToken = firstSave.headers().firstValue(CSRF_HEADER).orElseThrow();
            assertThat(editor.send(saveStrokeRequest(boardId, RED_LINE, nextToken), discard).statusCode())
                    .isEqualTo(201);
            snapshots.generate(boardId, 1, 1);

            assertBoardStrokes(reader, loadBoardAtSequence(boardId, "0"), "");
            assertBoardStrokes(reader, loadBoardAtSequence(boardId, "1"), STROKE);
            assertBoardStrokes(reader, loadBoardRequest(boardId), STROKE + "," + RED_LINE);
            assertBoardStrokes(reader, loadBoardRequest(boardId, "lee", LEE_PASSWORD), STROKE + "," + RED_LINE);
            assertThat(reader.send(loadBoardAtSequence(boardId, "3"), discard).statusCode())
                    .as("a future board version").isEqualTo(404);
        }
    }

    @Test
    void reportsBoardRoleAndBothVersionsWhenAViewerReadsHistory() throws Exception {
        UUID boardId = createBoard();
        addMember(boardId, "lee", "VIEWER");
        assertThat(events.appendStroke(boardId, "maya", STROKE)).hasValue(1L);
        assertThat(events.appendStroke(boardId, "maya", RED_LINE)).hasValue(2L);
        snapshots.generate(boardId, 2, 2);
        assertThat(events.appendStroke(boardId, "maya", GREEN_LOOP)).hasValue(3L);

        try (HttpClient reader = HttpClient.newHttpClient()) {
            HttpRequest request = loadBoardAtSequence(boardId, "2", "lee", LEE_PASSWORD);
            HttpResponse<String> history = reader.send(request, HttpResponse.BodyHandlers.ofString());
            assertThat(history.statusCode()).isEqualTo(200);
            assertThat(history.headers().firstValue(CSRF_HEADER)).isPresent();
            JSONAssert.assertEquals("""
                    {"strokes":[%s,%s],"name":"Board %s","role":"VIEWER","headSequence":3,"displayedSequence":2,"clearSequences":[],
                    "parentBoardId":null,"forkedAtSequence":null}
                    """.formatted(STROKE, RED_LINE, boardId.toString().substring(0, 8)), strokeOnlyView(history.body()), JSONCompareMode.STRICT);
        }
    }

    @Test
    void rejectsInvalidReplaySequences() throws Exception {
        UUID boardId = createBoard();

        try (HttpClient reader = HttpClient.newHttpClient()) {
            HttpResponse.BodyHandler<Void> discard = HttpResponse.BodyHandlers.discarding();
            for (String invalid : List.of("-1", "", "abc")) {
                assertThat(reader.send(loadBoardAtSequence(boardId, invalid), discard).statusCode())
                        .as("invalid sequence '%s'", invalid).isEqualTo(400);
            }
        }
    }

    @Test
    void forksAnEarlierBoardAndKeepsSubsequentEditsIndependent() throws Exception {
        UUID parent = createBoard();
        addMember(parent, "lee", "VIEWER");
        assertThat(events.appendStroke(parent, "maya", STROKE)).hasValue(1L);
        assertThat(events.appendStroke(parent, "maya", RED_LINE)).hasValue(2L);
        snapshots.generate(parent, 1, 1);

        try (HttpClient editor = clientWithCookies(); HttpClient reader = HttpClient.newHttpClient()) {
            String token = loadCsrfToken(editor, parent, "maya", MAYA_PASSWORD);
            HttpResponse<String> created = editor.send(forkRequest(parent, "{\"atSequence\":1}",
                    "maya", MAYA_PASSWORD, token), HttpResponse.BodyHandlers.ofString());
            UUID fork = createdForkId(created);
            assertThat(fork).isNotEqualTo(parent);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM whiteboard.board_snapshots WHERE board_id = ?",
                    Long.class, fork)).isZero();
            assertBoardStrokes(reader, loadBoardRequest(fork), STROKE);

            String forkToken = loadCsrfToken(editor, fork, "maya", MAYA_PASSWORD);
            HttpResponse<String> save = editor.send(saveStrokeRequest(fork, GREEN_LOOP, forkToken),
                    HttpResponse.BodyHandlers.ofString());
            assertThat(save.statusCode()).isEqualTo(201);
            JSONAssert.assertEquals("{\"sequence\":2}", save.body(), JSONCompareMode.LENIENT);
            assertBoardStrokes(reader, loadBoardRequest(fork), STROKE + "," + GREEN_LOOP);
            assertBoardStrokes(reader, loadBoardRequest(parent), STROKE + "," + RED_LINE);

            assertThat(reader.send(loadBoardRequest(fork, "lee", LEE_PASSWORD),
                    HttpResponse.BodyHandlers.discarding()).statusCode()).isEqualTo(403);
            assertThat(jdbc.queryForObject("""
                    SELECT parent_board_id = ? AND forked_at_sequence = 1 FROM whiteboard.boards WHERE id = ?
                    """, Boolean.class, parent, fork)).as("the recorded fork point").isTrue();
        }
    }

    @Test
    void disclosesForkLineageOnlyToReadersWithParentAccess() throws Exception {
        UUID parent = createBoard();
        try (HttpClient editor = clientWithCookies(); HttpClient reader = HttpClient.newHttpClient()) {
            String token = loadCsrfToken(editor, parent, "maya", MAYA_PASSWORD);
            UUID child = createdForkId(editor.send(forkRequest(parent, "{\"atSequence\":0}",
                    "maya", MAYA_PASSWORD, token), HttpResponse.BodyHandlers.ofString()));
            addMember(child, "lee", "VIEWER");

            for (HttpRequest request : List.of(loadBoardRequest(parent), loadBoardRequest(child),
                    loadBoardAtSequence(child, "0", "lee", LEE_PASSWORD))) {
                HttpResponse<String> response = reader.send(request, HttpResponse.BodyHandlers.ofString());
                assertThat(response.statusCode()).isEqualTo(200);
                JsonNode board = JsonMapper.builder().build().readTree(response.body());
                if (request.uri().equals(URI.create(boardUrl(child)))) {
                    assertThat(board.path("parentBoardId").asString()).isEqualTo(parent.toString());
                    assertThat(board.path("forkedAtSequence").asInt(-1)).isZero();
                } else {
                    assertThat(board.path("parentBoardId").isNull()).isTrue();
                    assertThat(board.path("forkedAtSequence").isNull()).isTrue();
                }
            }
            assertThat(reader.send(loadBoardRequest(parent, "lee", LEE_PASSWORD),
                    HttpResponse.BodyHandlers.discarding()).statusCode()).isEqualTo(403);
            addMember(parent, "lee", "VIEWER");
            HttpResponse<String> replay = reader.send(loadBoardAtSequence(child, "0", "lee", LEE_PASSWORD),
                    HttpResponse.BodyHandlers.ofString());
            assertThat(replay.statusCode()).isEqualTo(200);
            JSONAssert.assertEquals("{\"parentBoardId\":\"%s\",\"forkedAtSequence\":0}".formatted(parent),
                    replay.body(), JSONCompareMode.LENIENT);
        }
    }

    @Test
    void rejectsViewerForksWithoutCreatingABoard() throws Exception {
        UUID parent = createBoard();
        addMember(parent, "lee", "VIEWER");

        try (HttpClient viewer = clientWithCookies()) {
            String token = loadCsrfToken(viewer, parent, "lee", LEE_PASSWORD);
            HttpResponse<Void> response = viewer.send(forkRequest(parent, "{\"atSequence\":0}",
                    "lee", LEE_PASSWORD, token), HttpResponse.BodyHandlers.discarding());
            assertThat(response.statusCode()).as("viewer fork HTTP status").isEqualTo(403);
        }

        assertThat(jdbc.queryForObject("SELECT count(*) FROM whiteboard.boards WHERE parent_board_id = ?",
                Long.class, parent)).isZero();
    }

    @Test
    void forksAtZeroAndRejectsInvalidOrFutureSequences() throws Exception {
        UUID parent = createBoard();

        try (HttpClient editor = clientWithCookies()) {
            for (String invalid : List.of("{}", "{\"atSequence\":-1}", "{\"atSequence\":1.5}")) {
                String token = loadCsrfToken(editor, parent, "maya", MAYA_PASSWORD);
                assertThat(editor.send(forkRequest(parent, invalid, "maya", MAYA_PASSWORD, token),
                        HttpResponse.BodyHandlers.discarding()).statusCode()).as("invalid fork cutoff").isEqualTo(400);
            }

            String token = loadCsrfToken(editor, parent, "maya", MAYA_PASSWORD);
            assertThat(editor.send(forkRequest(parent, "{\"atSequence\":1}", "maya", MAYA_PASSWORD, token),
                    HttpResponse.BodyHandlers.discarding()).statusCode()).as("future fork cutoff").isEqualTo(404);

            String freshToken = loadCsrfToken(editor, parent, "maya", MAYA_PASSWORD);
            HttpResponse<String> created = editor.send(forkRequest(parent, "{\"atSequence\":0}",
                    "maya", MAYA_PASSWORD, freshToken), HttpResponse.BodyHandlers.ofString());
            UUID fork = createdForkId(created);
            assertBoardStrokes(editor, loadBoardRequest(fork), "");
            assertThat(events.appendStroke(fork, "maya", STROKE)).hasValue(1L);
        }
    }

    @Test
    void distinguishesAnEmptyBoardFromAnUnknownBoard() throws Exception {
        UUID boardId = createBoard();

        try (HttpClient reader = HttpClient.newHttpClient()) {
            HttpResponse<String> empty = reader.send(loadBoardRequest(boardId), HttpResponse.BodyHandlers.ofString());
            assertThat(empty.statusCode()).as("load empty board HTTP status").isEqualTo(200);
            JSONAssert.assertEquals("""
                    {"strokes":[],"name":"Board %s","role":"EDITOR","headSequence":0,"displayedSequence":0,"clearSequences":[],
                    "parentBoardId":null,"forkedAtSequence":null}
                    """.formatted(boardId.toString().substring(0, 8)), strokeOnlyView(empty.body()), JSONCompareMode.STRICT);

            HttpResponse<Void> unknown = reader.send(loadBoardRequest(UUID.randomUUID()),
                    HttpResponse.BodyHandlers.discarding());
            assertThat(unknown.statusCode()).as("load unknown board HTTP status").isEqualTo(404);
        }
    }

    @Test
    @Timeout(15)
    void deliversTheSavedStrokeToAnEditorOnTheSameBoard() throws Exception {
        UUID boardId = createBoard();
        addMember(boardId, "lee", "EDITOR");

        try (HttpClient maya = clientWithCookies(); HttpClient lee = HttpClient.newHttpClient()) {
            String token = loadCsrfToken(maya, boardId, "maya", MAYA_PASSWORD);
            HttpResponse<Stream<String>> response = lee.send(boardUpdatesRequest(boardId)
                    .header("Cookie", accessCookie("lee", LEE_PASSWORD)).build(),
                    HttpResponse.BodyHandlers.ofLines());

            try (Stream<String> stream = response.body()) {
                assertThat(response.statusCode()).as("board stream HTTP status").isEqualTo(200);
                Iterator<String> lines = stream.iterator();
                assertThat(readEvent(lines)).contains("event:ready");

                // Roll back after the store publishes the in-process event.
                new TransactionTemplate(transactions).executeWithoutResult(status -> {
                    assertThat(events.appendStroke(boardId, "maya", RED_LINE)).hasValue(1L);
                    status.setRollbackOnly();
                });

                HttpResponse<Void> saved = maya.send(saveStrokeRequest(boardId, STROKE, token),
                        HttpResponse.BodyHandlers.discarding());
                assertThat(saved.statusCode()).isEqualTo(201);

                List<String> stroke = readEvent(lines);
                assertThat(stroke).contains("id:1", "event:StrokeAdded");
                String payload = stroke.stream().filter(line -> line.startsWith("data:"))
                        .findFirst().orElseThrow().substring("data:".length());
                JSONAssert.assertEquals(STROKE, payload, JSONCompareMode.STRICT_ORDER);
            }
        }
    }

    @Test
    @Timeout(20)
    void catchUpRefreshesCsrfForAnExistingSession() throws Exception {
        UUID boardId = createBoard();
        HttpRequest request = catchUpRequest(boardId, "0")
                .header("Cookie", accessCookie("maya", MAYA_PASSWORD)).build();

        try (HttpClient editor = clientWithCookies(); HttpClient stateless = HttpClient.newHttpClient()) {
            HttpResponse<Void> withoutSession = stateless.send(request, HttpResponse.BodyHandlers.discarding());
            assertThat(withoutSession.statusCode()).isEqualTo(200);
            assertThat(withoutSession.headers().firstValue(CSRF_HEADER)).isEmpty();
            assertThat(withoutSession.headers().firstValue("Set-Cookie")).isEmpty();

            loadCsrfToken(editor, boardId, "maya", MAYA_PASSWORD);
            HttpResponse<Void> page = editor.send(request, HttpResponse.BodyHandlers.discarding());
            assertThat(page.statusCode()).isEqualTo(200);
            String token = page.headers().firstValue(CSRF_HEADER).orElseThrow();
            HttpResponse<String> saved = editor.send(saveStrokeRequest(boardId, STROKE, token),
                    HttpResponse.BodyHandlers.ofString());
            assertThat(saved.statusCode()).isEqualTo(201);
            JSONAssert.assertEquals("{\"sequence\":1}", saved.body(), JSONCompareMode.STRICT);
        }
    }

    @Test
    @Timeout(20)
    void catchUpPagesAreOrderedAndRequireBoardMembership() throws Exception {
        UUID boardId = createBoard();
        UUID otherBoard = createBoard();
        addMember(boardId, "lee", "VIEWER");

        try (HttpClient viewer = HttpClient.newHttpClient()) {
            assertThat(catchUpPage(viewer, boardId, "0").path("events").size()).isZero();

            TransactionStatus write = transactions.getTransaction(new DefaultTransactionDefinition());
            try {
                for (int sequence = 1; sequence <= 103; sequence++) {
                    if (sequence == 100) {
                        assertThat(events.appendClear(boardId, "maya", UUID.randomUUID())).hasValue(sequence);
                    } else {
                        assertThat(events.appendStroke(boardId, "maya", STROKE)).hasValue(sequence);
                    }
                }
                // The independent HTTP read must see neither the pending head nor any pending events.
                JsonNode duringWrite = catchUpPage(viewer, boardId, "0");
                assertThat(duringWrite.path("headSequence").asLong()).isZero();
                assertThat(eventSequences(duringWrite)).isEmpty();
                transactions.commit(write);
            } finally {
                if (!write.isCompleted()) {
                    transactions.rollback(write);
                }
            }

            JsonNode first = catchUpPage(viewer, boardId, "0");
            assertThat(first.path("headSequence").asLong()).isEqualTo(103);
            assertThat(eventSequences(first)).containsExactlyElementsOf(
                    LongStream.rangeClosed(1, 100).boxed().toList());
            assertThat(first.at("/events/0/payload")).isEqualTo(JsonMapper.builder().build().readTree(STROKE));
            assertThat(first.at("/events/99/type").asString()).isEqualTo("BoardCleared");
            assertThat(first.at("/events/99/payload").isObject()).isTrue();
            assertThat(first.at("/events/99/payload").size()).isZero();

            JsonNode second = catchUpPage(viewer, boardId, "100");
            assertThat(second.path("headSequence").asLong()).isEqualTo(103);
            assertThat(eventSequences(second)).containsExactly(101L, 102L, 103L);
            JsonNode atHead = catchUpPage(viewer, boardId, "103");
            assertThat(atHead.path("headSequence").asLong()).isEqualTo(103);
            assertThat(eventSequences(atHead)).isEmpty();

            for (String invalid : List.of("", "-1", "1.5", "abc", "9223372036854775808")) {
                assertCatchUpStatus(viewer, boardId, invalid, 400);
            }
            assertCatchUpStatus(viewer, boardId, null, 400);
            assertCatchUpStatus(viewer, boardId, "104", 404);
            assertCatchUpStatus(viewer, otherBoard, "104", 403);
            assertCatchUpStatus(viewer, UUID.randomUUID(), "0", 404);
            assertThat(viewer.send(catchUpRequest(boardId, "0").build(),
                    HttpResponse.BodyHandlers.discarding()).statusCode()).isEqualTo(401);
        }
    }

    private JsonNode catchUpPage(HttpClient viewer, UUID boardId, String afterSequence) throws Exception {
        HttpResponse<String> response = viewer.send(catchUpRequest(boardId, afterSequence)
                .header("Cookie", accessCookie("lee", LEE_PASSWORD)).build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).as("catch-up after %s", afterSequence).isEqualTo(200);
        return JsonMapper.builder().build().readTree(response.body());
    }

    private List<Long> eventSequences(JsonNode page) {
        List<Long> sequences = new ArrayList<>();
        assertThat(page.path("events").isArray()).isTrue();
        for (JsonNode event : page.path("events")) {
            sequences.add(event.path("sequence").asLong());
        }
        return sequences;
    }

    private void assertCatchUpStatus(HttpClient viewer, UUID boardId, String afterSequence, int expected)
            throws Exception {
        HttpRequest request = catchUpRequest(boardId, afterSequence)
                .header("Cookie", accessCookie("lee", LEE_PASSWORD)).build();
        assertThat(viewer.send(request, HttpResponse.BodyHandlers.discarding()).statusCode())
                .as("catch-up after %s for %s", afterSequence, boardId).isEqualTo(expected);
    }

    private HttpRequest.Builder catchUpRequest(UUID boardId, String afterSequence) {
        String query = afterSequence == null ? "" : "?afterSequence=" + afterSequence;
        return HttpRequest.newBuilder(URI.create(boardUrl(boardId) + "/catch-up" + query))
                .timeout(Duration.ofSeconds(5)).GET();
    }

    @Test
    @Timeout(25)
    void watcherReadsAllPagesAndKeepsItsCursorWhenACheckFails() throws Exception {
        UUID boardId = createBoard();
        addMember(boardId, "lee", "VIEWER");
        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            for (int sequence = 1; sequence <= 100; sequence++) {
                events.appendStroke(boardId, "maya", STROKE);
            }
            assertThat(events.appendClear(boardId, "maya", UUID.randomUUID())).hasValue(101L);
            assertThat(events.appendStroke(boardId, "maya", RED_LINE)).hasValue(102L);
        });
        AtomicReference<SseEmitter> emitter = captureSubscription(boardId);
        BlockingQueue<String> comments = new LinkedBlockingQueue<>();

        try (HttpClient editor = clientWithCookies(); HttpClient viewer = HttpClient.newHttpClient();
                BoardWatcher watcher = watcher(viewer, boardId);
                BoardWatcher.Subscription stream = watcher.connect(comments::add)) {
            stream.ready().get(5, TimeUnit.SECONDS);
            assertWatcherState(watcher, 102, RED_LINE);

            jdbc.update("DELETE FROM whiteboard.board_memberships WHERE board_id = ? AND account_id = (SELECT id FROM whiteboard.accounts WHERE username = 'lee')", boardId);
            assertThatThrownBy(() -> watcher.periodicCheck().get(5, TimeUnit.SECONDS))
                    .hasCauseInstanceOf(IOException.class).hasRootCauseMessage("Board catch-up returned HTTP 403");
            assertWatcherState(watcher, 102, RED_LINE);
            addMember(boardId, "lee", "VIEWER");

            HttpResponse<String> saved = saveWithKey(editor, boardId, GREEN_LOOP, UUID.randomUUID().toString());
            assertThat(saved.statusCode()).isEqualTo(201);
            JSONAssert.assertEquals("{\"sequence\":103}", saved.body(), JSONCompareMode.STRICT);
            assertStreamComment(emitter.get(), comments, "after-notice");
            assertWatcherState(watcher, 103, RED_LINE, GREEN_LOOP);
        }
    }

    @Test
    @Timeout(25)
    void watcherRecoversASubscriptionRaceAndReopensAtItsAppliedCursor() throws Exception {
        UUID boardId = createBoard();
        addMember(boardId, "lee", "VIEWER");
        AtomicBoolean firstSubscription = new AtomicBoolean(true);
        AtomicReference<SseEmitter> emitter = new AtomicReference<>();
        doAnswer(call -> {
            SseEmitter stream = (SseEmitter) call.callRealMethod();
            emitter.set(stream);
            if (firstSubscription.getAndSet(false)) {
                // Register the stream, then commit before the viewer can read its ready frame.
                assertThat(events.appendStroke(boardId, "maya", STROKE)).hasValue(1L);
            }
            return stream;
        }).when(boardUpdates).subscribe(eq(boardId), any());
        doNothing().when(boardUpdates).publishCommittedEvent(argThat(event -> event.boardId().equals(boardId)));
        BlockingQueue<String> comments = new LinkedBlockingQueue<>();

        try (HttpClient viewer = HttpClient.newHttpClient(); BoardWatcher watcher = watcher(viewer, boardId)) {
            try (BoardWatcher.Subscription stream = watcher.connect(comments::add)) {
                stream.ready().get(5, TimeUnit.SECONDS);
                assertWatcherState(watcher, 1, STROKE);
                assertThat(events.appendStroke(boardId, "maya", RED_LINE)).hasValue(2L);
                assertThat(events.appendStroke(boardId, "maya", GREEN_LOOP)).hasValue(3L);
                // The stream tells the watcher that work exists, even when notice order differs from commit order.
                for (long sequence : List.of(3L, 2L, 3L)) {
                    emitter.get().send(SseEmitter.event().id(Long.toString(sequence))
                            .name(BoardEvent.STROKE_ADDED).data("{}"));
                }
                assertStreamComment(emitter.get(), comments, "after-duplicate-notices");
                assertWatcherState(watcher, 3, STROKE, RED_LINE, GREEN_LOOP);
                emitter.get().complete();
                stream.ended().get(5, TimeUnit.SECONDS);
            }

            assertThat(events.appendStroke(boardId, "maya", GREEN_LOOP)).hasValue(4L);
            assertThat(events.appendStroke(boardId, "maya", RED_LINE)).hasValue(5L);
            assertWatcherState(watcher, 3, STROKE, RED_LINE, GREEN_LOOP);
            clearInvocations(events);
            try (BoardWatcher.Subscription stream = watcher.connect()) {
                stream.ready().get(5, TimeUnit.SECONDS);
                assertWatcherState(watcher, 5, STROKE, RED_LINE, GREEN_LOOP, GREEN_LOOP, RED_LINE);
                verify(events).findEventsAfter(boardId, "lee", 3L);
                assertBoardStrokes(viewer, loadBoardRequest(boardId, "lee", LEE_PASSWORD),
                        String.join(",", STROKE, RED_LINE, GREEN_LOOP, GREEN_LOOP, RED_LINE));
            }
        }
    }

    @Test
    @Timeout(20)
    void periodicCheckRecoversTheMissingFinalStrokeOnceWhileSseStaysOpen() throws Exception {
        UUID boardId = createBoard();
        addMember(boardId, "lee", "VIEWER");
        AtomicReference<SseEmitter> emitter = captureSubscription(boardId);
        ArgumentMatcher<BoardEvent> finalNotice = event -> event.boardId().equals(boardId)
                && event.sequence() == 1 && event.type().equals(BoardEvent.STROKE_ADDED);
        doNothing().when(boardUpdates).publishCommittedEvent(argThat(finalNotice));
        BlockingQueue<String> comments = new LinkedBlockingQueue<>();

        try (HttpClient editor = clientWithCookies(); HttpClient viewer = HttpClient.newHttpClient();
                BoardWatcher watcher = watcher(viewer, boardId);
                BoardWatcher.Subscription stream = watcher.connect(comments::add)) {
            stream.ready().get(5, TimeUnit.SECONDS);
            SseEmitter originalStream = emitter.get();
            HttpResponse<String> saved = saveWithKey(editor, boardId, STROKE, UUID.randomUUID().toString());
            assertThat(saved.statusCode()).isEqualTo(201);
            JSONAssert.assertEquals("{\"sequence\":1}", saved.body(), JSONCompareMode.STRICT);
            verify(boardUpdates).publishCommittedEvent(argThat(finalNotice));
            assertBoardStrokes(viewer, loadBoardRequest(boardId, "lee", LEE_PASSWORD), STROKE);

            assertStreamComment(originalStream, comments, "after-save");
            assertWatcherState(watcher, 0);
            verify(events).findEventsAfter(boardId, "lee", 0L);
            watcher.periodicCheck().get(5, TimeUnit.SECONDS);
            assertWatcherState(watcher, 1, STROKE);
            watcher.periodicCheck().get(5, TimeUnit.SECONDS);
            assertWatcherState(watcher, 1, STROKE);
            verify(events, times(2)).findEventsAfter(boardId, "lee", 0L);
            verify(events).findEventsAfter(boardId, "lee", 1L);
            assertStreamComment(originalStream, comments, "after-checks");
            assertThat(stream.ended()).isNotDone();
        }
    }

    @Test
    @Timeout(20)
    void scheduledCheckRecoversWithoutAnyNotice() throws Exception {
        UUID boardId = createBoard();
        addMember(boardId, "lee", "VIEWER");
        doNothing().when(boardUpdates).publishCommittedEvent(argThat(event -> event.boardId().equals(boardId)));

        try (HttpClient viewer = HttpClient.newHttpClient();
                BoardWatcher watcher = new BoardWatcher(viewer, URI.create(boardUrl(boardId)),
                        accessCookie("lee", LEE_PASSWORD));
                BoardWatcher.Subscription stream = watcher.connect()) {
            stream.ready().get(5, TimeUnit.SECONDS);
            assertThat(events.appendStroke(boardId, "maya", STROKE)).hasValue(1L);

            await().atMost(Duration.ofSeconds(8)).untilAsserted(() -> assertWatcherState(watcher, 1, STROKE));
        }
    }

    @Test
    @Timeout(30)
    @EnabledIfSystemProperty(named = "whiteboard.measureRecovery", matches = "true")
    void measuresMissedNoticeRecovery() throws Exception {
        try (HttpClient editor = clientWithCookies(); HttpClient viewer = HttpClient.newHttpClient()) {
            for (int offsetMillis : List.of(0, 400, 800, 1200, 1600)) {
                UUID boardId = createBoard();
                addMember(boardId, "lee", "VIEWER");
                AtomicReference<SseEmitter> emitter = captureSubscription(boardId);
                AtomicLong suppressedAt = new AtomicLong();
                doAnswer(call -> {
                    suppressedAt.set(System.nanoTime());
                    return null;
                }).when(boardUpdates).publishCommittedEvent(argThat(event -> event.boardId().equals(boardId)
                        && event.sequence() == 1 && event.type().equals(BoardEvent.STROKE_ADDED)));
                BlockingQueue<String> comments = new LinkedBlockingQueue<>();

                try (BoardWatcher watcher = new BoardWatcher(viewer, URI.create(boardUrl(boardId)),
                        accessCookie("lee", LEE_PASSWORD));
                        BoardWatcher.Subscription stream = watcher.connect(comments::add)) {
                    stream.ready().get(5, TimeUnit.SECONDS);
                    SseEmitter originalStream = emitter.get();
                    TimeUnit.MILLISECONDS.sleep(offsetMillis);
                    var saved = saveWithKey(editor, boardId, STROKE, UUID.randomUUID().toString());
                    assertThat(saved.statusCode()).isEqualTo(201);
                    assertThat(suppressedAt.get()).isNotZero();

                    await().pollInterval(Duration.ofMillis(5)).atMost(Duration.ofSeconds(5)).until(
                            () -> watcher.state().get(5, TimeUnit.SECONDS).cursor() == 1);
                    long elapsed = System.nanoTime() - suppressedAt.get();
                    assertWatcherState(watcher, 1, STROKE);
                    assertStreamComment(originalStream, comments, "after-recovery");
                    assertThat(stream.ended()).isNotDone();
                    System.out.printf(Locale.ROOT, "P5-D4 missed notice offset_ms=%d recovery_ms=%.3f%n",
                            offsetMillis, elapsed / 1_000_000.0);
                }
            }
        }
    }

    private BoardWatcher watcher(HttpClient client, UUID boardId) {
        return new BoardWatcher(client, URI.create(boardUrl(boardId)), accessCookie("lee", LEE_PASSWORD), false);
    }

    private AtomicReference<SseEmitter> captureSubscription(UUID boardId) throws IOException {
        AtomicReference<SseEmitter> emitter = new AtomicReference<>();
        doAnswer(call -> {
            SseEmitter stream = (SseEmitter) call.callRealMethod();
            emitter.set(stream);
            return stream;
        }).when(boardUpdates).subscribe(eq(boardId), any());
        return emitter;
    }

    private void assertStreamComment(SseEmitter emitter, BlockingQueue<String> comments, String marker)
            throws IOException, InterruptedException {
        // The reader sees all earlier SSE frames before receiving this comment.
        emitter.send(SseEmitter.event().comment(marker));
        assertThat(comments.poll(5, TimeUnit.SECONDS)).isEqualTo(marker);
    }

    private void assertWatcherState(BoardWatcher watcher, long cursor, String... strokes) throws Exception {
        BoardWatcher.State state = watcher.state().get(5, TimeUnit.SECONDS);
        assertThat(state.cursor()).isEqualTo(cursor);
        JSONAssert.assertEquals("[" + String.join(",", strokes) + "]", state.strokes().toString(),
                JSONCompareMode.STRICT);
    }

    @Test
    @Timeout(15)
    void requiresBoardMembershipToSubscribe() throws Exception {
        UUID boardId = createBoard();

        try (HttpClient client = HttpClient.newHttpClient()) {
            HttpResponse.BodyHandler<Void> discard = HttpResponse.BodyHandlers.discarding();
            HttpRequest signedIn = boardUpdatesRequest(boardId)
                    .header("Cookie", accessCookie("lee", LEE_PASSWORD)).build();
            assertThat(client.send(signedIn, discard).statusCode()).as("nonmember subscription").isEqualTo(403);
            assertThat(client.send(boardUpdatesRequest(boardId).build(), discard).statusCode())
                    .as("anonymous subscription").isEqualTo(401);
        }
    }

    private List<String> readEvent(Iterator<String> lines) {
        List<String> event = new ArrayList<>();
        while (lines.hasNext()) {
            String line = lines.next();
            if (line.isEmpty()) {
                return event;
            }
            event.add(line);
        }
        throw new AssertionError("Board stream ended before the next event");
    }

    private HttpRequest.Builder boardUpdatesRequest(UUID boardId) {
        return HttpRequest.newBuilder(URI.create(boardUrl(boardId) + "/events"))
                .header("Accept", "text/event-stream").timeout(Duration.ofSeconds(5)).GET();
    }

    private UUID createBoard() {
        UUID boardId = UUID.randomUUID();
        jdbc.update("INSERT INTO whiteboard.boards (id) VALUES (?)", boardId);
        addMember(boardId, "maya", "EDITOR");
        return boardId;
    }

    private void addMember(UUID boardId, String username, String role) {
        jdbc.update("""
                INSERT INTO whiteboard.board_memberships (board_id, account_id, role)
                SELECT ?, id, ? FROM whiteboard.accounts WHERE username = ?
                """, boardId, role, username);
    }

    private HttpClient clientWithCookies() {
        return HttpClient.newBuilder().cookieHandler(new CookieManager()).build();
    }

    private String loadCsrfToken(HttpClient client, UUID boardId, String username, String password)
            throws IOException, InterruptedException {
        HttpResponse<Void> response = client.send(loadBoardRequest(boardId, username, password),
                HttpResponse.BodyHandlers.discarding());
        assertThat(response.statusCode()).as("board load for CSRF token").isEqualTo(200);
        return response.headers().firstValue(CSRF_HEADER).orElseThrow();
    }

    private HttpRequest saveStrokeRequest(UUID boardId, String stroke, String csrfToken) {
        return strokeRequest(boardId, stroke)
                .header("Cookie", accessCookie("maya", MAYA_PASSWORD))
                .header(CSRF_HEADER, csrfToken).build();
    }

    private HttpResponse<String> saveWithKey(HttpClient editor, UUID boardId, String stroke, String key)
            throws IOException, InterruptedException {
        String token = loadCsrfToken(editor, boardId, "maya", MAYA_PASSWORD);
        HttpRequest request = strokeRequest(boardId, stroke)
                .header("Cookie", accessCookie("maya", MAYA_PASSWORD))
                .header(CSRF_HEADER, token).header("Idempotency-Key", key).build();
        return editor.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private HttpRequest.Builder strokeRequest(UUID boardId, String stroke) {
        return HttpRequest.newBuilder(URI.create(boardUrl(boardId) + "/strokes"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(stroke));
    }

    private HttpResponse<String> clearWithKey(HttpClient client, UUID boardId, String username, String password, String key)
            throws IOException, InterruptedException {
        String token = loadCsrfToken(client, boardId, username, password);
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(boardUrl(boardId) + "/clear"))
                .header("Cookie", accessCookie(username, password))
                .header(CSRF_HEADER, token).POST(HttpRequest.BodyPublishers.noBody());
        if (key != null) {
            request.header("Idempotency-Key", key);
        }
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpRequest forkRequest(UUID boardId, String body, String username, String password, String csrfToken) {
        return HttpRequest.newBuilder(URI.create(boardUrl(boardId) + "/forks"))
                .header("Content-Type", "application/json")
                .header("Cookie", accessCookie(username, password))
                .header(CSRF_HEADER, csrfToken)
                .POST(HttpRequest.BodyPublishers.ofString(body)).build();
    }

    private UUID createdForkId(HttpResponse<String> response) throws JSONException {
        assertThat(response.statusCode()).as("create fork HTTP status").isEqualTo(201);
        String location = response.headers().firstValue("Location").orElseThrow();
        assertThat(location).startsWith("/boards/");
        UUID fork = UUID.fromString(location.substring("/boards/".length()));
        JSONAssert.assertEquals("{\"boardId\":\"%s\"}".formatted(fork), response.body(), JSONCompareMode.STRICT);
        return fork;
    }

    private HttpRequest loadBoardRequest(UUID boardId) {
        return loadBoardRequest(boardId, "maya", MAYA_PASSWORD);
    }

    private HttpRequest loadBoardAtSequence(UUID boardId, String sequence) {
        return loadBoardAtSequence(boardId, sequence, "maya", MAYA_PASSWORD);
    }

    private HttpRequest loadBoardAtSequence(UUID boardId, String sequence, String username, String password) {
        return HttpRequest.newBuilder(URI.create(boardUrl(boardId) + "?atSequence=" + sequence))
                .header("Cookie", accessCookie(username, password)).GET().build();
    }

    private String strokeOnlyView(String response) {
        ObjectNode board = (ObjectNode) JsonMapper.builder().build().readTree(response);
        assertThat(board.path("shapes").isArray()).isTrue();
        board.remove("shapes");
        return board.toString();
    }

    private void assertBoardStrokes(HttpClient reader, HttpRequest request, String expectedStrokes)
            throws IOException, InterruptedException, JSONException {
        HttpResponse<String> response = reader.send(request, HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).as("board load at %s", request.uri()).isEqualTo(200);
        JSONAssert.assertEquals("{\"strokes\":[%s]}".formatted(expectedStrokes),
                response.body(), JSONCompareMode.STRICT_ORDER);
    }

    private HttpRequest loadBoardRequest(UUID boardId, String username, String password) {
        return boardRequest(boardId).header("Cookie", accessCookie(username, password)).GET().build();
    }

    private String accessCookie(String username, String password) {
        return accounts.accessCookie(URI.create("http://localhost:" + port), username, password);
    }

    private HttpRequest.Builder boardRequest(UUID boardId) {
        return HttpRequest.newBuilder(URI.create(boardUrl(boardId)));
    }

    private String boardUrl(UUID boardId) {
        return "http://localhost:" + port + "/boards/" + boardId;
    }
}
