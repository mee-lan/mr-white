# Time-Travel Whiteboard learning notes

## Event history and replay

An event records something that happened to a board. Replaying events in board sequence rebuilds the board. To see the board just before a blue L was drawn, replay up to the event before its `StrokeAdded`. A record of the latest board alone would lose that history when a stroke is deleted.

## Test the boundary that can fail

The web startup test checks that Spring can start an HTTP server. The PostgreSQL startup test uses Testcontainers to start a fresh database, then checks that Flyway applied `V1` and created the `whiteboard` schema. Use the second test when the question is whether the app starts against an empty PostgreSQL database.

## Run the same build locally and in CI

`./mvnw -B verify` runs the tests and lint checks in both environments. The wrapper selects the project’s Maven version. Java is selected separately, so `./mvnw --version` is a quick way to confirm Maven is actually running on JDK 21.
