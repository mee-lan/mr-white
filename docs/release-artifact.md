# Release artifact

The [README quickstart](../README.md#run-the-packaged-demo) builds a Linux/amd64 OCI image and starts the application with PostgreSQL and Redis. The [Nginx demo](../README.md#run-the-nginx-load-balancing-demo) uses that same image for both upstreams. Pinning the base and service images by digest, using the Maven Wrapper, and installing frontend dependencies with `npm ci` fixes the major build inputs. The acceptance target is repeatable builds and behavior. Build timestamps can affect the digest of a rebuild.

## Verify the packaged image

With Node 22, Docker and Compose, and OpenSSL installed:

```sh
npm --prefix frontend ci
npm --prefix frontend exec -- playwright install chromium
WHITEBOARD_IMAGE=whiteboard:local sh ops/release/smoke.sh
```

The script uses two disposable Compose projects, empty PostgreSQL volumes, and dynamically assigned loopback ports. It checks Flyway V1–V11, registers users through the packaged browser routes, and tests authenticated drawing, viewer restrictions, idempotency, SSE, and presence. The quickstart check recreates the app while keeping the same browser URL and database. The Nginx check identifies both upstreams, verifies the same stroke reaches SSE on the other app, stops the viewer's serving app, and verifies browser reconnection and writes through the survivor.

In IntelliJ, open `backend/pom.xml` with JDK 21 and run `PostgreSqlStartupTest` to see Flyway initialize a disposable database. `StrokeSaveReloadTest` covers the authenticated write and reload contract. For a backend-only CLI check, use `./backend/mvnw -f backend/pom.xml -B verify`. The image smoke is a separate check of the assembled artifact.

## Publish through GitHub Actions

1. Create the destination Docker Hub repository. Under tag mutability, enable immutable tags matching `^sha-[0-9a-f]{40}$` before the first run. [Docker Hub immutable tags](https://docs.docker.com/docker-hub/repos/manage/hub-images/immutable-tags/)
2. Create the GitHub Actions environment `docker-hub` and restrict deployments to `main`. Set environment variables `DOCKERHUB_IMAGE` (the Docker Hub `namespace/repository`) and `DOCKERHUB_USERNAME`, and store a write-capable Docker Hub access token in the `DOCKERHUB_TOKEN` environment secret.
3. After merge, the repository owner runs **Actions → CI → Run workflow** for `main` when ready to publish. The same revision must pass Maven, Chromium and both image smoke paths. Publication checks the original actor and any rerun actor against the owner of this personal repository. Pull requests run the same checks with no publication job.
4. The publication job loads the saved image from the smoke job, checks its image ID and source label, and pushes `sha-<full-commit>`. Its run summary records the source revision, tested image ID, and published registry digest. A duplicate immutable tag requires a new revision for a different image.

To run a published revision locally, set `WHITEBOARD_IMAGE` to the `docker.io/namespace/repository@sha256:…` reference from the workflow summary, run `docker pull "$WHITEBOARD_IMAGE"`, and start either Compose profile. The content digest is the deployment identity. The Git SHA tag is useful for finding it.

## Runtime configuration

| Concern | Loopback demo | Deployment input |
| --- | --- | --- |
| PostgreSQL | Compose service and project volume. `WHITEBOARD_DB_PASSWORD` supplies the generated demo password. | Supply `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME`, and `SPRING_DATASOURCE_PASSWORD` at runtime. |
| Authentication | Set `WHITEBOARD_AUTH_JWT_KEY` to Base64 encoding of at least 32 random bytes. Users register in the workspace. | Keep one stable key per environment across app instances and use HTTPS with Secure cookies. |
| Redis | `redis` profile, private Compose service, default channels inside the project's Redis. | Set Redis connection properties and environment-specific `whiteboard.notices.redis-channel`, `whiteboard.presence.redis-channel`, and `whiteboard.presence.redis-namespace`. |
| Drawing limits | Enabled with the Phase 09 default budgets. | Keep the selected values consistent across app instances. See [drawing write budgets](../README.md#configure-durable-drawing-write-budgets). |
| Proxy and operations | Nginx preserves the public host and WebSocket upgrade and streams SSE without buffering. | Configure TLS, trusted forwarding, and management access as part of deployment. The demo includes loopback HTTP and an upstream diagnostic header. |

## Database compatibility

The image packages the existing V1–V11 Flyway migrations and the same event versions as Phase 09. It runs Flyway on startup with migration history in `public`. Apply and validate the candidate against an isolated copy of a populated database before changing a deployment. For future schema changes, check whether the previous binary can still use the migrated database before selecting an image-only rollback. Backup restoration and rollback rehearsal belong to [P10-M02](phases/10-release-and-operations.md#p10-m02).

For the Phase 09 compatibility check, build its application source with only the executable packaging step carried over:

```sh
baseline=$(mktemp -d)
git archive 39ab8d2 backend frontend | tar -x -C "$baseline"
cp Dockerfile .dockerignore "$baseline"
sed -i '/<plugins>/a\            <plugin><groupId>org.springframework.boot</groupId><artifactId>spring-boot-maven-plugin</artifactId></plugin>' "$baseline/backend/pom.xml"
docker build --platform linux/amd64 --build-arg WHITEBOARD_REVISION="$(git rev-parse 39ab8d2)" \
  -t whiteboard:p09-compat "$baseline"
WHITEBOARD_IMAGE=whiteboard:local WHITEBOARD_BASELINE_IMAGE=whiteboard:p09-compat sh ops/release/smoke.sh
```

The additional run creates the accounts, board, and first stroke through Phase 09, then changes only the app image. The original access session reads the original drawing, the original write key returns sequence 1, and a new write commits at sequence 2.
