# Package the whiteboard and test it through Nginx

16 December 2026 · P10-M01 · Local branch evidence

The first Maven package built successfully and failed when launched with `java -jar` because its manifest had no entry point. A multistage build now builds the frontend from the lockfile, copies Vite's output into Maven's resource step, and runs the resulting Spring Boot archive in a non-root Java runtime. A separate build from clean source confirmed the image can be assembled without host build outputs. Docker save and load preserved the tested image ID in the local transfer check. [Decision record](../adr/0016-package-and-proxy-the-release.md)

The quickstart smoke registered two users, applied Flyway V1–V11, denied writes from the viewer, and read a committed stroke after app recreation. The first restart check lost its randomly allocated host port. Reusing that port during recreation preserved the browser's origin and let the check verify the original session and write key.

The balanced smoke committed stroke 1 through one app and observed its SSE event on the other. It then stopped the viewer's serving container and observed that browser reconnect through the survivor. The viewer reloaded both strokes after a second write. Nginx selects the upstream, Redis distributes live notices, and PostgreSQL keeps the durable sequence. [Demo](../../README.md#run-the-nginx-load-balancing-demo) · [Smoke check](../../frontend/release/release-image.test.ts)

The compatibility check populated a fresh PostgreSQL volume from the Phase 09 application at `39ab8d2`, then replaced its container with the candidate. The existing session could read the original drawing, retry its original write at sequence 1, and commit sequence 2. [Reproduction](../release-artifact.md#database-compatibility)

The two upstreams run on one host. Use this demo to explain application failover and leave host failover, cloud operations, and rollback rehearsal to later deployment work. [Phase plan](../phases/10-release-and-operations.md#p10-m01)
