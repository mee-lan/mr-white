package dev.whiteboard.support;

import java.io.IOException;
import java.net.HttpCookie;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

public final class AccountTestClient {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private final Map<List<String>, String> accessCookies = new ConcurrentHashMap<>();

    public String accessCookie(URI url, String username, String password) {
        String origin = url.getScheme() + "://" + url.getRawAuthority();
        return accessCookies.computeIfAbsent(List.of(origin, username),
                key -> cookie(login(url, username, password), "WB_ACCESS"));
    }

    public HttpResponse<Void> login(URI url, String username, String password) {
        String origin = url.getScheme() + "://" + url.getRawAuthority();
        try (HttpClient client = HttpClient.newHttpClient()) {
            var csrf = client.send(HttpRequest.newBuilder(URI.create(origin + "/auth/csrf")).GET().build(),
                    HttpResponse.BodyHandlers.discarding());
            assertThat(csrf.statusCode()).isEqualTo(204);
            var login = client.send(HttpRequest.newBuilder(URI.create(origin + "/auth/login"))
                    .header("Cookie", cookie(csrf, "WB_CSRF"))
                    .header("X-CSRF-TOKEN", csrf.headers().firstValue("X-CSRF-TOKEN").orElseThrow())
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(Map.of(
                            "username", username, "password", password))))
                    .build(), HttpResponse.BodyHandlers.discarding());
            assertThat(login.statusCode()).isEqualTo(204);
            return login;
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new AssertionError("Interrupted while signing in the fixture", exception);
        } catch (IOException exception) {
            throw new AssertionError("Could not sign in the fixture", exception);
        }
    }

    public static String cookie(HttpResponse<?> response, String name) {
        return response.headers().allValues("Set-Cookie").stream()
                .flatMap(header -> HttpCookie.parse(header).stream())
                .filter(cookie -> cookie.getName().equals(name)).findFirst()
                .map(cookie -> cookie.getName() + "=" + cookie.getValue()).orElseThrow();
    }
}
