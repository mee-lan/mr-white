# Private staging and recovery rehearsal

P10-M02 uses a dedicated Linux/amd64 Azure VM for the first private cloud rehearsal. Docker Compose runs two Whiteboard app containers, NGINX, PostgreSQL, Redis, and private Prometheus. Losing one app is recoverable. Losing the host brings down the stack. The first cloud rehearsal passed and its dedicated resources were removed. Any new provisioning requires owner authorization. Reflash stays outside the rehearsal resource group. Revisit Terraform at handoff. [Phase plan](phases/10-release-and-operations.md#p10-m02) · [Release artifact](release-artifact.md)

## Rehearse locally

Use Linux, Docker with Compose v2.24.4 or later, OpenSSL, Python 3, and two distinct, locally available Linux/amd64 Whiteboard images with compatible Flyway migrations. Use [the image build instructions](../README.md#run-the-packaged-demo) for the candidate. The [Phase 09 compatibility build](release-artifact.md#database-compatibility) can supply an earlier image for a rehearsal.

```sh
WHITEBOARD_IMAGE=whiteboard:local \
  WHITEBOARD_ROLLBACK_IMAGE=whiteboard:p09-compat \
  python3 ops/staging/rehearse.py
```

The rehearsal creates a temporary trusted certificate, synthetic credentials, two isolated Compose projects, and a database archive. It checks HTTPS and Secure cookies, authenticated SSE and WebSocket upgrade, two Prometheus scrape targets, and a write during an app and Redis outage. It backs up after stroke 1, restores it into a separate database, and verifies the restored retry still returns sequence 1. It then switches the original project to the rollback image and shows that the strokes saved after the backup are still there. The script reports elapsed restore and rollback times and cleans up its own projects.

## Prepare the rehearsal

1. Complete the [read-only subscription and region checks](#check-the-subscription-and-region) and confirm the owner's spending authorization. Use the selected region's prices and account offer. Where credits are shared, account for Reflash's expected usage as well. [Azure pricing calculator](https://azure.microsoft.com/en-us/pricing/calculator/)
2. Use the verified private image from [CI run #45](https://github.com/mee-lan/mr-white/actions/runs/50594377813). It was built from `bc8056f798845a580a1c6e90aeaf6b60a69d037c`. CI confirmed HTTP 401 for anonymous manifest access and a signed-in pull of the same digest.

   ```text
   docker.io/meelan404/mr-white-staging@sha256:e4d3b084a10872b08bf3965a0776e8de32c7588ea95efa5dd062400024c68404
   ```

3. Have a separate Docker Hub **Read Only** token ready for the VM. The write token stays in GitHub Actions. Prepare a distinct Linux/amd64 rollback image before the rehearsal. The [Phase 09 compatibility build](release-artifact.md#database-compatibility) is a candidate. Test the actual image pair on an isolated database, record Flyway compatibility and each image identity, and prepare the earlier image for transfer. If using a local archive, record its checksum, transfer it over SSH, and verify the checksum and loaded Docker image ID before use. [Docker Hub tokens](https://docs.docker.com/security/access-tokens/personal-access-tokens/)

## Check the subscription and region

These checks do not require creating a resource group or VM.

1. In the Azure portal, search for **Subscriptions**. Confirm the subscription's offer and that it is enabled. For **Azure for Students**, open the [Azure Sponsorships portal](https://www.microsoftazuresponsorships.com/) with the same account and record the remaining balance and expiry. If your credits come from another offer, use its billing view. [Student credit balance](https://learn.microsoft.com/en-us/azure/cost-management-billing/manage/azurestudents-subscription-disabled)
2. In **Virtual machines → Create → Azure virtual machine**, use the form to view sizes. Select the subscription, candidate region, and Ubuntu Server 24.04 LTS x64. Open **Size → See all sizes** and search for `B2as_v2`. Record whether `Standard_B2as_v2` is selectable. If it is disabled or absent, record the reason and try another eligible region. Exit the form without creating a resource group or deploying. A selectable SKU does not reserve capacity. [Azure SKU availability](https://learn.microsoft.com/en-us/azure/azure-resource-manager/troubleshooting/error-sku-not-available) · [Azure VM sizes](https://learn.microsoft.com/en-us/azure/virtual-machines/sizes/general-purpose/basv2-series)
3. In **Quotas → My quotas**, filter to **Compute**, the same subscription, and the same region. Confirm at least two free vCPUs in both the regional total and the VM family quota for the selected size. Record usage and limits. [Azure quota details](https://learn.microsoft.com/en-us/azure/quotas/view-quotas)

## Create the VM in the Azure portal

Follow this section only after the owner authorizes provisioning. The names below are for the dedicated Whiteboard environment. [Azure portal quickstart](https://learn.microsoft.com/en-us/azure/virtual-machines/linux/quick-create-portal)

| Area | Settings to review |
| --- | --- |
| Resource group | Create `rg-whiteboard-staging` in the approved subscription and region. Keep every rehearsal resource in that group. |
| Network security group | Create `nsg-whiteboard-staging` in the same group and region. Add one inbound TCP rule for destination port 22, from the operator's current public IPv4 `/32`. Leave the default internet-deny rule in place and review effective rules on the NIC after deployment. |
| VM basics | Create `vm-whiteboard-staging` with Ubuntu Server 24.04 LTS x64 and `Standard_B2as_v2` (2 vCPUs, 8 GiB RAM). Use on-demand capacity and SSH public key authentication for `azureuser`. Choose no automatic public inbound ports. |
| Disk | Select a 64 GiB Standard SSD LRS managed OS disk with platform-managed encryption and delete-with-VM enabled where available. Docker's PostgreSQL volume lives on this disk. |
| VM networking | Create a dedicated virtual network and subnet. Give the NIC a Standard static public IPv4 address for restricted SSH and explicit outbound access. Select the dedicated NSG under the advanced NIC settings. Review the portal summary for unexpected resources before creation. |

Ports 80, 443, 8443, 9090 and the database, cache, and Spring ports need no Azure inbound allow rules. Review the effective NSG rules before connecting. If the operator IP changes, replace the SSH `/32` rule with the current address. [Azure SSH](https://learn.microsoft.com/en-us/azure/virtual-machines/linux-vm-connect) · [Explicit outbound access](https://learn.microsoft.com/en-us/azure/virtual-network/ip-services/default-outbound-access) · [Managed disk encryption](https://learn.microsoft.com/en-us/azure/virtual-machines/disk-encryption)

## Install and start Whiteboard

1. Connect as `azureuser` using the configured SSH private key and verify the host key. Install Docker Engine and its Compose v2 plugin using [Docker's Ubuntu instructions](https://docs.docker.com/engine/install/ubuntu/). Use the same trusted operator account for Docker login, pulls, and Compose. If granting access through the `docker` group, treat that membership as root-equivalent and log in again before continuing. Confirm `docker version` and Compose v2.24.4 or later.
2. Clone the repository on the VM and use the verified image's source revision for the Compose files:

   ```sh
   git clone https://github.com/mee-lan/mr-white.git "$HOME/whiteboard-stage"
   cd "$HOME/whiteboard-stage"
   git switch --detach bc8056f798845a580a1c6e90aeaf6b60a69d037c
   ```

3. On the VM, prepare short-lived TLS for the loopback browser endpoint. The following creates `tls.crt` and `tls.key` in the path used by NGINX. Copy only the public certificate back through SSH and trust it for this rehearsal in the operator's browser. Remove that trust after teardown. Confirm the certificate fingerprint across the transfer and use the stable endpoint `https://127.0.0.1:8443`.

   ```sh
   umask 077
   install -d -m 700 "$HOME/.config/whiteboard-stage/tls"
   tls_dir="$HOME/.config/whiteboard-stage/tls"
   openssl req -x509 -newkey rsa:2048 -noenc -days 2 \
     -subj '/CN=127.0.0.1' -addext 'subjectAltName=IP:127.0.0.1' \
     -keyout "$tls_dir/tls.key" -out "$tls_dir/tls.crt"
   openssl x509 -in "$tls_dir/tls.crt" -noout -fingerprint -sha256
   ```

4. Create the following runtime file once. It supplies an independent database password and signing key for the rehearsal. Retain the file for restarts, restore, and rollback.

```sh
umask 077
(
  set -eu
  set -C
  db_password=$(openssl rand -hex 24)
  jwt_key=$(openssl rand -base64 32)
  {
    printf '%s\n' 'export WHITEBOARD_IMAGE=docker.io/meelan404/mr-white-staging@sha256:e4d3b084a10872b08bf3965a0776e8de32c7588ea95efa5dd062400024c68404'
    printf "export WHITEBOARD_DB_PASSWORD='%s'\n" "$db_password"
    printf "export WHITEBOARD_AUTH_JWT_KEY='%s'\n" "$jwt_key"
    printf '%s\n' 'export WHITEBOARD_TLS_DIR="$HOME/.config/whiteboard-stage/tls"'
  } > "$HOME/.config/whiteboard-stage/runtime.env"
)
. "$HOME/.config/whiteboard-stage/runtime.env"
```

Sign in with `docker login --username meelan404` and supply the Read Only token at the password prompt. Keep the token out of the runtime file and shell history. Pull and verify the revision before startup:

```sh
docker image pull --platform linux/amd64 "$WHITEBOARD_IMAGE"
docker image inspect "$WHITEBOARD_IMAGE" \
  --format '{{.Os}}/{{.Architecture}} {{index .Config.Labels "org.opencontainers.image.revision"}}'
sh ops/staging/compose.sh whiteboard-stage up -d --wait
sh ops/staging/compose.sh whiteboard-stage ps
```

The inspection should report `linux/amd64` and `bc8056f798845a580a1c6e90aeaf6b60a69d037c`. Source the runtime file again in each new VM shell. From the laptop, open a separate tunnel and keep it running:

```sh
ssh -N -o ExitOnForwardFailure=yes -i '<path-to-private-key>' \
  -L 127.0.0.1:8443:127.0.0.1:8443 \
  -L 127.0.0.1:9090:127.0.0.1:9090 \
  'azureuser@<vm-public-ip>'
```

Replace the SSH placeholders before running the command. Open Whiteboard at `https://127.0.0.1:8443` and Prometheus at `http://127.0.0.1:9090`. On the VM, use `docker port` on the NGINX and Prometheus containers to confirm loopback bindings. The other containers should have no host port mappings.

## Verify private staging

1. Use two browser profiles with synthetic owner and viewer accounts. In the owner profile, create a board, invite the viewer, and save one stroke. Check the viewer's live update, refresh both profiles, and verify that the stroke remains readable. Confirm the viewer cannot write and the board's sequence stays at 1. Take the backup at this checkpoint before continuing.
2. With both apps healthy, confirm an authenticated SSE stream and the presence WebSocket in the browser network panel. To prove cross-instance delivery, open a viewer stream, save a stroke as owner, observe the matching SSE event, then close the stream to flush its NGINX access-log entry. Compare the POST upstream with the SSE upstream in `sh ops/staging/compose.sh whiteboard-stage logs nginx`. A matching event from a different upstream proves cross-instance delivery. If both requests used the same upstream, reconnect and repeat on a separate disposable verification board to keep the recovery checkpoint clear.
3. Stop the app serving the viewer and observe the viewer reconnect to the other app. Confirm a new owner save succeeds and that the viewer is still denied a write. Restore both apps afterward. For the Redis check, stop Redis after startup and verify durable reads and writes on a surviving app. Check catch-up after reconnect, then start Redis and confirm presence recovers.
4. In Prometheus, verify both targets with `up{job="whiteboard"}`, observe `whiteboard_events_committed_total`, and inspect JVM heap with `sum by (instance) (jvm_memory_used_bytes{job="whiteboard",area="heap"})`. Check that NGINX blocks `/actuator/health`. Record `docker stats --no-stream`, disk usage, and Azure CPU credits if available. Record actual observations for the rehearsal VM before drawing production sizing conclusions.

## Back up and restore a board

Store one encrypted copy of the synthetic demo archive off-host. Seven days is the proposed retention. The archive contains account and board data. Copy it over SSH to private encrypted storage and verify its checksum before teardown. The Azure managed OS disk preserves Docker data across a normal stop, deallocation, and restart.

```sh
backup_dir="$HOME/.config/whiteboard-stage/backups"
install -d -m 700 "$backup_dir"
archive="$backup_dir/board.dump"
sh ops/staging/database.sh backup whiteboard-stage "$archive"
sha256sum "$archive"
```

Use a separate shell on the VM for the restore project. Source the runtime file and select alternate loopback ports:

```sh
. "$HOME/.config/whiteboard-stage/runtime.env"
export WHITEBOARD_STAGING_PORT=8444 WHITEBOARD_METRICS_PORT=9091
sh ops/staging/compose.sh whiteboard-restore up -d --wait postgres
sh ops/staging/database.sh restore whiteboard-restore "$HOME/.config/whiteboard-stage/backups/board.dump"
sh ops/staging/compose.sh whiteboard-restore up -d --wait
```

The restore command requires an empty database and a project with only PostgreSQL running. It restores the logical archive in one transaction. Open another SSH tunnel using `-L 127.0.0.1:8444:127.0.0.1:8444` and, if needed, `-L 127.0.0.1:9091:127.0.0.1:9091`. Use a separate browser profile for `https://127.0.0.1:8444` because cookies are scoped to the host across ports. Sign in, verify the sequence 1 checkpoint, and save a new stroke at sequence 2. Record the checkpoint and elapsed time through the first new save. Later writes on the original board are outside the archive. [PostgreSQL 17 backup](https://www.postgresql.org/docs/17/app-pgdump.html) · [Restore](https://www.postgresql.org/docs/17/app-pgrestore.html)

## Roll back the app

Record the deployed candidate and previous image identities and the observed Flyway schema. Before replacement, verify that the earlier app supports the current schema. If compatible, set `WHITEBOARD_IMAGE` to the previous image identity and recreate the two apps on the original project's volume:

```sh
export WHITEBOARD_IMAGE='<previous compatible image>'
sh ops/staging/compose.sh whiteboard-stage up -d --pull never --no-deps --wait app-a app-b
```

Repeat login, save, reload, and metrics checks. Confirm the original project still includes writes made after the backup, then save the next stroke and record elapsed time through the first new save. Existing streams may reconnect as app containers restart. A rollback leaves the current database in place. If the old app cannot use the current schema, rehearse a separate restore to the chosen recovery point and record which later writes would need recovery before any cutover.

## Estimate and close the demo

1. Before provisioning, price the approved region's 8 GiB Linux VM, 64 GiB managed SSD, and Standard static IPv4 for the expected running time. Include any disk transactions and chargeable transfer. Record the estimate and remaining credit. The proposed rehearsal cap is $5 and the proposed run window is eight hours. [Azure pricing calculator](https://azure.microsoft.com/en-us/pricing/calculator/)
2. Keep the verified off-host backup and private rehearsal evidence. Record the deployed and rollback identities, Flyway schema, health, role checks, delivery, metrics, restore and rollback timings, and limitations in the [phase ledger](phases/10-release-and-operations.md#p10-m02). Close the tunnels and remove the temporary browser trust.
3. Once the owner approves teardown, inspect the resource group contents and delete only the dedicated Whiteboard group. Verify the VM, OS disk, NIC, and public IP are gone. Inspect Cost Management after usage posts, including any retained resources. If pausing, confirm Azure shows **Stopped (deallocated)**. An allocated VM can still incur compute charges. A retained disk and static IP can still incur charges after deallocation. [Azure VM billing](https://learn.microsoft.com/en-us/azure/virtual-machines/states-billing) · [Public IP pricing](https://azure.microsoft.com/en-us/pricing/details/ip-addresses/)
