package dev.whiteboard;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.skyscreamer.jsonassert.JSONAssert;
import org.skyscreamer.jsonassert.JSONCompareMode;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(PostgreSqlStartupTest.Containers.class)
class StrokeSaveReloadTest {

    @LocalServerPort
    private int port;

    @Test
    void reloadsOneStrokeWithItsOriginalPointsColorAndThickness() throws Exception {
        UUID boardId = UUID.randomUUID();
        String boardUrl = "http://localhost:" + port + "/boards/" + boardId;
        String stroke = """
                {
                  "points": [{"x": 10, "y": 10}, {"x": 10, "y": 30}, {"x": 40, "y": 30}],
                  "color": "#0000ff",
                  "width": 4
                }
                """;

        HttpRequest saveStroke = HttpRequest.newBuilder(URI.create(boardUrl + "/strokes"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(stroke))
                .build();
        HttpRequest loadBoard = HttpRequest.newBuilder(URI.create(boardUrl)).GET().build();

        try (HttpClient editor = HttpClient.newHttpClient();
                HttpClient freshReader = HttpClient.newHttpClient()) {
            HttpResponse<String> saveResponse = editor.send(saveStroke, HttpResponse.BodyHandlers.ofString());
            assertThat(saveResponse.statusCode()).as("save stroke HTTP status").isBetween(200, 299);

            HttpResponse<String> boardResponse = freshReader.send(loadBoard, HttpResponse.BodyHandlers.ofString());
            assertThat(boardResponse.statusCode()).as("load board HTTP status").isEqualTo(200);
            // Check point order while allowing extra response fields.
            JSONAssert.assertEquals("{\"strokes\":[%s]}".formatted(stroke),
                    boardResponse.body(), JSONCompareMode.STRICT_ORDER);
        }
    }
}
