# Distributed Whiteboard development guide

A collaborative whiteboard that lets people draw together, revisit an earlier version of a board, and fork that version into a board they can edit independently. This final-year portfolio project demonstrates backend and system design through event sourcing, real-time delivery, and recovery across instances. Its development history will show how those behaviors were designed, tested, reviewed, and deployed.

The merged baseline supports persistent live drawing, historical replay, browser forks, snapshots, and a React/Konva workspace. Start with [PLAN.md](PLAN.md) for release scope and the active milestone, and [the engineering workflow](docs/README.md) for execution and verification.

With the backend running, open [Swagger UI](http://localhost:8080/swagger-ui/index.html) or the [generated OpenAPI JSON](http://localhost:8080/v3/api-docs). The [Board API reference](docs/api.md) includes curl examples and the authentication and CSRF walkthrough.

## Repository layout

- [`backend/`](backend) contains the Spring Boot API, Java tests, Flyway migrations, and Maven Wrapper.
- [`frontend/`](frontend/README.md) contains the React workspace and its browser tests.
- [`compose.yaml`](compose.yaml) runs local PostgreSQL, Redis, Prometheus, and Grafana. Shared project documentation lives in [`docs/`](docs).

## Run the packaged demo

From the repository root, use Docker Engine with BuildKit, Compose v2, and OpenSSL. The image targets Linux/amd64. Docker supplies the Java and Node build environments.

```sh
docker build --platform linux/amd64 -t whiteboard:local .
export WHITEBOARD_DB_PASSWORD="$(openssl rand -hex 24)"
export WHITEBOARD_AUTH_JWT_KEY="$(openssl rand -base64 32)"
docker compose -f compose.demo.yaml -p whiteboard-demo --profile quickstart up -d --wait
```

Open [the workspace](http://127.0.0.1:8080/register), create an account and a board, draw, then reload the board. The app serves the compiled browser assets and API from the same port. PostgreSQL applies Flyway migrations at startup and stores the drawing in the demo's named volume. Redis provides live notices and presence.

Keep the database password and JWT key in a private place if you want to restart the same project from a new shell. An existing PostgreSQL volume keeps its original password. Changing the signing key invalidates existing access tokens. To stop the demo while retaining data, run `docker compose -f compose.demo.yaml -p whiteboard-demo --profile quickstart down`. Adding `--volumes` deletes the demo's data. Set `WHITEBOARD_DEMO_PORT` if port 8080 is in use.

### Run the Nginx load balancing demo

Reuse the image and credentials from the quickstart. This stack uses a separate database volume and listens on port 8081.

```sh
export WHITEBOARD_DEMO_PORT=8081
docker compose -f compose.demo.yaml -p whiteboard-balanced --profile balanced up -d --wait
docker compose -f compose.demo.yaml -p whiteboard-balanced --profile balanced logs -f nginx
```

Open [the balanced workspace](http://127.0.0.1:8081/register). Register an owner and a second account in separate browser profiles. Invite the second account to the board, open it from both profiles, and draw. Nginx logs the selected upstream for each request. The browser's Network panel shows `X-Whiteboard-Demo-Upstream` on the SSE response, and the SSE access log entry is written when the stream closes.

Stop the container serving the viewer's stream. Use `docker compose -f compose.demo.yaml -p whiteboard-balanced --profile balanced ps -q app-a app-b` to get the container IDs and `docker inspect --format '{{range .NetworkSettings.Networks}}{{.IPAddress}}{{end}}' <container-id>` to match the response address. For example, if the stream uses `app-b`, run:

```sh
docker compose -f compose.demo.yaml -p whiteboard-balanced --profile balanced stop app-b
```

The browser reconnects through the surviving app and keeps the drawing. Draw again and verify that the viewer sees the new stroke. Run `up -d --wait` with the same Compose options to restore both apps. Both demos bind only to loopback and use local HTTP cookie settings. See [release operations](docs/release-artifact.md) for packaged smoke, publication, and configuration details.

For the HTTPS staging overlay and the local backup, restore, and rollback exercise, see [private staging operations](docs/staging-operations.md).

## Verify locally

Run the commands in this README from the repository root. Install JDK 21, make sure `./backend/mvnw --version` reports Java 21, and start Docker before running the full build.

```sh
./backend/mvnw -f backend/pom.xml -B verify
```

This runs backend tests and Checkstyle, including the wildcard-import check in main and test code. `PostgreSqlStartupTest` uses Testcontainers to start a fresh PostgreSQL 17 database and check that Flyway applies `V1`. The development Compose service can be stopped while this test runs.

The separate browser suite builds the workspace and runs Playwright against Spring and disposable PostgreSQL. See the [browser verification commands](frontend/README.md#verify-the-browser-flow).

If you use Docker Desktop on Linux, point Testcontainers at the Desktop socket:

```sh
export DOCKER_HOST="$(docker context inspect desktop-linux --format '{{.Endpoints.docker.Host}}')"
export TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE=/var/run/docker.sock
./backend/mvnw -f backend/pom.xml -B verify
```

In IntelliJ IDEA, open [`backend/pom.xml`](backend/pom.xml) as a Maven project and select JDK 21 as the Project SDK. Run `PostgreSqlStartupTest` for the database startup check, or `WhiteboardApplicationTest` for the web startup check. For Docker Desktop on Linux, use the same two environment variables in the `PostgreSqlStartupTest` run configuration. Use the resolved Docker socket URI as the `DOCKER_HOST` value.

## Run the dev environment

Use JDK 21, Node 22.12 or later, OpenSSL, and Docker Compose v2 with [`include` support](https://docs.docker.com/reference/compose-file/include/). From the repository root, start PostgreSQL, Redis, Prometheus, and Grafana together:

```sh
docker compose up -d --wait
```

The Redis profile requires a JWT signing key. Generate one for local development with `openssl rand -base64 32` and reuse it across restarts. In IntelliJ IDEA, set `WHITEBOARD_AUTH_JWT_KEY` to that value in the run configuration's **Environment variables** and run `WhiteboardApplication.main()` with `--spring.profiles.active=local,redis,observability` in **Program arguments**. For a first launch with the Maven Wrapper:

```sh
export WHITEBOARD_AUTH_JWT_KEY="$(openssl rand -base64 32)"
./backend/mvnw -f backend/pom.xml spring-boot:run -Dspring-boot.run.profiles=local,redis,observability
```

In another terminal, start React with Vite:

```sh
npm --prefix frontend ci
npm --prefix frontend run dev
```

Open [Whiteboard registration](http://localhost:5173/register). Vite proxies API calls to Spring on port `8080`. If the packaged demo uses that port, stop it before starting Spring or set a different Spring port and point Vite at it with `WHITEBOARD_API_URL`.

RedisInsight is an optional addition in a developer's own `compose.override.yaml`. Stop the dev services with `docker compose down` to keep the database volume.

## Run with local PostgreSQL

Start the development database and wait for it to accept connections:

```sh
docker compose up -d --wait postgres
```

Run `WhiteboardApplication.main()` in IntelliJ IDEA with `--spring.profiles.active=local` in **Program arguments**, or use the Maven Wrapper:

```sh
./backend/mvnw -f backend/pom.xml spring-boot:run -Dspring-boot.run.profiles=local
```

The `local` profile connects to the Compose database at `127.0.0.1:5433`. Flyway applies the SQL migrations during startup.

With the app running, check its health and PostgreSQL connectivity:

```sh
curl -i http://localhost:8080/actuator/health
```

Expect HTTP `200` with `UP` for both the overall status and the `db` component.

To use the reserved demo accounts, set `WHITEBOARD_MAYA_PASSWORD` and `WHITEBOARD_LEE_PASSWORD` in the application's environment before the first startup that provisions them. Use distinct passphrases of 15–128 characters. The local profile enables one-time demo provisioning. After signing in, use **My boards** to create a board and open **Menu → Manage access** to invite Lee. To seed the optional Workshop example after Flyway has run, open `psql` with `docker compose exec postgres psql -U whiteboard -d whiteboard` and grant the accounts access to an existing board.

```sql
INSERT INTO whiteboard.boards (id, name)
VALUES ('11111111-1111-4111-8111-111111111111', 'Workshop board') ON CONFLICT DO NOTHING;

INSERT INTO whiteboard.board_memberships (board_id, account_id, role)
SELECT '11111111-1111-4111-8111-111111111111'::uuid, id,
       CASE username WHEN 'maya' THEN 'OWNER' ELSE 'VIEWER' END
FROM whiteboard.accounts WHERE username IN ('maya', 'lee')
ON CONFLICT DO NOTHING;
```

Open [Workshop board](http://localhost:8080/workspace/11111111-1111-4111-8111-111111111111) and sign in as Maya or Lee. The [API login and cookie walkthrough](docs/api.md#authentication-and-permissions) also covers command-line sign-in.

### Assign an owner to a legacy board

V9 assigns the known Workshop board to Maya. Other pre-existing boards and forks retain their editor and viewer memberships until a trusted database operator assigns an owner. Replace the board ID and username in this example to promote a chosen active member of an ownerless board. It returns one row on success. Run the steps in a single transaction so the assignment follows the same board lock used by application changes.

```sql
BEGIN;
SELECT id FROM whiteboard.boards WHERE id = '<board-id>' FOR UPDATE;
UPDATE whiteboard.board_memberships AS member
SET role = 'OWNER'
FROM whiteboard.accounts AS account
WHERE member.board_id = '<board-id>'
  AND member.account_id = account.id AND account.username = '<username>'
  AND account.password_hash IS NOT NULL
  AND NOT EXISTS (
    SELECT 1 FROM whiteboard.board_memberships existing
    WHERE existing.board_id = member.board_id AND existing.role = 'OWNER'
  )
RETURNING member.board_id, account.username;
COMMIT;
```

### Read, write, and follow a board

To load a historical board, append `?atSequence=1` to the board URL. This includes event `1`. Sequence `0` shows the board before any strokes. An invalid sequence returns `400`, and a sequence beyond the latest event returns `404`. Leave out the parameter for the latest board.

To save a stroke, use an owner or editor account. Load the board first, then send the returned `X-CSRF-TOKEN` header, the access and CSRF cookies with `POST /boards/<board-id>/strokes`. Use the token returned by a successful save for the next write. Loading the board also gives you a fresh token.

For safe stroke retries, optionally send a UUID in the `Idempotency-Key` header. If the save response is lost, get a fresh CSRF token and retry with the same key and stroke. The same user and board get the original `201` and sequence. Reusing the key with a different stroke returns `409`. Generate a new key for each intentional new stroke, even if it looks identical.

To fork a board, use an owner or editor account and the same cookies and CSRF header. Send `POST /boards/<board-id>/forks` with JSON such as `{"atSequence":1}`. A successful response returns `201` with the new `boardId` and a `Location` header. The fork starts with events through that sequence, and its creator becomes its owner.

To watch live strokes as a board member, open `GET /boards/<board-id>/events` in another client:

```sh
curl -N -b lee.cookies 'http://localhost:8080/boards/<board-id>/events'
```

The stream emits `ready` on connection and `StrokeAdded` after each committed save. The event ID is the board sequence. The stream lasts up to five minutes.

## Run two instances with Redis notices

Start the shared services from the repository root.

```sh
docker compose up -d --wait postgres redis
```

Set the same demo account passwords and `WHITEBOARD_AUTH_JWT_KEY` in both terminals before starting the instances. Generate a Base64 signing key from at least 32 random bytes with `openssl rand -base64 32` and keep its value private. Then start each instance with the `local,redis` profiles and a distinct HTTP port. The default loopback setup uses HTTP. Outside local development, serve HTTPS and keep the default Secure cookies enabled.

```sh
./backend/mvnw -f backend/pom.xml spring-boot:run -Dspring-boot.run.profiles=local,redis -Dspring-boot.run.arguments=--server.port=8080
```

```sh
./backend/mvnw -f backend/pom.xml spring-boot:run -Dspring-boot.run.profiles=local,redis -Dspring-boot.run.arguments=--server.port=8081
```

Connect an authorized SSE client to each port and wait for both `ready` frames. Save on port 8080. Both streams should receive one matching `StrokeAdded` frame. Both instances must use the same PostgreSQL database, JWT signing key, Redis server, and channel. The default local Redis endpoint is `127.0.0.1:6379`, and the default channel is `whiteboard:local:board-notices`. Set `whiteboard.notices.redis-channel` to an environment-specific name for each deployment. The app's health endpoint continues to report database availability, and Redis publication failures are logged.

Open one workspace on each instance in separate browser profiles to see live collaborators and cursors. Presence uses its own topic, `whiteboard:local:presence-notices`, and the `whiteboard:local:presence` key namespace. Configure them with `whiteboard.presence.redis-channel` and `whiteboard.presence.redis-namespace` and use the same values on both instances. [Presence wire contract](docs/api.md#open-a-presence-websocket)

For the automated check, run `CrossInstanceBoardUpdatesTest` in IntelliJ with JDK 21 and Docker. The test starts its own Redis, PostgreSQL, and app instances. In IntelliJ, the equivalent manual launch uses two `WhiteboardApplication.main()` configurations with `--spring.profiles.active=local,redis` and distinct `--server.port` values.

```sh
./backend/mvnw -f backend/pom.xml -B -Dtest=CrossInstanceBoardUpdatesTest test
```

Run the P5-D1 and P5-D2 failover scenario by itself with the command below, or run the same test method from IntelliJ. It shuts down A, resumes the same Java watcher on B, and retries the first stroke through B using its original idempotency key.

```sh
./backend/mvnw -f backend/pom.xml -B \
  '-Dtest=CrossInstanceBoardUpdatesTest#watcherRetainsItsCursorAfterInstanceLossAndRetryKeepsTheOriginalSequence' test
```

## Configure durable drawing write budgets

The `local` profile enables shared PostgreSQL token buckets for strokes, clear, shape edits, undo, and redo. Other profiles opt in with `whiteboard.limits.enabled=true`; keep all limit settings identical across instances. The first Phase 09 slice is a committed-event budget, not comprehensive request or connection flood protection.

| Property | Initial value | Meaning |
| --- | --- | --- |
| `whiteboard.limits.user-per-second` | `20` | Refill per authenticated account across boards |
| `whiteboard.limits.user-burst` | `40` | Maximum saved account tokens |
| `whiteboard.limits.board-per-second` | `100` | Refill shared by writers on a board |
| `whiteboard.limits.board-burst` | `200` | Maximum saved board tokens |

Each new drawing event spends one token from both budgets. Refill uses PostgreSQL time. A `429` response includes `Retry-After` in seconds. Retry with the same idempotency key and unchanged payload after that delay. An already committed matching retry returns its original receipt even when the budgets are empty. The browser retains a rejected action for its existing manual Retry flow; it does not automatically schedule a retry from this header. These are drawing-write budgets; the accepted local capacity profile and its limits are recorded below.

Run the boundary checks with Docker and JDK 21:

```sh
./backend/mvnw -f backend/pom.xml -B \
  '-Dtest=CrossInstanceBoardUpdatesTest#sharesWriteBudgetsAcrossInstancesWithoutChargingRetriesOrConsumingSequences+boardBudgetRollsBackRefillsAndSerializesCompetingInstances' test
```

In IntelliJ run those two methods from `CrossInstanceBoardUpdatesTest`. They start isolated PostgreSQL, Redis, and two app instances. [Policy and trade-offs](docs/adr/0015-limit-new-drawing-events-in-postgresql.md)

## Inspect operational metrics locally

The root dev Compose stack starts Prometheus and Grafana by default. To start just those services, run `docker compose up -d prometheus grafana`. Start Spring with `--spring.profiles.active=local,redis,observability`. The `observability` profile exposes [health](http://127.0.0.1:9091/actuator/health) and Prometheus on **127.0.0.1:9091**, separate from the application port, and formats console logs as JSON.

Open [Prometheus targets](http://127.0.0.1:9090/targets) and wait for `whiteboard` to show **UP**, then open [Whiteboard operations](http://127.0.0.1:3000/d/whiteboard-operations). Both monitoring services bind to loopback, and Grafana permits local anonymous viewing. The stack uses Linux host networking to reach Spring. On Docker Desktop, enable host networking before starting the monitoring services. Use `docker compose stop prometheus grafana` to stop them separately.

If you still have the old standalone monitoring project running, stop it with `docker compose -f ops/observability/compose.yaml down` before starting the root dev stack. Both use ports `9090` and `3000`.

For two apps, keep the first management port at 9091, give the second `--management.server.port=9092`, and add `127.0.0.1:9092` to the target list in `ops/observability/prometheus.yaml`. Restart Prometheus after changing that file. Do not point targets at the HTTP application port or expose the management listener publicly.

The bounded automated dashboard exercise starts disposable PostgreSQL, Redis, two app instances, Prometheus, and Grafana. It commits and retries a stroke, rejects a new write, replays, generates a snapshot, and verifies the provisioned dashboard can query its commit count. It also reads the known rejection and replay timing samples, and checks every dashboard PromQL expression against Prometheus. Run with Docker and JDK 21:

```sh
./backend/mvnw -f backend/pom.xml -B -Dwhiteboard.verifyDashboard=true \
  '-Dtest=CrossInstanceBoardUpdatesTest#exportsBoundedOperationalSignalsOnTheManagementPort' verify
```

In IntelliJ run that method with `-Dwhiteboard.verifyDashboard=true` in VM options. Without the flag it still verifies the real management endpoint, metric content, application-port isolation, and JSON diagnostic fields; it skips starting the two monitoring containers. For a manual demonstration, draw with Maya and Lee, select History, and generate a snapshot. Observe connections, committed events, replay work, and latency panels. Low traffic may leave rate/percentile panels empty until enough scrape samples exist.

| Signal | Definition |
| --- | --- |
| `whiteboard.events.committed` | Events observed after commit on the writing instance; rollback and matching retries do not increment it. Resets on restart; PostgreSQL remains the history authority. |
| `whiteboard.writes.retried` | Matching committed-key lookups, including calls inside an eventual rollback. |
| `whiteboard.writes.rejected{scope}` | Admission denials, tagged only `user` or `board`; attempts remain counted when the transaction rolls back. |
| `whiteboard.connections{transport}` | Open SSE subscriptions or presence sockets (including sockets waiting to join). |
| `whiteboard.operation{operation,outcome}` | Count, elapsed seconds, and fixed histogram buckets for notice publication, SSE send, presence state refresh, presence snapshot send, replay, and snapshot generation. |
| `whiteboard.replay.rows` | Number of event-tail rows processed per authorized reconstruction. Snapshot objects and clear-boundary rows are excluded. |
| Spring/Micrometer metrics | HTTP request rates/status/latency, Hikari active/pending/max connections, JVM memory/GC, and process CPU. |

Notice timing covers publication calls. Send timing covers the local send call; it does not include the full queue, commit-to-recipient latency, or browser rendering. Replay timing includes the SQL query and reducer; snapshot timing includes reconstruction and insert. P09-M02 owns end-to-end measurements. Operation failures are separate from committed-event counts: a failed Redis notice leaves the committed event available for catch-up.

Custom metric labels use fixed operation, outcome, scope, and transport values. They contain no board/account IDs, usernames, keys, URLs, credentials, or content. Application failure diagnostics use fixed JSON fields `event`, `operation`, and `outcome`, without attaching exception text or drawing payloads. The observability profile changes the console format for all logs; third-party startup/runtime messages remain outside that application-field contract.

Configuration follows [Spring management ports](https://docs.spring.io/spring-boot/reference/actuator/monitoring.html), [Micrometer histograms](https://docs.micrometer.io/micrometer/reference/concepts/histogram-quantiles.html), and [Grafana provisioning](https://grafana.com/docs/grafana/latest/administration/provisioning/). Fixed histogram buckets support aggregation across instances without averaging client percentiles.

## Generate a local board snapshot

With the local PostgreSQL service running, use an existing board with at least two committed strokes. Replace `<board-id>` with its UUID. The `snapshot` profile generates one snapshot and runs without an HTTP server.

```sh
./backend/mvnw -f backend/pom.xml spring-boot:run -Dspring-boot.run.profiles=local,snapshot \
  '-Dspring-boot.run.arguments=--whiteboard.snapshot.board-id=<board-id> --whiteboard.snapshot.cutoff=2 --whiteboard.snapshot.interval=2'
```

In IntelliJ IDEA, use a separate `WhiteboardApplication.main()` run configuration with these **Program arguments**.

```text
--spring.profiles.active=local,snapshot --whiteboard.snapshot.board-id=<board-id> --whiteboard.snapshot.cutoff=2 --whiteboard.snapshot.interval=2
```

Expect a log message that the snapshot at sequence `2` is available. A repeat leaves one snapshot for that board and cutoff. Regenerate a legacy stroke-only snapshot at the same cutoff to store stable object IDs. The command rejects nonpositive cutoffs, cutoffs that aren't multiples of the interval, and cutoffs above the committed head. With the normal app running, read versions `2` and `3` after the third stroke is saved. Both return the ordinary board response. In IntelliJ, run `BoardEventStoreTest.reconstructsHistoryFromSnapshotAndOnlyTheRequiredTail` to see the selected snapshot and verify that the event tail is empty at `2` and contains only event `3` at `3`.

## Measure recovery and replay locally

With JDK 21 and Docker available, run the opt-in measurement tests from the repository root. Testcontainers starts the PostgreSQL and Redis instances. The tests print the recovery samples and replay results with `P5-D3` or `P5-D4` at the start of each output line.

```sh
./backend/mvnw -f backend/pom.xml -B -Dwhiteboard.measureRecovery=true \
  '-Dtest=StrokeSaveReloadTest#measuresMissedNoticeRecovery,CrossInstanceBoardUpdatesTest#measuresInstanceFailoverRecovery,BoardEventStoreTest#measuresFullAndSnapshotReplay' \
  verify
```

In IntelliJ, run any of the selected methods as a JUnit test and add `-Dwhiteboard.measureRecovery=true` to its VM options. The [phase plan](docs/phases/05-durable-recovery.md#p05-m04) defines what each timing includes.

## Measure a seeded three-instance baseline

The first P09-M02 harness starts disposable PostgreSQL and Redis plus three Spring contexts. Docker and JDK 21 are required. It uses seed 901, three boards, nine real SSE watcher connections, three board writers, and three repetitions of 12 accepted events. Strokes and rectangles exercise both event schemas; all watchers and snapshot replay must match the durable history. After the measured repetitions, the harness stops A, reconnects its watchers through B, and writes through B. It then pauses Redis and writes through C, requiring PostgreSQL catch-up to converge before unpausing Redis. Final history/projection equality is checked through B.

```sh
./backend/mvnw -f backend/pom.xml -B -Dwhiteboard.measureCapacity=true \
  -Dtest=CapacityMeasurementTest verify
```

In IntelliJ run `CapacityMeasurementTest.measuresASeededThreeInstanceWorkloadAndVerifiesEveryDrawing` with VM option `-Dwhiteboard.measureCapacity=true`. Without the flag the class is skipped. The output prefixes are `P09-BASELINE`, `P09-REPLAY`, and `P09-FAILURE`. Request-cycle timings include the CSRF board read and write receipt. Request-to-watcher timings also include catch-up and reducer application, observed with five-millisecond polling. They exclude browser rendering. Throughput includes watcher convergence between commands and is a closed-loop achieved rate, not a specified offered load.

PostgreSQL and Redis have CPU/memory limits; app pools have four connections each. Apps and clients share one JVM. The report prints host processors and maximum JVM heap. The small warmup and three repetitions verify the harness. The larger process-isolated workload below adds replay, a proxy, presence, controlled offered load, resource sampling, and failure injection. The small burst can use saved budget tokens, so its achieved rate is not sustained capacity. The tiny snapshot comparison cannot establish an automation threshold. See the [current workload and limitations](docs/phases/09-performance-and-resilience.md#p09-m02).

## Measure proxy load, presence, and large replay

The process-isolated P09-M02 harness requires Linux, Docker, JDK 21, Python 3 with the pinned capacity dependencies, and the project's built browser bundle and Playwright Chromium. Use an isolated Python environment if needed:

```sh
python3 -m venv /tmp/whiteboard-capacity-venv
. /tmp/whiteboard-capacity-venv/bin/activate
python3 -m pip install -r ops/capacity/requirements.txt
npm --prefix frontend ci
npm --prefix frontend run build
cd frontend
npm exec -- playwright install chromium
cd ..
python3 -m unittest discover -s ops/capacity -p 'test_*.py'
```

First verify the small fixture; then run the default accepted local profile:

```sh
./backend/mvnw -f backend/pom.xml -B -Dwhiteboard.measureOperationalCapacity=true \
  -Dwhiteboard.capacity.boards=4 -Dwhiteboard.capacity.connections=12 \
  -Dwhiteboard.capacity.rate=16 -Dwhiteboard.capacity.seconds=2 -Dtest=OperationalCapacityTest verify

./backend/mvnw -f backend/pom.xml -B -Dwhiteboard.measureOperationalCapacity=true \
  -Dtest=OperationalCapacityTest verify
```

The default is seed 902, 32 writer accounts and boards, 1,000 SSE observers plus 64 presence sockets, a 3-second 32-events/s warmup, and three 8-second windows offering 200 new events/s. Four observer processes maintain independent cursors/projections; SSE connections ramp at 100/second, and all must be active before warmup. Each board serializes its own command sequence. Commands mix strokes, rectangles, ellipses, text, movement, deletion, undo, and redo. Limits remain enabled at the P09-M01 defaults. A bounded 512-command generator backlog records dropped offered slots rather than silently accumulating unlimited work. Requests that lose a response retry their original key. Non-recoverable command failures invalidate the run.

Three **separate child JVMs** each use `-Xmx512m`, `-XX:ActiveProcessorCount=2`, and a 12-connection database pool. ActiveProcessorCount controls JVM worker sizing; it is not an OS CPU quota. PostgreSQL has 2 CPU / 768 MiB, Redis 1 CPU / 256 MiB, and Nginx 1 CPU / 128 MiB Docker limits. Nginx uses two workers, 16,384 worker connections each, a 65,536 descriptor limit, unbuffered proxying, explicit WebSocket forwarding, and passive upstream failover (three failures within two seconds, three-second connect timeout). The generator records and raises its own descriptor limit to at least 8,192. Everything shares one host. No deployment topology is changed.

During the second steady window, a real Chromium viewer checks 20 measured strokes (after two warmups), waiting for both DOM drawing counts and each stroke's exact canvas pixel color. Its separate board exercises account login, board creation, a username invitation, viewer mutation rejection, history, and independent fork editing. The report counts which browser samples actually began during scheduled offered-load windows. The browser and generator contend for the same host resources.

The failure windows retain the observers and presence clients: one child app stops halfway through an 8-second window offering at most 64 events/s; Redis pauses halfway through an 8-second window offering at most 32 events/s. The clients reconnect and catch up without resetting projections. Redis is unpaused in cleanup, and final checks require SSE/presence recovery plus exact equality of all observer projections and HTTP board views. Java separately verifies every board head, gap-free SQL ordering, unique retry keys, and total acknowledged commits. These failure windows test recovery at reduced offered rates and do not establish steady-load capacity during an outage.

Request latency starts at HTTP dispatch, after any per-board generator queue. Queue delay is reported separately. Same/cross-instance request-to-SSE timing starts at dispatch and ends at raw SSE receipt. A second boundary uses PostgreSQL commit records (`track_commit_timestamp` in this disposable database only) and raw SSE epoch timestamps on the same Linux host. Wall/monotonic drift and delivery coverage are reported. Steady windows require complete raw-delivery coverage for latency claims; outage percentiles describe only received notices, while independent catch-up/projection checks prove recovery. These are process-observed timings, with host scheduling and clock limitations. Browser timing ends at verified canvas pixels and includes Playwright/frame-polling overhead. Rates and error/retry counts are reported per phase. A roughly one-second process sampler records app RSS/CPU/threads and generator/observer RSS/CPU; its initial CPU interval is excluded from exported peaks, while all RSS/thread samples are retained. CPU percentages use one core as 100%; JVMs have no OS CPU quota. Docker samples record container memory/CPU. Sampled maxima are not guaranteed instantaneous peaks.

The owner accepted **200 offered events/s and up to 1 s p95 commit-record-to-SSE delivery** for this provisional local profile. The original 500 events/s and 100/200 ms delivery goals remain unmet stretch targets. Run their diagnostic explicitly with `-Dwhiteboard.capacity.rate=500`; dropped offered slots are a target failure even if the correctness checks pass. Eight-second windows on one shared host do not establish a service guarantee or soak-test result.

The recovery clock starts after fault injection and ends when every observer applies the first post-fault-dispatched acknowledged event on every board; app-stop recovery also requires all SSE/presence sockets reconnected. Redis recovery is verified while Redis is paused. A separate restore clock includes a two-second stable-transport observation period after unpause.

Run both large-replay profiles independently of the load fixture:

```sh
./backend/mvnw -f backend/pom.xml -B '-DargLine=-Xmx1536m -XX:ActiveProcessorCount=2' \
  -Dwhiteboard.measureLargeReplay=true -Dtest=LargeReplayCapacityTest verify

./backend/mvnw -f backend/pom.xml -B '-DargLine=-Xmx1536m -XX:ActiveProcessorCount=2' \
  -Dwhiteboard.measureLargeReplay=true -Dwhiteboard.replay.visibleObjects=1000 -Dtest=LargeReplayCapacityTest verify
```

These use 100,000 events, either 100,000 visible one-point strokes or 1,000 visible rectangles with repeated moves, two warmup pairs, seven alternating-order sample pairs, and an equivalent snapshot at 99,000. PostgreSQL has the same 2 CPU / 768 MiB limit; the test JVM is capped at 1,536 MiB heap. Replay timings include SQL and reconstruction; HTTP timings additionally include JSON serialization and loopback transfer, with the response body discarded rather than browser-rendered. P95 is the maximum of seven samples. Full and snapshot drawings must match exactly.

In IntelliJ run `OperationalCapacityTest` with `-Dwhiteboard.measureOperationalCapacity=true`, or `LargeReplayCapacityTest` with `-Dwhiteboard.measureLargeReplay=true` and the heap/processor options above. Add `-Dwhiteboard.replay.visibleObjects=1000` for the edit-heavy profile. The tests are opt-in; normal CI skips them. Operator fixture logs and JSON reports live under ignored `backend/target/capacity/` and are overwritten on another run. To export an artifact, redirect the Maven run to a private verification log, then run `python3 ops/capacity/capture_report.py backend/target/capacity/report.json <verification-log> <destination.json>`. Export succeeds only with matching SQL verification and BUILD SUCCESS; inspect the artifact before sharing. Measurement version 2 fixes phase timestamps; version-1 browser/load overlap counts are invalid. [Phase 09 evidence and accepted budgets](docs/phases/09-performance-and-resilience.md#p09-m02)

Snapshot generation remains **manual**, per owner decision. The accepted local HTTP budgets are 500 ms for 100,000 events / 1,000 visible objects, and 2 s for 100,000 visible objects. A snapshot can shorten long edit history but still has to materialize every visible object. Automation is deferred until a representative trigger is established.

References: [Nginx buffering and proxy behavior](https://nginx.org/en/docs/http/ngx_http_proxy_module.html), [WebSocket header forwarding](https://nginx.org/en/docs/http/websocket.html), and [aiohttp client pooling](https://docs.aiohttp.org/en/stable/client_reference.html).

## Project direction and workflow

Use [PLAN.md](PLAN.md) for requirements and the roadmap, [documentation governance](docs/README.md) for the workflow, and [architecture](docs/architecture.md) for implemented behavior. The phase plans own task progress.
