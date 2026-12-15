# Time-Travel Whiteboard

A collaborative whiteboard that lets people draw together, revisit an earlier version of a board, and fork that version into a board they can edit independently. This final-year portfolio project demonstrates backend and system design through event sourcing, real-time delivery, and recovery across instances. Its development history will show how those behaviors were designed, tested, reviewed, and deployed.

The merged baseline supports persistent live drawing, historical replay, browser forks, snapshots, and a React/Konva workspace. Start with [PLAN.md](PLAN.md) for release scope and the active milestone, and [the engineering workflow](docs/README.md) for execution and verification.

With the backend running, open [Swagger UI](http://localhost:8080/swagger-ui/index.html) or the [generated OpenAPI JSON](http://localhost:8080/v3/api-docs). The [Board API reference](docs/api.md) includes curl examples and the authentication and CSRF walkthrough.

## Repository layout

- [`backend/`](backend) contains the Spring Boot API, Java tests, Flyway migrations, and Maven Wrapper.
- [`frontend/`](frontend/README.md) contains the React workspace and its browser tests.
- [`compose.yaml`](compose.yaml) runs local PostgreSQL and offers an optional Redis profile. Shared project documentation lives in [`docs/`](docs).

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
docker compose --profile redis up -d --wait postgres redis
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

Each new drawing event spends one token from both budgets. Refill uses PostgreSQL time. A `429` response includes `Retry-After` in seconds. Retry with the same idempotency key and unchanged payload after that delay. An already committed matching retry returns its original receipt even when the budgets are empty. The browser retains a rejected action for its existing manual Retry flow; it does not automatically schedule a retry from this header. Limits are provisional until P09-M02 capacity measurements.

Run the boundary checks with Docker and JDK 21:

```sh
./backend/mvnw -f backend/pom.xml -B \
  '-Dtest=CrossInstanceBoardUpdatesTest#sharesWriteBudgetsAcrossInstancesWithoutChargingRetriesOrConsumingSequences+boardBudgetRollsBackRefillsAndSerializesCompetingInstances' test
```

In IntelliJ run those two methods from `CrossInstanceBoardUpdatesTest`. They start isolated PostgreSQL, Redis, and two app instances. [Policy and trade-offs](docs/adr/0015-limit-new-drawing-events-in-postgresql.md)

## Inspect operational metrics locally

Add `observability` to the app profiles, for example `--spring.profiles.active=local,redis,observability`. The optional profile exposes health and Prometheus on **127.0.0.1:9091**, separate from the application port, and formats console logs as JSON. Start the Linux monitoring stack:

```sh
docker compose -f ops/observability/compose.yaml up -d
```

Open [Whiteboard operations](http://127.0.0.1:3000/d/whiteboard-operations) or [Prometheus targets](http://127.0.0.1:9090/targets). Both monitoring services bind to loopback. The dashboard permits local anonymous viewing. It is a local operator setup, not a deployment access policy. The stack uses Linux host networking to scrape the management listener; Docker Desktop needs host-network support enabled or a separately reviewed network configuration. Stop it with `docker compose -f ops/observability/compose.yaml down`.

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

## Project direction and workflow

Use [PLAN.md](PLAN.md) for requirements and the roadmap, [documentation governance](docs/README.md) for the workflow, and [architecture](docs/architecture.md) for implemented behavior. The phase plans own task progress.
