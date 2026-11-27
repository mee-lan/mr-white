package dev.whiteboard.board;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.UUID;

import dev.whiteboard.support.PostgreSqlTestConfiguration;
import org.junit.jupiter.api.Test;
import org.skyscreamer.jsonassert.JSONAssert;
import org.skyscreamer.jsonassert.JSONCompareMode;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "WHITEBOARD_MAYA_PASSWORD=" + StrokeSaveReloadTest.MAYA_PASSWORD,
        "WHITEBOARD_LEE_PASSWORD=" + StrokeSaveReloadTest.LEE_PASSWORD
})
@Import(PostgreSqlTestConfiguration.class)
class StrokeSaveReloadTest {

    static final String MAYA_PASSWORD = "maya-test-password";
    static final String LEE_PASSWORD = "lee-test-password";

    private static final String STROKE = """
            {
              "points": [{"x": 10, "y": 10}, {"x": 10, "y": 30}, {"x": 40, "y": 30}],
              "color": "#0000ff",
              "width": 4
            }
            """;

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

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
            assertThat(reader.send(loadBoardRequest(boardId, "maya", LEE_PASSWORD), discard).statusCode())
                    .as("wrong password HTTP status").isEqualTo(401);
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
    void savesStrokeToAnExistingBoard() throws Exception {
        UUID boardId = createBoard();

        try (HttpClient editor = HttpClient.newHttpClient()) {
            HttpResponse<String> response = editor.send(saveStrokeRequest(boardId, STROKE),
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
    void rejectsAnUnknownBoardWithoutCreatingIt() throws Exception {
        UUID unknownBoard = UUID.randomUUID();

        try (HttpClient editor = HttpClient.newHttpClient()) {
            HttpResponse<Void> response = editor.send(saveStrokeRequest(unknownBoard, STROKE),
                    HttpResponse.BodyHandlers.discarding());
            assertThat(response.statusCode()).as("unknown board HTTP status").isEqualTo(404);
        }

        assertThat(jdbc.queryForObject("SELECT count(*) FROM whiteboard.boards WHERE id = ?",
                Long.class, unknownBoard)).isZero();
    }

    @Test
    void rejectsAnIncompleteStrokeWithoutAllocatingASequence() throws Exception {
        UUID boardId = createBoard();

        try (HttpClient editor = HttpClient.newHttpClient()) {
            HttpResponse<Void> response = editor.send(saveStrokeRequest(boardId, "{}"),
                    HttpResponse.BodyHandlers.discarding());
            assertThat(response.statusCode()).as("incomplete stroke HTTP status").isEqualTo(400);
        }

        assertThat(jdbc.queryForObject("SELECT last_sequence FROM whiteboard.boards WHERE id = ?",
                Long.class, boardId)).isZero();
    }

    @Test
    void reloadsOneStrokeWithItsOriginalPointsColorAndThickness() throws Exception {
        UUID boardId = createBoard();
        HttpRequest saveStroke = saveStrokeRequest(boardId, STROKE);

        try (HttpClient editor = HttpClient.newHttpClient();
                HttpClient freshReader = HttpClient.newHttpClient()) {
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
        String redLine = """
                {"points": [{"x": 1, "y": 2}, {"x": 3, "y": 4}], "color": "#ff0000", "width": 2}
                """;
        jdbc.update("""
                INSERT INTO whiteboard.board_events (board_id, sequence, event_type, payload)
                VALUES (?, 2, 'StrokeAdded', CAST(? AS jsonb)), (?, 1, 'StrokeAdded', CAST(? AS jsonb))
                """, boardId, redLine, boardId, STROKE);
        jdbc.update("UPDATE whiteboard.boards SET last_sequence = 2 WHERE id = ?", boardId);

        try (HttpClient reader = HttpClient.newHttpClient()) {
            HttpResponse<String> board = reader.send(loadBoardRequest(boardId), HttpResponse.BodyHandlers.ofString());
            assertThat(board.statusCode()).as("load persisted board HTTP status").isEqualTo(200);
            JSONAssert.assertEquals("{\"strokes\":[%s,%s]}".formatted(STROKE, redLine),
                    board.body(), JSONCompareMode.STRICT_ORDER);
        }
    }

    @Test
    void distinguishesAnEmptyBoardFromAnUnknownBoard() throws Exception {
        UUID boardId = createBoard();

        try (HttpClient reader = HttpClient.newHttpClient()) {
            HttpResponse<String> empty = reader.send(loadBoardRequest(boardId), HttpResponse.BodyHandlers.ofString());
            assertThat(empty.statusCode()).as("load empty board HTTP status").isEqualTo(200);
            JSONAssert.assertEquals("{\"strokes\":[]}", empty.body(), JSONCompareMode.STRICT_ORDER);

            HttpResponse<Void> unknown = reader.send(loadBoardRequest(UUID.randomUUID()),
                    HttpResponse.BodyHandlers.discarding());
            assertThat(unknown.statusCode()).as("load unknown board HTTP status").isEqualTo(404);
        }
    }

    private UUID createBoard() {
        UUID boardId = UUID.randomUUID();
        jdbc.update("INSERT INTO whiteboard.boards (id) VALUES (?)", boardId);
        addMember(boardId, "maya", "EDITOR");
        return boardId;
    }

    private void addMember(UUID boardId, String username, String role) {
        jdbc.update("INSERT INTO whiteboard.board_memberships (board_id, username, role) VALUES (?, ?, ?)",
                boardId, username, role);
    }

    private HttpRequest saveStrokeRequest(UUID boardId, String stroke) {
        return HttpRequest.newBuilder(URI.create(boardUrl(boardId) + "/strokes"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(stroke))
                .build();
    }

    private HttpRequest loadBoardRequest(UUID boardId) {
        return loadBoardRequest(boardId, "maya", MAYA_PASSWORD);
    }

    private HttpRequest loadBoardRequest(UUID boardId, String username, String password) {
        String credentials = Base64.getEncoder()
                .encodeToString((username + ":" + password).getBytes(StandardCharsets.UTF_8));
        return boardRequest(boardId).header("Authorization", "Basic " + credentials).GET().build();
    }

    private HttpRequest.Builder boardRequest(UUID boardId) {
        return HttpRequest.newBuilder(URI.create(boardUrl(boardId)));
    }

    private String boardUrl(UUID boardId) {
        return "http://localhost:" + port + "/boards/" + boardId;
    }
}
