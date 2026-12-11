package dev.whiteboard.board;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import dev.whiteboard.support.AccountTestClient;
import dev.whiteboard.support.PostgreSqlTestConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static dev.whiteboard.support.AccountTestClient.cookie;
import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "whiteboard.auth.provision-demo=true",
        "WHITEBOARD_MAYA_PASSWORD=" + StrokeSaveReloadTest.MAYA_PASSWORD,
        "WHITEBOARD_LEE_PASSWORD=" + StrokeSaveReloadTest.LEE_PASSWORD
})
@Import(PostgreSqlTestConfiguration.class)
class BoardManagementTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String STROKE = """
            {"points":[{"x":1,"y":2},{"x":3,"y":4}],"color":"#123456","width":3}
            """;
    private static final String LINK = """
            {"kind":"LINK","role":"VIEWER"}
            """;
    private final AccountTestClient accounts = new AccountTestClient();

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void signedInAccountCanListItsBoards() throws Exception {
        try (HttpClient client = HttpClient.newHttpClient()) {
            assertThat(read(client, "/boards", "").statusCode()).isEqualTo(401);
            assertThat(body(read(client, "/boards", maya())).isArray()).isTrue();
        }
    }

    @Test
    void namedInvitationGivesOnlyItsRecipientAccessAndAnEditorCanShareTheirFork() throws Exception {
        try (HttpClient client = HttpClient.newHttpClient()) {
            var csrf = csrf(client);
            String maya = maya();
            String lee = accounts.accessCookie(uri("/boards"), "lee", StrokeSaveReloadTest.LEE_PASSWORD);
            String guest = register(client, csrf);
            String board = createBoard(client, csrf, maya, "Planning canvas");
            String path = "/boards/" + board;

            assertThat(body(read(client, "/boards", maya)).toString()).contains(board, "Planning canvas", "OWNER");
            assertThat(body(read(client, "/boards", lee)).toString()).doesNotContain(board);
            assertThat(read(client, path, lee).statusCode()).isEqualTo(403);
            assertThat(write(client, csrf, path + "/invitations", "POST", maya,
                    "{\"kind\":\"LINK\",\"role\":\"OWNER\"}").statusCode()).isEqualTo(400);

            var invitation = write(client, csrf, path + "/invitations", "POST", maya,
                    "{\"kind\":\"USERNAME\",\"username\":\"lee\",\"role\":\"EDITOR\"}");
            assertThat(invitation.statusCode()).isEqualTo(201);
            String id = body(invitation).path("invitationId").asString();
            assertThat(body(invitation).path("code").isNull()).isTrue();
            String accept = "/boards/invitations/" + id + "/accept";
            assertThat(body(read(client, "/boards/invitations", lee)).toString()).contains(id, "EDITOR");
            assertThat(body(read(client, "/boards/invitations", guest)).toString()).doesNotContain(id);
            assertThat(write(client, csrf, accept, "POST", guest, null).statusCode()).isEqualTo(404);
            assertThat(write(client, csrf, accept, "POST", lee, null).statusCode()).isEqualTo(200);
            assertThat(write(client, csrf, accept, "POST", lee, null).statusCode()).isEqualTo(404);
            assertThat(body(read(client, path, lee)).path("role").asString()).isEqualTo("EDITOR");
            assertThat(read(client, path + "/members", lee).statusCode()).isEqualTo(403);
            assertThat(write(client, csrf, path + "/invitations", "POST", lee, LINK).statusCode()).isEqualTo(403);

            assertThat(write(client, csrf, path + "/strokes", "POST", maya, STROKE).statusCode()).isEqualTo(201);
            var fork = write(client, csrf, path + "/forks", "POST", lee, "{\"atSequence\":1}");
            assertThat(fork.statusCode()).isEqualTo(201);
            String child = "/boards/" + body(fork).path("boardId").asString();
            assertThat(body(read(client, child, lee)).path("role").asString()).isEqualTo("OWNER");
            var share = write(client, csrf, child + "/invitations", "POST", lee, LINK);
            assertThat(share.statusCode()).isEqualTo(201);
            assertThat(write(client, csrf, "/boards/invitations/redeem", "POST", guest,
                    code(body(share))).statusCode()).isEqualTo(200);

            var childView = body(read(client, child, guest));
            assertThat(childView.path("role").asString()).isEqualTo("VIEWER");
            assertThat(childView.path("strokes").size()).isEqualTo(1);
            assertThat(childView.path("parentBoardId").isNull()).isTrue();
            assertThat(read(client, path, guest).statusCode()).isEqualTo(403);

            JsonNode members = body(read(client, path + "/members", maya));
            String editorId = members.get(0).path("accountId").asString();
            String ownerId = members.get(1).path("accountId").asString();
            assertThat(members.get(0).path("username").asString()).isEqualTo("lee");
            assertThat(members.get(1).path("username").asString()).isEqualTo("maya");
            assertThat(write(client, csrf, path + "/members/" + ownerId, "DELETE", maya, null).statusCode()).isEqualTo(409);
            assertThat(write(client, csrf, path + "/members/" + editorId, "PATCH", maya,
                    "{\"role\":\"VIEWER\"}").statusCode()).isEqualTo(204);
            var caughtUp = read(client, path + "/catch-up?afterSequence=1", lee);
            assertThat(caughtUp.headers().firstValue("X-BOARD-ROLE")).contains("VIEWER");
            assertThat(write(client, csrf, path + "/strokes", "POST", lee, STROKE).statusCode()).isEqualTo(403);
            assertThat(write(client, csrf, path + "/forks", "POST", lee, "{\"atSequence\":1}").statusCode()).isEqualTo(403);
            assertThat(write(client, csrf, path + "/members/" + editorId, "DELETE", maya, null).statusCode()).isEqualTo(204);
            assertThat(read(client, path + "/catch-up?afterSequence=1", lee).statusCode()).isEqualTo(403);
            assertThat(read(client, path + "/events", lee).statusCode()).isEqualTo(403);
        }
    }

    @Test
    void shareLinkHasOneWinnerAndExpiredOrRevokedLinksCannotBeRedeemed() throws Exception {
        try (HttpClient client = HttpClient.newHttpClient()) {
            var csrf = csrf(client);
            String maya = maya();
            String alpha = register(client, csrf);
            String bravo = register(client, csrf);
            String board = createBoard(client, csrf, maya, "Share test");
            String path = "/boards/" + board;
            String invites = path + "/invitations";
            String redeem = "/boards/invitations/redeem";

            var single = body(write(client, csrf, invites, "POST", maya, LINK));
            String secret = single.path("code").asString();
            assertThat(secret).hasSize(43);
            assertThat(body(read(client, invites, maya)).toString()).doesNotContain(secret);
            assertThat(write(client, csrf, redeem, "POST", maya, code(single)).statusCode()).isEqualTo(200);
            assertThat(body(read(client, path, maya)).path("role").asString()).isEqualTo("OWNER");
            var a = client.sendAsync(request(csrf, redeem, "POST", alpha, code(single)), HttpResponse.BodyHandlers.ofString());
            var b = client.sendAsync(request(csrf, redeem, "POST", bravo, code(single)), HttpResponse.BodyHandlers.ofString());
            int aStatus = a.get(5, TimeUnit.SECONDS).statusCode();
            int bStatus = b.get(5, TimeUnit.SECONDS).statusCode();
            assertThat(new int[]{aStatus, bStatus}).containsExactlyInAnyOrder(200, 404);
            assertThat(body(read(client, path + "/members", maya)).size()).isEqualTo(2);

            var expired = body(write(client, csrf, invites, "POST", maya, LINK));
            jdbc.update("UPDATE whiteboard.board_invitations SET expires_at = now() - interval '1 second' WHERE id = ?",
                    UUID.fromString(expired.path("invitationId").asString()));
            assertThat(write(client, csrf, redeem, "POST", bravo, code(expired)).statusCode()).isEqualTo(404);
            var revoked = body(write(client, csrf, invites, "POST", maya, LINK));
            assertThat(write(client, csrf, invites + "/" + revoked.path("invitationId").asString(), "DELETE", maya, null)
                    .statusCode()).isEqualTo(204);
            assertThat(write(client, csrf, redeem, "POST", bravo, code(revoked)).statusCode()).isEqualTo(404);
        }
    }

    private String maya() {
        return accounts.accessCookie(uri("/boards"), "maya", StrokeSaveReloadTest.MAYA_PASSWORD);
    }

    private String register(HttpClient client, Csrf csrf) throws Exception {
        String username = "guest-" + UUID.randomUUID().toString().substring(0, 12);
        String password = "colour spills across the paper";
        assertThat(write(client, csrf, "/auth/register", "POST", "",
                JSON.writeValueAsString(Map.of("username", username, "password", password))).statusCode()).isEqualTo(201);
        return accounts.accessCookie(uri("/boards"), username, password);
    }

    private String createBoard(HttpClient client, Csrf csrf, String access, String name) throws Exception {
        var result = write(client, csrf, "/boards", "POST", access, JSON.writeValueAsString(Map.of("name", name)));
        assertThat(result.statusCode()).as("create board").isEqualTo(201);
        assertThat(body(result).path("role").asString()).isEqualTo("OWNER");
        return body(result).path("boardId").asString();
    }

    private String code(JsonNode invite) {
        return JSON.writeValueAsString(Map.of("code", invite.path("code").asString()));
    }

    private JsonNode body(HttpResponse<String> response) {
        return JSON.readTree(response.body());
    }

    private HttpResponse<String> read(HttpClient client, String path, String access) throws Exception {
        var request = HttpRequest.newBuilder(uri(path)).timeout(Duration.ofSeconds(5));
        if (!access.isEmpty()) {
            request.header("Cookie", access);
        }
        return client.send(request.GET().build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> write(HttpClient client, Csrf csrf, String path, String method, String access, String body)
            throws Exception {
        return client.send(request(csrf, path, method, access, body), HttpResponse.BodyHandlers.ofString());
    }

    private HttpRequest request(Csrf csrf, String path, String method, String access, String body) {
        return HttpRequest.newBuilder(uri(path)).timeout(Duration.ofSeconds(5))
                .header("Cookie", access.isEmpty() ? csrf.cookie() : access + "; " + csrf.cookie())
                .header("X-CSRF-TOKEN", csrf.header())
                .header("Content-Type", "application/json")
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body))
                .build();
    }

    private Csrf csrf(HttpClient client) throws Exception {
        var response = read(client, "/auth/csrf", "");
        return new Csrf(cookie(response, "WB_CSRF"), response.headers().firstValue("X-CSRF-TOKEN").orElseThrow());
    }

    private URI uri(String path) {
        return URI.create("http://localhost:" + port + path);
    }

    private record Csrf(String cookie, String header) {
    }
}
