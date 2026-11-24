# Time-Travel Whiteboard

A collaborative whiteboard that lets people draw together, revisit an earlier version of a board, and fork that version into a board they can edit independently. This final-year portfolio project demonstrates backend and system design through event sourcing, real-time delivery, and recovery across instances. Its development history will show how those behaviors were designed, tested, reviewed, and deployed.

The project is in kickoff. Start with the [project brief](docs/project-brief.md) for the proposed v1 demo and the [delivery plan](docs/delivery-plan.md) for milestones and setup checkpoints. [AGENTS.md](AGENTS.md) describes how to use Codex while keeping the core design work in the project owner's hands.

## Verify locally

Install JDK 21 and make sure `./mvnw --version` reports Java 21.

```sh
./mvnw -B verify
```

This runs the startup test and checks for wildcard imports in main and test code.

In IntelliJ IDEA, import the root `pom.xml` as a Maven project and select JDK 21 as the Project SDK. Run `WhiteboardApplicationTest` to check web server startup independently of PostgreSQL.

## Run with local PostgreSQL

Start the development database and wait for it to accept connections:

```sh
docker compose up -d --wait postgres
```

Run `WhiteboardApplication.main()` in IntelliJ IDEA with `--spring.profiles.active=local` in **Program arguments**, or use the Maven Wrapper:

```sh
./mvnw spring-boot:run -Dspring-boot.run.profiles=local
```

The `local` profile connects to the Compose database at `127.0.0.1:5433`. Flyway applies the SQL migrations during startup.
