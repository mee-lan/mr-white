package dev.whiteboard.operations;

import java.time.Duration;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.function.ToDoubleFunction;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.DistributionSummary;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public final class OperationalMetrics {

    private static final Logger LOG = LoggerFactory.getLogger(OperationalMetrics.class);
    private final MeterRegistry registry;
    private final Counter commits;
    private final Counter retries;
    private final DistributionSummary replayRows;

    public OperationalMetrics(MeterRegistry registry) {
        this.registry = registry;
        commits = registry.counter("whiteboard.events.committed");
        retries = registry.counter("whiteboard.writes.retried");
        replayRows = DistributionSummary.builder("whiteboard.replay.rows").baseUnit("rows").register(registry);
        for (String scope : new String[] {"user", "board"}) {
            registry.counter("whiteboard.writes.rejected", "scope", scope);
        }
        for (Operation operation : Operation.values()) {
            timer(operation, true);
            timer(operation, false);
        }
    }

    public void committed() {
        commits.increment();
    }

    public void retried() {
        retries.increment();
    }

    public void rejected(boolean user) {
        registry.counter("whiteboard.writes.rejected", "scope", user ? "user" : "board").increment();
    }

    public void replayed(int rows) {
        replayRows.record(rows);
    }

    public <T> void connections(String transport, T state, ToDoubleFunction<T> count) {
        Gauge.builder("whiteboard.connections", state, count).tag("transport", transport).register(registry);
    }

    public void finished(Operation operation, long started, boolean success) {
        timer(operation, success).record(System.nanoTime() - started, TimeUnit.NANOSECONDS);
    }

    public void failure(Operation operation) {
        // Fixed fields only: never attach payloads, credentials, URLs, or exception messages.
        LOG.atWarn().addKeyValue("event", "operational_failure")
                .addKeyValue("operation", operation.label()).addKeyValue("outcome", "failure")
                .log("Whiteboard operation failed; inspect operational metrics");
    }

    private Timer timer(Operation operation, boolean success) {
        return Timer.builder("whiteboard.operation").tags("operation", operation.label(), "outcome", success ? "success" : "failure")
                .serviceLevelObjectives(Duration.ofMillis(1), Duration.ofMillis(10), Duration.ofMillis(50),
                        Duration.ofMillis(100), Duration.ofMillis(200), Duration.ofMillis(500),
                        Duration.ofSeconds(1), Duration.ofSeconds(5))
                .register(registry);
    }

    public enum Operation {
        DURABLE_NOTICE, PRESENCE_NOTICE, PRESENCE_STATE, SSE_SEND, PRESENCE_SEND, REPLAY, SNAPSHOT;

        String label() {
            return name().toLowerCase(Locale.ROOT);
        }
    }
}
