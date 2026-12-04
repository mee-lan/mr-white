# Delivery plan

Work through one checkpoint at a time. Before starting a new feature or design, write a short note in your own words covering the behavior, one trade-off, and the failures you want tests to catch.

| Phase                                   | What we should be able to demonstrate                                                                                                                                                                                                                                                      |
| --------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ |
| 1. Plan the project                     | Explain the [MVP and testable requirements](project-brief.md), walk through the first-slice architecture, and review the initial architecture decision records.                                                                                                                            |
| 2. Establish the engineering foundation | Create the Git baseline, review `AGENTS.md`, and configure the build, linting, tests, and CI. A fresh checkout can start the app and PostgreSQL, apply Flyway migrations, and check health. Local and CI verification use the same Maven command.                                          |
| 3. Build the first vertical slice       | Save one stroke through the API as a PostgreSQL event. Verify with an integration test that a fresh read can reconstruct it from the event log.                                                                                                                                            |
| 4. Expand whiteboard functionality      | Add accounts and board roles, live collaboration, historical replay, and independent forks. Test editor and viewer permissions for the exposed write paths.                                                                                                                                |
| 5. Introduce deeper system design       | Exercise concurrent writes and idempotent retries. Compare snapshot-plus-tail with full replay. Use Redis for multi-instance fan-out and demonstrate catch-up after an instance stops. Test how clients detect a missed final notification when there is no later event to reveal the gap. |
| 6. Deploy and prepare for operation     | Publish a versioned image after CI passes. Deploy to staging, observe health and application metrics, review access and configuration, smoke-test an authenticated board write and read, and rehearse rollback using a runbook. Publish the demo, measured results, and known limitations. |

The original plan introduces live drawing before event sourcing. This draft moves a one-event durable write ahead of STOMP so both live drawing and replay build on the same write path. Redis can enter with cross-instance delivery unless an earlier feature needs it.

## Workflow for each issue

1. Write observable acceptance criteria and pick a test that would catch broken behavior. Use a unit test for pure logic, an integration test for a database or WebSocket boundary, and an end-to-end check for the main user journey.
2. On a branch, run the test and observe the expected failure. Make the smallest change that passes it. Refactor and run the checks again. For setup and deployment work, define the expected result first and demonstrate it from a fresh environment where practical.
3. Open a pull request with the issue, the checks you ran, and the design decision you want reviewed. Read the diff yourself and verify CI before merging.
4. When a change goes into a release, verify the deployed version. Use the release record to tie the deployed image back to the commit and CI results.

When an issue changes the board API, update the affected controller's OpenAPI annotations and the [API reference](api.md) in the same change. Review the generated contract in Swagger UI for the request, response, status codes, and authentication behavior that changed. Extend the HTTP and OpenAPI integration checks when the contract changes, then run backend verification before handoff.

## Setup checkpoints

1. **Establish the Git baseline.** Initialize the repo on `main` and review which files belong in the first commit. Know how to inspect what has been staged before committing.
2. **Bootstrap the build.** Create a branch for the first PR. Run a minimal Spring Boot app and its first test with Java 21 and the Maven Wrapper. Add a linting check, explain which Java runtime Maven uses, and document a repeatable verification command.
3. **Run the build in CI.** Have GitHub Actions run `./mvnw -B verify` on the PR. Observe a failing check, locate its cause in the logs, and bring it back to green. Review and merge the first PR.
4. **Add PostgreSQL in a follow-up PR.** Start PostgreSQL with Compose, apply the first Flyway migration on a fresh database, and check application health. Add an integration test that verifies startup against PostgreSQL. Explain what it proves.

At each checkpoint, look at the actual output and explain what it tells you. If a tool or test fails, reproduce the failure and test a hypothesis before moving on.
