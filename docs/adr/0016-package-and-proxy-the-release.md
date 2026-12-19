# ADR 0016 — Package and proxy the release

**Status** — Accepted by the owner on 16 December 2026 for P10-M01. On 19 December 2026, the owner selected GHCR as the sole registry for staging and portfolio releases.

Package the Vite build in the executable Spring Boot JAR and ship it in a single Linux/amd64 application image. Spring already serves workspace routes and uses same-origin cookies, SSE, and WebSockets. Shipping the UI with the API keeps one origin and one release revision. An independent frontend deployment could release UI changes separately and would need its own routing and compatibility policy.

Offer one direct app and an optional Nginx demo with two interchangeable app containers on one host. Round-robin HTTP routing works without session affinity because both apps share the JWT signing key, PostgreSQL, and Redis. Each SSE stream and WebSocket stays attached to its selected app until the browser reconnects. Nginx preserves the original host for same-origin presence, forwards WebSocket upgrade headers, and disables proxy response buffering for SSE. Docker DNS lets Nginx pick up a recreated app address. Losing either app can be demonstrated locally. Losing the host shuts down both instances and their shared services.

Publish to GHCR through an owner-triggered CI run on `main` after Maven, Chromium, and packaged smoke checks succeed. Transfer the image tested by CI to the publication job and record the commit tag and registry digest. Use the immutable digest to select a specific artifact for deployment. Existing Flyway migrations and event schemas ship unchanged. [Release commands](../release-artifact.md) · [Phase plan](../phases/10-release-and-operations.md#p10-m01)
