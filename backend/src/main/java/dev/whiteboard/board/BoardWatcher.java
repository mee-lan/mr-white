package dev.whiteboard.board;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Follows one board through HTTP and SSE. Keep the watcher when reopening a subscription to retain its cursor.
 */
public final class BoardWatcher implements AutoCloseable {

    private static final System.Logger LOG = System.getLogger(BoardWatcher.class.getName());
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(5);

    private final HttpClient client;
    private final String boardPath;
    private final String accessCookie;
    private final JsonMapper json = JsonMapper.builder().build();
    private final ScheduledExecutorService worker = Executors.newSingleThreadScheduledExecutor();
    private final BoardDrawing drawing = new BoardDrawing();
    private volatile URI boardUri;
    private long cursor;
    private CompletableFuture<Void> queuedCheck;

    public BoardWatcher(HttpClient client, URI boardUri, String accessCookie) {
        this(client, boardUri, accessCookie, true);
    }

    BoardWatcher(HttpClient client, URI boardUri, String accessCookie, boolean scheduleChecks) {
        this.client = client;
        this.boardUri = boardUri;
        this.boardPath = boardUri.getRawPath();
        this.accessCookie = accessCookie;
        if (scheduleChecks) {
            worker.scheduleWithFixedDelay(this::periodicCheck, 2, 2, TimeUnit.SECONDS);
        }
    }

    /** Open the stream and close the returned subscription before reopening it or closing the watcher. */
    public Subscription connect() throws IOException, InterruptedException {
        return connect(comment -> { });
    }

    Subscription connect(Consumer<String> onComment) throws IOException, InterruptedException {
        URI endpoint = boardUri;
        InputStream body = openStream(endpoint);
        if (!endpoint.equals(boardUri)) {
            body.close();
            throw new IOException("Board instance changed while opening the stream");
        }
        return new Subscription(body, endpoint, onComment);
    }

    /**
     * After closing the old subscription, open a trusted alternate URL for the same board.
     * A successful switch keeps the cursor and drawing. Await the returned subscription's ready check for recovery.
     */
    public synchronized CompletableFuture<Subscription> reconnectTo(URI destination) {
        if (destination == null
                || (!"http".equalsIgnoreCase(destination.getScheme()) && !"https".equalsIgnoreCase(destination.getScheme()))
                || destination.getHost() == null || destination.getRawUserInfo() != null
                || destination.getRawQuery() != null || destination.getRawFragment() != null
                || !destination.getRawPath().equals(boardPath)) {
            throw new IllegalArgumentException("Failover requires an HTTP URL for the same board path");
        }
        if (worker.isShutdown()) {
            return CompletableFuture.failedFuture(new IllegalStateException("Board watcher is closed"));
        }
        // The worker completes any in-progress catch-up before moving both HTTP and SSE to the new instance.
        return CompletableFuture.supplyAsync(() -> {
            try {
                InputStream body = openStream(destination);
                synchronized (this) {
                    boardUri = destination;
                }
                return new Subscription(body, destination, comment -> { });
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new CompletionException(exception);
            } catch (IOException exception) {
                throw new CompletionException(exception);
            }
        }, worker);
    }

    private InputStream openStream(URI endpoint) throws IOException, InterruptedException {
        HttpResponse<InputStream> response = client.send(request(endpoint, "/events")
                .header("Accept", "text/event-stream").build(), HttpResponse.BodyHandlers.ofInputStream());
        if (response.statusCode() != 200) {
            response.body().close();
            throw new IOException("Board subscription returned HTTP " + response.statusCode());
        }
        return response.body();
    }

    /** Runs the same check as the periodic timer. The future completes when the check finishes. */
    public synchronized CompletableFuture<Void> periodicCheck() {
        if (worker.isShutdown()) {
            return CompletableFuture.failedFuture(new IllegalStateException("Board watcher is closed"));
        }
        if (queuedCheck == null) {
            CompletableFuture<Void> check = new CompletableFuture<>();
            queuedCheck = check;
            worker.execute(() -> runCheck(check));
        }
        return queuedCheck;
    }

    private synchronized CompletableFuture<Void> checkFrom(URI endpoint) {
        if (!endpoint.equals(boardUri)) {
            return CompletableFuture.failedFuture(new IOException("Board instance changed"));
        }
        return periodicCheck();
    }

    private void runCheck(CompletableFuture<Void> check) {
        synchronized (this) {
            // A trigger during this read can schedule one more pass.
            queuedCheck = null;
        }
        try {
            catchUp();
            check.complete(null);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            check.completeExceptionally(exception);
        } catch (IOException | RuntimeException exception) {
            LOG.log(System.Logger.Level.WARNING, "Board catch-up failed after sequence {0}: {1}",
                    cursor, exception.getMessage());
            check.completeExceptionally(exception);
        }
    }

    public CompletableFuture<State> state() {
        return CompletableFuture.supplyAsync(() -> {
            return new State(cursor, drawing.strokes().stream().<JsonNode>map(JsonNode::deepCopy).toList(),
                    drawing.shapes().stream().<JsonNode>map(json::valueToTree).toList());
        }, worker);
    }

    private void catchUp() throws IOException, InterruptedException {
        JsonNode page = fetchPage();
        // A busy board can advance between pages. Finish this pass at the head first observed.
        long target = readSequence(page.path("headSequence"));
        while (true) {
            applyPage(page, target);
            if (cursor == target) {
                return;
            }
            page = fetchPage();
        }
    }

    private JsonNode fetchPage() throws IOException, InterruptedException {
        HttpResponse<String> response = client.send(request(boardUri, "/catch-up?afterSequence=" + cursor)
                .header("Accept", "application/json").build(), HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) {
            throw new IOException("Board catch-up returned HTTP " + response.statusCode());
        }
        return json.readTree(response.body());
    }

    private void applyPage(JsonNode page, long target) throws IOException {
        long pageHead = readSequence(page.path("headSequence"));
        JsonNode events = page.path("events");
        if (pageHead < target || target < cursor || !events.isArray()) {
            throw new IOException("Invalid board catch-up page");
        }
        long start = cursor;
        for (JsonNode event : events) {
            long sequence = readSequence(event.path("sequence"));
            if (sequence > pageHead || sequence - 1 != cursor) {
                throw new IOException("Expected the next board event after sequence " + cursor);
            }
            if (sequence > target) {
                break;
            }
            applyEvent(event);
            cursor = sequence;
        }
        if (start == cursor && cursor < target) {
            throw new IOException("Empty board catch-up page before head " + target);
        }
    }

    private void applyEvent(JsonNode event) throws IOException {
        try {
            drawing.apply(event.path("sequence").asLong(), event.path("type").asString(),
                    event.path("schemaVersion").asInt(1), event.path("payload"));
        } catch (IllegalArgumentException exception) {
            throw new IOException("Invalid drawing event", exception);
        }
    }

    private long readSequence(JsonNode value) throws IOException {
        if (!value.isIntegralNumber() || !value.canConvertToLong() || value.asLong() < 0) {
            throw new IOException("Invalid board sequence");
        }
        return value.asLong();
    }

    private HttpRequest.Builder request(URI endpoint, String path) {
        return HttpRequest.newBuilder(URI.create(endpoint.toString() + path))
                .header("Cookie", accessCookie).timeout(REQUEST_TIMEOUT).GET();
    }

    @Override
    public void close() {
        synchronized (this) {
            worker.shutdown();
        }
        worker.close();
    }

    public record State(long cursor, List<JsonNode> strokes, List<JsonNode> shapes) {
    }

    public final class Subscription implements AutoCloseable {

        private final InputStream body;
        private final URI endpoint;
        private final CompletableFuture<Void> ready = new CompletableFuture<>();
        private final CompletableFuture<Void> ended = new CompletableFuture<>();

        private Subscription(InputStream body, URI endpoint, Consumer<String> onComment) {
            this.body = body;
            this.endpoint = endpoint;
            Thread.startVirtualThread(() -> readStream(onComment));
        }

        /** Completes after the catch-up triggered by the SSE ready frame. */
        public CompletableFuture<Void> ready() {
            return ready;
        }

        public CompletableFuture<Void> ended() {
            return ended;
        }

        private void readStream(Consumer<String> onComment) {
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(body, StandardCharsets.UTF_8))) {
                String event = "";
                boolean hasData = false;
                for (String line; (line = reader.readLine()) != null;) {
                    if (line.isEmpty()) {
                        if (hasData) {
                            onEvent(event);
                        }
                        event = "";
                        hasData = false;
                    } else if (line.startsWith("event:")) {
                        event = line.substring("event:".length()).stripLeading();
                    } else if (line.equals("data") || line.startsWith("data:")) {
                        hasData = true;
                    } else if (line.startsWith(":")) {
                        onComment.accept(line.substring(1));
                    }
                }
                ended.complete(null);
            } catch (IOException | RuntimeException exception) {
                ready.completeExceptionally(exception);
                ended.completeExceptionally(exception);
            } finally {
                ready.completeExceptionally(new IOException("Board stream ended before becoming ready"));
            }
        }

        private void onEvent(String event) {
            switch (event) {
                case "ready" -> checkFrom(endpoint).whenComplete((unused, failure) -> {
                    if (failure == null) {
                        ready.complete(null);
                    } else {
                        ready.completeExceptionally(failure);
                    }
                });
                case BoardEvent.STROKE_ADDED, BoardEvent.BOARD_CLEARED, BoardEvent.SHAPE_CREATED,
                            BoardEvent.SHAPE_MOVED, BoardEvent.SHAPE_DELETED,
                            BoardEvent.SHAPE_FILL_CHANGED, BoardEvent.SHAPE_ROTATED,
                            BoardEvent.ACTION_UNDONE, BoardEvent.ACTION_REDONE -> checkFrom(endpoint);
                default -> {
                    // Unknown stream frames do not trigger catch-up.
                }
            }
        }

        @Override
        public void close() throws IOException {
            body.close();
        }
    }
}
