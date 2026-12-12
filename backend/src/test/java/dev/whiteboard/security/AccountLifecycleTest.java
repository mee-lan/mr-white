package dev.whiteboard.security;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import dev.whiteboard.support.PostgreSqlTestConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.json.JsonMapper;

import static dev.whiteboard.support.AccountTestClient.cookie;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "whiteboard.auth.access-seconds=4"
})
@Import(PostgreSqlTestConfiguration.class)
class AccountLifecycleTest {

    private static final String PASSWORD = "winter mist across the lake";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void exposesCsrfBootstrapForSignedOutClients() throws Exception {
        try (HttpClient client = HttpClient.newHttpClient()) {
            var response = client.send(request("/csrf").GET().build(), HttpResponse.BodyHandlers.discarding());
            assertThat(response.statusCode()).isEqualTo(204);
            assertThat(response.headers().firstValue("X-CSRF-TOKEN")).isPresent();
        }
    }

    @Test
    void registersAndIssuesHttpOnlyCookiesAfterCheckingCredentials() throws Exception {
        try (HttpClient client = HttpClient.newHttpClient()) {
            String username = newUsername();
            var csrf = csrf(client);
            var body = credentials(username, PASSWORD);
            assertThat(client.send(request("/register").header("Content-Type", "application/json").POST(body).build(),
                    HttpResponse.BodyHandlers.discarding()).statusCode()).isEqualTo(403);
            assertThat(call(client, csrf, "/register", "", credentials(username, "correcthorsebatterystaple")).statusCode())
                    .isEqualTo(400);
            assertThat(call(client, csrf, "/register", "", credentials("maya", PASSWORD)).statusCode()).isEqualTo(409);
            assertThat(call(client, csrf, "/register", "", credentials(username, PASSWORD)).statusCode()).isEqualTo(201);
            assertThat(call(client, csrf, "/register", "", credentials(username, PASSWORD)).statusCode()).isEqualTo(409);
            assertThat(jdbc.queryForObject("SELECT password_hash FROM whiteboard.accounts WHERE username = ?",
                    String.class, username)).startsWith("$argon2id$").doesNotContain(PASSWORD);
            assertThat(call(client, csrf, "/login", "", credentials(username, "incorrect")).statusCode()).isEqualTo(401);
            var login = call(client, csrf, "/login", "", credentials(username, PASSWORD));
            assertThat(login.statusCode()).isEqualTo(204);
            assertThat(login.headers().allValues("Set-Cookie")).hasSize(2)
                    .allSatisfy(cookie -> assertThat(cookie).contains("HttpOnly", "Secure", "SameSite=Lax"))
                    .anySatisfy(cookie -> assertThat(cookie).contains("WB_REFRESH=", "Path=/auth"));
            String jwt = cookie(login, "WB_ACCESS");
            assertThat(jwt.substring("WB_ACCESS=".length()).split("\\.")).hasSize(3);
            assertThat(me(client, jwt).body()).contains(username);
            assertThat(me(client, jwt.substring(0, jwt.length() - 6) + "000000").statusCode()).isEqualTo(401);
        }
    }

    @Test
    void refreshSurvivesAccessExpiryAndReplayRevokesRenewal() throws Exception {
        try (HttpClient client = HttpClient.newHttpClient()) {
            var csrf = csrf(client);
            var first = registerAndLogin(client, csrf);
            String access = cookie(first, "WB_ACCESS");
            String original = cookie(first, "WB_REFRESH");
            assertThat(me(client, access).statusCode()).isEqualTo(200);
            await().atMost(Duration.ofSeconds(6)).until(() -> me(client, access).statusCode() == 401);

            var second = call(client, csrf, "/refresh", original, HttpRequest.BodyPublishers.noBody());
            assertThat(second.statusCode()).isEqualTo(204);
            String successor = cookie(second, "WB_REFRESH");
            String secondAccess = cookie(second, "WB_ACCESS");
            assertThat(successor).isNotEqualTo(original);
            assertThat(me(client, secondAccess).statusCode()).isEqualTo(200);
            assertThat(call(client, csrf, "/refresh", original, HttpRequest.BodyPublishers.noBody()).statusCode())
                    .isEqualTo(401);
            assertThat(me(client, secondAccess).statusCode()).isEqualTo(200);
            assertThat(call(client, csrf, "/refresh", successor, HttpRequest.BodyPublishers.noBody()).statusCode())
                    .isEqualTo(401);
        }
    }

    @Test
    void simultaneousRefreshesHaveOneWinnerAndRevokeOnReuse() throws Exception {
        try (HttpClient client = HttpClient.newHttpClient()) {
            var csrf = csrf(client);
            var first = registerAndLogin(client, csrf);
            String refresh = cookie(first, "WB_REFRESH");
            var request = post(csrf, "/refresh", refresh, HttpRequest.BodyPublishers.noBody());
            var a = client.sendAsync(request, HttpResponse.BodyHandlers.discarding());
            var b = client.sendAsync(request, HttpResponse.BodyHandlers.discarding());
            var results = List.of(a.get(5, TimeUnit.SECONDS), b.get(5, TimeUnit.SECONDS));
            assertThat(results.stream().map(HttpResponse::statusCode)).containsExactlyInAnyOrder(204, 401);
            var winner = results.stream().filter(result -> result.statusCode() == 204).findFirst().orElseThrow();
            assertThat(me(client, cookie(winner, "WB_ACCESS")).statusCode()).isEqualTo(200);
            assertThat(call(client, csrf, "/refresh", cookie(winner, "WB_REFRESH"), HttpRequest.BodyPublishers.noBody())
                    .statusCode()).isEqualTo(401);
            assertThat(jdbc.queryForObject("""
                    SELECT count(*) FROM whiteboard.refresh_tokens
                    WHERE session_id = (SELECT session_id FROM whiteboard.refresh_tokens WHERE digest = sha256(?::bytea))
                    """, Long.class, refresh.substring("WB_REFRESH=".length()))).isEqualTo(2L);
        }
    }

    @Test
    void logoutWithoutAnAccessCookieRevokesRefreshButLeavesTheJwtValid() throws Exception {
        try (HttpClient client = HttpClient.newHttpClient()) {
            var csrf = csrf(client);
            var expired = registerAndLogin(client, csrf);
            String refresh = cookie(expired, "WB_REFRESH");
            jdbc.update("""
                    UPDATE whiteboard.account_sessions SET expires_at = now() - interval '1 second'
                    WHERE id = (SELECT session_id FROM whiteboard.refresh_tokens WHERE digest = sha256(?::bytea))
                    """, refresh.substring("WB_REFRESH=".length()));
            assertThat(call(client, csrf, "/refresh", refresh, HttpRequest.BodyPublishers.noBody()).statusCode())
                    .isEqualTo(401);

            var active = registerAndLogin(client, csrf);
            String nextRefresh = cookie(active, "WB_REFRESH");
            var logout = call(client, csrf, "/logout", nextRefresh, HttpRequest.BodyPublishers.noBody());
            assertThat(logout.statusCode()).isEqualTo(204);
            assertThat(logout.headers().allValues("Set-Cookie")).hasSize(2)
                    .allSatisfy(cookie -> assertThat(cookie).contains("Max-Age=0"));
            assertThat(me(client, cookie(active, "WB_ACCESS")).statusCode()).isEqualTo(200);
            assertThat(call(client, csrf, "/refresh", nextRefresh, HttpRequest.BodyPublishers.noBody()).statusCode())
                    .isEqualTo(401);
        }
    }

    private HttpResponse<Void> registerAndLogin(HttpClient client, Csrf csrf) throws Exception {
        var body = credentials(newUsername(), PASSWORD);
        assertThat(call(client, csrf, "/register", "", body).statusCode()).isEqualTo(201);
        var login = call(client, csrf, "/login", "", body);
        assertThat(login.statusCode()).isEqualTo(204);
        return login;
    }

    private static String newUsername() {
        return "user-" + UUID.randomUUID().toString().substring(0, 12);
    }

    private static HttpRequest.BodyPublisher credentials(String username, String password) {
        return HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(Map.of("username", username, "password", password)));
    }

    private HttpResponse<String> me(HttpClient client, String access) throws Exception {
        return client.send(request("/me").header("Cookie", access).GET().build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<Void> call(HttpClient client, Csrf csrf, String path, String cookie, HttpRequest.BodyPublisher body)
            throws Exception {
        return client.send(post(csrf, path, cookie, body), HttpResponse.BodyHandlers.discarding());
    }

    private HttpRequest post(Csrf csrf, String path, String cookie, HttpRequest.BodyPublisher body) {
        String cookies = cookie.isEmpty() ? csrf.cookie() : cookie + "; " + csrf.cookie();
        return request(path).header("Cookie", cookies).header("X-CSRF-TOKEN", csrf.header())
                .header("Content-Type", "application/json").POST(body).build();
    }

    private Csrf csrf(HttpClient client) throws Exception {
        var response = client.send(request("/csrf").GET().build(), HttpResponse.BodyHandlers.discarding());
        return new Csrf(cookie(response, "WB_CSRF"), response.headers().firstValue("X-CSRF-TOKEN").orElseThrow());
    }

    private HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/auth" + path))
                .timeout(Duration.ofSeconds(5));
    }

    private record Csrf(String cookie, String header) {
    }
}
