# Restore a board and roll back its app separately

17 December 2026 · P10-M02 · Local branch evidence

The first configuration check could not find an HTTPS staging overlay. The new overlay gives Nginx a loopback TLS listener, enables Secure cookies, and lets Prometheus scrape both apps over the Compose network. The rehearsal checked an authenticated SSE stream and presence upgrade, and it saved a stroke with one app and Redis stopped. The first resource check used a metric that this app does not export. Reading Micrometer's JVM heap series provided a sample from each app. [Staging design](../adr/0017-rehearse-on-one-private-host.md)

The test backed up the database after sequence 1. The restored project could sign in, load that board, retry sequence 1 with its original key, and save at sequence 2. The original project reached sequence 3 before switching to the older image. On rollback the old app read all three strokes and saved sequence 4. Restore returns a database to a backup checkpoint. An app rollback keeps the current database when the old image still supports its schema.

The first AWS rehearsal remains pending. The local test supplies reusable checks without spending AWS credits. [Rehearsal commands](../staging-operations.md#rehearse-locally) · [Phase evidence](../phases/10-release-and-operations.md#p10-m02)
