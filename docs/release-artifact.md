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

GitHub Container Registry (GHCR) stores the images for private staging and portfolio releases. The **CI** workflow runs Maven verify, Chromium E2E, and the packaged-image smoke checks. Pull requests and manual runs with publishing unchecked run checks only. For an owner-triggered release on `main`, the image job saves the smoke-tested image as a workflow artifact. The GHCR job waits for all three checks, verifies the image ID and commit label after loading the archive, and publishes that image.

1. After merge and when ready to publish, the repository owner opens **Actions → CI → Run workflow**, selects `main`, and checks **Publish the tested image to GHCR after all checks pass**. Choose **staging** for `ghcr.io/mee-lan/mr-white-private-staging`. Use **portfolio** for `ghcr.io/mee-lan/mr-white` when the owner has approved that release. A new GHCR package is private by default. [GHCR package access and authentication](https://docs.github.com/en/packages/working-with-a-github-packages-registry/working-with-the-container-registry)
2. The staging publish job queries GitHub's package metadata with `GITHUB_TOKEN`. It rejects a package reported as public or any visibility other than private. A metadata `404` allows the first push to a new name. The job fails on other lookup errors and verifies actual access after publication. The publisher uses `packages: write` and records the commit tag, source revision, Docker image ID, and registry digest. [GitHub Packages REST endpoint](https://docs.github.com/en/rest/packages/packages#get-a-package-for-a-user)
3. For staging, a separate runner confirms that anonymous clients cannot retrieve the published manifest. It then signs in using `GITHUB_TOKEN` with `packages: read`, pulls the exact digest, and checks its revision label. If GHCR denies the signed-in pull, check that the package grants this repository Actions access. Use the digest from the successful verification job for staging and rollback.
4. To pull a private image outside Actions, authenticate to `ghcr.io` with a classic personal access token with `read:packages` and access to the package. Pass the token through `docker login --password-stdin` and keep it out of shell history, Compose files, and version control. Set `WHITEBOARD_IMAGE` to the verified `ghcr.io/mee-lan/mr-white-private-staging@sha256:…` reference and run `docker pull "$WHITEBOARD_IMAGE"`. Then start the desired Compose profile.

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
