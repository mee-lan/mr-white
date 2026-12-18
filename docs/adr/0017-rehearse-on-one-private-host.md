# ADR 0017 — Rehearse on one private host

**Status** — Staging design implemented locally for P10-M02. AWS provisioning awaits an eligible account and owner approval of the budget and access method.

Use the balanced Whiteboard topology on one Linux/amd64 EC2 host for the first cloud rehearsal. Terraform describes one instance, its encrypted EBS root volume, and a security group in an existing permitted subnet. An operator reaches loopback services through Session Manager or restricted SSH forwarding. No incoming browser, database, cache, or metrics traffic is allowed from the internet. Use runtime secrets for the database and JWT key and keep them outside Terraform and the deployment artifact.

The staging Compose overlay gives Nginx the operator-facing TLS endpoint and keeps the app management endpoints on the Compose network for Prometheus. Startup checks wait for PostgreSQL and Redis. Once started, the app health check continues to depend on PostgreSQL during Redis outages because writes and catch-up use the durable event log. Presence can be temporarily unavailable. Apply the same configuration to both app copies so either can serve a reconnecting browser.

An isolated Compose project is the restore target. It starts only PostgreSQL, loads a logical backup in one transaction, and then starts the applications. Recreating the app containers with an earlier compatible image preserves the main project's database. A schema change that makes the old image incompatible requires a separate recovery decision. Keep an encrypted archive off-host before destroying the demo.

This topology demonstrates application-instance failure and recovery. The host and its data services remain shared failure points. Separate hosts and managed database/cache services would add availability boundaries and cost, which the first rehearsal does not require. [Staging runbook](../staging-operations.md) · [P10-M02](../phases/10-release-and-operations.md#p10-m02)
