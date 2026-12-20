# Private staging and recovery rehearsal

P10-M02 uses one Linux/amd64 host. Terraform describes the AWS host and its access rules. Compose runs the same two Whiteboard app containers, Nginx, PostgreSQL, and Redis used in the balanced demo, with HTTPS and Prometheus added for staging. Both apps share the signing key and PostgreSQL data. Losing one app is recoverable. Losing the host brings down the entire stack. [Phase plan](phases/10-release-and-operations.md#p10-m02) · [Release artifact](release-artifact.md)

## Rehearse locally

Use Linux, Docker with Compose v2.24.4 or later, OpenSSL, Python 3, and two distinct, locally available Linux/amd64 Whiteboard images with compatible Flyway migrations. Use [the image build instructions](../README.md#run-the-packaged-demo) for the candidate. The [Phase 09 compatibility build](release-artifact.md#database-compatibility) can supply an earlier image for a rehearsal.

```sh
WHITEBOARD_IMAGE=whiteboard:local \
  WHITEBOARD_ROLLBACK_IMAGE=whiteboard:p09-compat \
  python3 ops/staging/rehearse.py
```

The rehearsal creates a temporary trusted certificate, synthetic credentials, two isolated Compose projects, and a database archive. It checks HTTPS and Secure cookies, authenticated SSE and WebSocket upgrade, two Prometheus scrape targets, and a write during an app and Redis outage. It backs up after stroke 1, restores it into a separate database, and verifies the restored retry still returns sequence 1. It then switches the original project to the rollback image and shows that the strokes saved after the backup are still there. The script reports elapsed restore and rollback times and cleans up its own projects.

## Start private staging

After the owner authorizes provisioning and the account is available, verify the account's permitted region, EC2 types, subnet, instance-profile or SSH permissions, expiry, and budget. The [Terraform configuration](../ops/staging/terraform/main.tf) reuses an allowed subnet with outbound internet access. It creates one EC2 instance, an encrypted 20 GiB gp3 root disk, and one security group. Session Manager is the preferred access path if the account can use an existing instance profile and the chosen AMI has SSM Agent. The SSH fallback requires an existing key pair and the operator's IPv4 address with `/32`. The public IPv4 address allows outbound traffic for updates, image pulls, and SSM. The security group has no web ingress.

Before using AWS credentials, validate the Terraform configuration locally:

```sh
terraform -chdir=ops/staging/terraform fmt -check
terraform -chdir=ops/staging/terraform init -backend=false
terraform -chdir=ops/staging/terraform validate
terraform -chdir=ops/staging/terraform test
```

The Terraform tests use a mocked provider to check operator access, encrypted storage, and rejection of a broad SSH rule. For an approved AWS rehearsal, supply the real account values using [the example inputs](../ops/staging/terraform/terraform.tfvars.example). Review a saved `terraform plan` on the intended account and apply that plan only after review. EC2 setup uses an Ubuntu 24.04 x86-64 AMI and the [Docker Engine and Compose plugin installation instructions](https://docs.docker.com/engine/install/ubuntu/). Keep AWS credentials, Terraform state, plan files, and deployment secrets private.

Give staging its own signing key and PostgreSQL password. Save the runtime settings in a private file outside version control with permissions `0600`. Reuse those values on restart and rollback. Point `WHITEBOARD_IMAGE` at a verified Docker Hub digest after an authorized publication, or transfer a locally verified image archive separately and record its archive checksum and loaded image ID. Compose runs the supplied image. [Private Docker Hub access](release-artifact.md#publish-through-github-actions)

```sh
export WHITEBOARD_IMAGE='<verified image reference>'
export WHITEBOARD_DB_PASSWORD='<stored staging password>'
export WHITEBOARD_AUTH_JWT_KEY='<stored Base64 signing key>'
export WHITEBOARD_TLS_DIR='/path/to/private/tls'
sh ops/staging/compose.sh whiteboard-stage up -d --wait
```

Put `tls.crt` and `tls.key` in that directory. For a private rehearsal, use a certificate trusted by the operator's browser with a subject alternative name matching the browser endpoint, such as `127.0.0.1`. Use [Session Manager port forwarding](https://docs.aws.amazon.com/systems-manager/latest/userguide/session-manager-working-with-sessions-start.html#sessions-start-port-forwarding) or SSH forwarding for host ports 8443 and 9090. Keep the local port and HTTPS URL stable across the user journey. Open the workspace at `https://127.0.0.1:8443` and Prometheus at `http://127.0.0.1:9090` through the tunnels. Only HTTPS and Prometheus ports bind to the host, and both bind to loopback.

Nginx handles TLS, preserves the browser origin for presence, and forwards WebSocket upgrades and SSE. It blocks the actuator path. Prometheus scrapes the two Spring management listeners over the Compose network. After startup, the readiness decision still depends on PostgreSQL. A Redis outage can interrupt presence or live notices while authenticated writes and catch-up remain available. Use `up{job="whiteboard"}` to confirm both targets, `whiteboard_events_committed_total` to observe saves, and `sum by (instance) (jvm_memory_used_bytes{job="whiteboard",area="heap"})` to observe the heap on each app. Nginx logs show which upstream handled a request. Use `docker stats` for the host's container memory and CPU observations.

## Back up and restore a board

Store one encrypted copy of the synthetic demo archive off-host and retain it for seven days unless the owner chooses otherwise. The archive contains account and board data. Keep it private and provision the target's database owner through Compose before restoring. The encrypted EBS root volume preserves Docker data during a normal stop/start, and the Terraform instance deletes that disk on termination.

```sh
sh ops/staging/database.sh backup whiteboard-stage /private/export/board.dump
sh ops/staging/compose.sh whiteboard-restore up -d --wait postgres
sh ops/staging/database.sh restore whiteboard-restore /private/export/board.dump
WHITEBOARD_STAGING_PORT=8444 WHITEBOARD_METRICS_PORT=9091 \
  sh ops/staging/compose.sh whiteboard-restore up -d --wait
```

The restore command requires an empty database and a project with only PostgreSQL running. It runs the logical restore in one transaction. Open the restored workspace on a separate browser profile and tunnel port because browser cookies are scoped to the host across ports. Sign in, verify the expected board and stroke count, and save a new stroke. Record the archive's checkpoint and how long the rehearsal took. An archive made after sequence 1 does not contain a later save at sequence 2. [PostgreSQL 17 backup](https://www.postgresql.org/docs/17/app-pgdump.html) · [Restore](https://www.postgresql.org/docs/17/app-pgrestore.html)

## Roll back the app

Record the deployed candidate and previous image identities and the observed Flyway schema. Before replacement, verify that the earlier app supports the current schema. If compatible, set `WHITEBOARD_IMAGE` to the previous image identity and recreate the two apps on the original project's volume:

```sh
export WHITEBOARD_IMAGE='<previous compatible image>'
sh ops/staging/compose.sh whiteboard-stage up -d --no-deps --wait app-a app-b
```

Repeat login, save, reload, and metrics checks. Existing live streams may reconnect as app containers restart. A rollback leaves the current database in place. If the old app cannot use the current schema, rehearse a separate restore to the chosen recovery point and record which later writes would need recovery before any cutover.

## Estimate and close the demo

Using sample US East rates before credits, a `t3.medium` with standard CPU credits, one public IPv4 address, and 20 GiB gp3 is about **$0.39 for eight hours** if all resources are removed after the rehearsal, or **$35.62 for 730 hours**. These estimates exclude taxes, backup storage, and transfer. Confirm the real price and account eligibility before applying. A **$5 rehearsal budget** is proposed. Stopping retains disk charges, while teardown removes the instance and its attached root disk. Verify the off-host backup before teardown and inspect what remains billable. [EC2 estimates](https://docs.aws.amazon.com/prescriptive-guidance/latest/optimize-costs-microsoft-workloads/right-size-selection.html) · [IPv4 pricing](https://aws.amazon.com/vpc/pricing/) · [EBS pricing](https://aws.amazon.com/ebs/pricing/)

Record the verified image, schema, health, smoke, metrics, restore and rollback results in the phase ledger after the cloud rehearsal. The local fixture supplies evidence for the same procedures without cloud infrastructure.
