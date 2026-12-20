# ADR 0017 — Rehearse on one private host

**Status** — The one-host staging design was implemented locally for P10-M02. The owner switched the first cloud rehearsal to manual Azure provisioning with a dedicated 8 GiB Linux/amd64 VM, a managed OS disk, and restricted SSH forwarding. The manual Azure rehearsal passed, and the dedicated staging resources were removed after owner review. The [staging runbook](../staging-operations.md) records the active procedure.

The original AWS configuration described one EC2 instance, its encrypted EBS root volume, and a security group in an existing permitted subnet. The Azure design keeps the same balanced topology and private loopback access through restricted SSH. Internet ingress is limited to SSH from the operator's IPv4 address. Use runtime secrets for the database and JWT key and keep them outside the deployment artifact.

The staging Compose overlay gives Nginx the operator-facing TLS endpoint and keeps the app management endpoints on the Compose network for Prometheus. Startup checks wait for PostgreSQL and Redis. Once started, the app health check continues to depend on PostgreSQL during Redis outages because writes and catch-up use the durable event log. Presence can be temporarily unavailable. Apply the same configuration to both app copies so either can serve a reconnecting browser.

An isolated Compose project is the restore target. It starts only PostgreSQL, loads a logical backup in one transaction, and then starts the applications. Recreating the app containers with an earlier compatible image preserves the main project's database. A schema change that makes the old image incompatible requires a separate recovery decision. Keep an encrypted archive off-host before destroying the demo.

This topology demonstrates application-instance failure and recovery. The host and its data services remain shared failure points. Separate hosts and managed database/cache services would add availability boundaries and cost, which the first rehearsal does not require. [Staging runbook](../staging-operations.md) · [P10-M02](../phases/10-release-and-operations.md#p10-m02)
