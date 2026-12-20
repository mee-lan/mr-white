# Phase 10 — Release and operations

[Roadmap](../../PLAN.md) · [Workflow and Definition of Done](../README.md)

## Objectives and prerequisites

Deliver a reproducible versioned portfolio release with operational evidence and a reviewer-facing demonstration.

Prerequisites — P09 for final release. Packaging can begin after P04-M04.

## Execution

Task order below follows dependencies within this phase. Status is maintained here. Completed entries describe integrated evidence, and historical test results are explicitly labeled.

<a id="p10-m01"></a>

## P10-M01 — Reproducible release artifact

Dependencies — P04-M04, final artifact includes later required increments.

| Task | State | Work and deliverable |
| --- | --- | --- |
| P10-M01-T01 | completed | Build one application image and provide a single-app quickstart and a two-app Nginx demo. |
| P10-M01-T02 | completed | Prepare owner-triggered image publication, immutable revision identification, and configuration and migration compatibility evidence. |

**Technical approach and trade-offs.** Build React assets and the executable Spring Boot JAR in separate Docker stages. Both demos use the same Linux/amd64 image with pinned inputs. The optional Nginx demo balances requests across two containers that share PostgreSQL, Redis, and a JWT key. Users register through the workspace. An owner-triggered GitHub Actions run publishes the tested image with a revision tag and digest.

**Acceptance and validation.** Fresh checkout produces the complete browser/API artifact. Compose demo starts required services and applies migrations. Image provenance links revision and successful checks.

**Initial check.** On 16 December 2026, the baseline Maven package built successfully and `java -jar` failed with `no main manifest attribute`. The release image now starts the repackaged Spring Boot JAR directly.

**Local evidence — 16 December 2026.**

- A clean source build produced a Linux/amd64 image running as UID/GID 10001 with the supplied revision label. Docker save and load retained its image ID.
- The single-app smoke passed against new PostgreSQL and Redis services. Flyway V1–V11 applied, the browser loaded the packaged workspace and registered users, the viewer write was rejected, and the drawing and retry identity survived app recreation.
- The Nginx smoke observed sequence 1 written on one app and delivered to an SSE subscriber on the other. It stopped the viewer's upstream, observed that browser reconnect through the surviving app, and verified the next save at sequence 2 and both strokes on reload.
- The compatibility smoke created data through Phase 09 at `39ab8d2`, replaced only the application, read the original state with the same session, retried sequence 1, and committed sequence 2. Migrations V1–V11 are identical to Phase 09.
- The pre-PR review reran the quickstart, Nginx, and Phase 09 compatibility checks against the image built from clean source. All three passed.
- Maven verification passed locally with 81 cases, six skipped, and zero Checkstyle violations. The existing Chromium suite initially timed out waiting for the SSE connection in its History recovery test while other checks were running. The full standalone rerun passed with 25 passed and one skipped. See the [release artifact runbook](../release-artifact.md) and the [local devlog](../devlog/2026-12-16-release-artifact.md) for commands and scope.

**Verified integration — 16 December 2026.** [PR #25](https://github.com/mee-lan/mr-white/pull/25) merged into `main` as [`0bb4351`](https://github.com/mee-lan/mr-white/commit/0bb4351c5ef8f6ba145a0e9d5331dd6fd8077baa). The [PR CI run](https://github.com/mee-lan/mr-white/actions/runs/49857988730) passed Maven verify, Chromium E2E, and the Linux/amd64 packaged-image smoke job on `57e0071`. The original owner-triggered Docker Hub job was merged and skipped in PR CI. The accepted Phase 09 capacity profile and manual snapshot policy still apply.

<a id="p10-m02"></a>

## P10-M02 — Deploy, observe, restore, and roll back

Dependencies — P10-M01 and P09-M02.

| Task | State | Work and deliverable |
| --- | --- | --- |
| P10-M02-T01 | review | The runbook documents the approved manual Azure design and pins the verified Docker Hub image. Subscription, region, budget, and operator access still need confirmation before provisioning. Revisit Terraform at handoff. |
| P10-M02-T02 | blocked | Local rehearsal passed. Azure deployment and cloud verification await subscription and region checks and owner authorization. |
| P10-M02-T03 | completed | The Docker Hub workflow is integrated through PR #33. The harmless probe and the first tested Whiteboard image both passed anonymous denial and signed-in pull by digest. |

**Technical approach and trade-offs.** Rehearse on a dedicated on-demand Azure Linux VM with an encrypted managed OS disk and restricted SSH access. Compose adds loopback HTTPS and private Prometheus scraping to the balanced topology. The stage keeps PostgreSQL as the health dependency and allows drawing during a transient Redis outage. Keep a short-lived off-host logical backup and use a previous compatible image for app rollback. The earlier AWS Terraform configuration remains as evidence from [PR #26](https://github.com/mee-lan/mr-white/pull/26). [Staging runbook](../staging-operations.md)

**Acceptance and validation.** Record deployed revision, health, authenticated smoke results, resource observations, successful restore and rollback, and migration compatibility. Document recovery limits and operating costs.

**Local evidence — 17 December 2026.** The initial staging configuration check failed because the HTTPS overlay did not exist. The implemented overlay validated and ran both apps with HTTPS, Secure cookies, an authenticated SSE ready frame, a WebSocket upgrade, and two private Prometheus scrape targets. A synthetic board stayed readable and accepted sequence 3 with app B and Redis stopped. Both JVM heap samples were visible (52 MiB and 59 MiB). This is a local observation, not an EC2 sizing result.

- **Restore.** The backup at sequence 1 restored into an isolated project. The restored app replayed the original stroke, kept the original write receipt, and accepted the next stroke at sequence 2. It rejected attempts to restore into the running project or an already populated database. The local rehearsal took 22.1 seconds from starting the recovery project through the first new save.
- **Rollback.** Replaced the candidate image ID `df541cf9c8b5` with the earlier compatible image ID `86de4dba4e5d`. The original database retained sequence 3 and accepted a new write at sequence 4. The local rehearsal took 14.5 seconds from service replacement through the first new save.
- **Terraform.** Formatting and validation passed. Four mocked-provider plans passed for Session Manager access, restricted SSH, broad SSH rejection, and missing operator access. No plan against a real AWS account has been run.
- **Pre-PR review.** The full local rehearsal passed again. Both containers matched the expected image ID before and after rollback, and both disposable projects were removed.

The [staging runbook](../staging-operations.md) records the original AWS proposal and the reusable Compose and recovery procedures. Cloud resource observations, restore and rollback timing, and the deployed image identity remain pending.

**Azure staging decision — 19 December 2026.** AWS phone verification blocked the first cloud rehearsal. Use a dedicated 8 GiB Azure VM for the private rehearsal, with a 4 GiB production candidate subject to measurement. Start with manual Azure provisioning and revisit Terraform at handoff. The owner controls VM creation. [Manual staging procedure](../staging-operations.md#create-the-vm-in-the-azure-portal)

**GHCR workflow review.** `actionlint` and local dispatch and rerun checks passed for the GHCR-only workflow. The Linux/amd64 image from `88579fe` passed both local Compose smoke paths, including cross-instance SSE and browser reconnect. Saving and loading it preserved the image ID and source label. Successful and failed push responses were simulated locally before hosted verification.

**GHCR publication and visibility.** [PR #28](https://github.com/mee-lan/mr-white/pull/28) merged as `f38119cfcfbba090ca457892cf986f15ebf4a982`. [CI run #33](https://github.com/mee-lan/mr-white/actions/runs/50517109254) passed Maven verify, Chromium E2E, and the packaged-image smoke tests before publishing that revision. The registry reported `ghcr.io/mee-lan/mr-white@sha256:1b8e1b5b57fb031ac47fe5d9e14bbc5cb8d25501ff5f0c6cb292468d03a229c5`. A registry client using a token issued without credentials retrieved the matching manifest with HTTP 200. The package fails the private staging requirement. GitHub does not support returning a public package to private visibility. [GitHub package visibility](https://docs.github.com/en/packages/learn-github-packages/configuring-a-packages-access-control-and-visibility)

**Private staging publish blocked — 20 December 2026.** [PR #29](https://github.com/mee-lan/mr-white/pull/29) merged as `dfe6502` after verify-only CI passed. [The first staging dispatch](https://github.com/mee-lan/mr-white/actions/runs/50521005723) and its failed-jobs rerun both reached sequence 1 and reconnected the browser after stopping an app. The next authenticated owner stroke returned HTTP 403 instead of HTTP 201. Maven and Chromium E2E passed. Both attempts skipped publication and the private pull check. The cause of the HTTP 403 is still unconfirmed.

**Local comparison.** Built the same source revision as a Linux/amd64 image and ran the unchanged packaged smoke script. Both Compose paths passed locally, including cross-instance delivery, reconnect, and the post-failover save. The failure remains reproducible in the hosted run.

**Smoke diagnosis.** A local rerun reproduced the owner 403. Smoke-only Spring Security logs recorded a CSRF rejection on the surviving app. The scripted POSTs had shared cookies with browser pages issuing background requests during recovery. The test now snapshots each signed-in session into its own request context and opens fresh connections across restarts. It checks that the owner can still read, retry sequence 1, and save sequence 2. It also checks the viewer's 403 reason and confirms that the rejected write leaves the board at sequence 2.

**Staging publish attempt — 20 December 2026.** [PR #30](https://github.com/mee-lan/mr-white/pull/30) merged as `7790a47`. In [CI run #38](https://github.com/mee-lan/mr-white/actions/runs/50587954869), Maven, Chromium, and the packaged image smoke tests passed. GHCR accepted the workflow login but denied the push to `mee-lan/mr-white-staging`, so the digest pull job was skipped. The existing package is marked Public in GitHub Packages. An anonymous manifest request succeeded for its existing digest `sha256:3d450414fcd857641946d4da2b8c5bcd1ba00910799c2ccf452585421ce8ed7c`, even though the workflow's anonymous tag-list preflight returned 403. A tag-list denial alone is insufficient to establish package privacy.

**Revised GHCR destination at the time.** The signed-in GitHub Packages list had no entry for `mr-white-private-staging`. The workflow used that name and checked GitHub package metadata before publication.

**Private access verification failed — 20 December 2026.** [PR #31](https://github.com/mee-lan/mr-white/pull/31) merged as `84d11ed`. [CI run #40](https://github.com/mee-lan/mr-white/actions/runs/50589428536) passed Maven, Chromium, and both packaged smoke tests. GitHub package metadata returned 404 before the first push. GHCR published `ghcr.io/mee-lan/mr-white-private-staging@sha256:3f191420f762443875f721b6e7db7312ef8b6c91c3e250f4cd10ee63ff72c6c2`, but CI and a separate local credential-free GHCR request both retrieved the manifest. The signed-in pull was skipped after the privacy assertion failed. The reason for the unexpected visibility is unconfirmed. Do not use this image as the private staging artifact.

**Docker Hub staging decision — 20 December 2026.** The owner created the private `meelan404/mr-white-staging` repository and authorized a harmless registry probe. The release workflow checks repository visibility before pushing, then verifies anonymous denial and an authenticated pull by digest. A separate owner-triggered run publishes the tested Whiteboard artifact after the probe passes. [Release workflow](../release-artifact.md#publish-through-github-actions)

**First Docker Hub probe.** [CI run #42](https://github.com/mee-lan/mr-white/actions/runs/50592908856) passed the repository privacy check and pushed the harmless probe. GitHub skipped its downstream verifier because the probe intentionally skips the app test jobs. An independent request for the published digest was denied anonymously with HTTP 401. The verifier now explicitly requires a successful push, an uncanceled run, and a repository-owner trigger. A signed-in CI pull still needs to be verified on `main`.

**Docker Hub probe verified — 20 December 2026.** [PR #33](https://github.com/mee-lan/mr-white/pull/33) merged as `bc8056f` after [PR CI](https://github.com/mee-lan/mr-white/actions/runs/50593753257) passed. [CI run #44](https://github.com/mee-lan/mr-white/actions/runs/50594042483) pushed only the scratch probe. Docker Hub reported private repository visibility and returned HTTP 401 to an anonymous manifest request. A fresh runner signed in, pulled `docker.io/meelan404/mr-white-staging@sha256:2f423161b68dbc8aaa1d4fcc0fd5aa85cc83bac9fdb0ee31acaec1b2d0403037`, and confirmed the probe label. The signed-in pull digest matched the push digest. Whiteboard publication and Azure provisioning were outside this run.

**Whiteboard image verified — 20 December 2026.** The owner dispatched `publish-staging` on `main` at `bc8056f798845a580a1c6e90aeaf6b60a69d037c`. [CI run #45](https://github.com/mee-lan/mr-white/actions/runs/50594377813) passed Maven, Chromium E2E, and both packaged smoke paths. The publisher loaded and checked the tested image before pushing `docker.io/meelan404/mr-white-staging@sha256:e4d3b084a10872b08bf3965a0776e8de32c7588ea95efa5dd062400024c68404`. A separate runner got HTTP 401 on the anonymous manifest request, signed in, pulled the same digest, and verified the revision label. This provides the verified staging artifact. Azure provisioning remains on hold.

<a id="p10-m03"></a>

## P10-M03 — Portfolio handoff and completion

Dependencies — P10-M02 and all required roadmap outcomes.

| Task | State | Work and deliverable |
| --- | --- | --- |
| P10-M03-T01 | backlog | Review requirement dispositions, resolve release-blocking gaps, and collect architecture, decisions, measured results, known limits, and a short demo. |
| P10-M03-T02 | backlog | Prepare release notes and publication drafts for owner review, then record authorized release/publication outcomes. |

**Technical approach and trade-offs.** Keep commands reproducible and explain what each result proves. Link selected PRs and ADRs. A permanent public demo URL is optional.

**Acceptance and validation.** A new reviewer can run the demo and understand drawing, history, forks, concurrency, and recovery. Required requirements are accepted with evidence, optional backlog is explicit, and the owner approves release.

**Evidence or first check.** Rehearse the README journey from a fresh environment and review the final requirement-to-evidence cross-reference.

## Phase completion and exclusions

Complete when all required tasks meet their milestone acceptance and the [shared Definition of Done](../README.md#definition-of-done). Deliverables are the working increments above, regression evidence, updated API/setup/design references where affected, and recorded decisions.

Excluded — Unapproved cloud spending, automatic external publication, and perpetual public-service operation.

## Decisions and next action

P10-M01 is complete. P10-M02 has passed its local rehearsal and verified private registry delivery. Review the updated runbook, confirm the subscription, region, and budget, and prepare a verified compatible rollback image. Azure provisioning remains on hold pending separate owner authorization.

## Change record

| Date | Change | Reason and evidence |
| --- | --- | --- |
| 2026-12-07 | Establish P10 milestone IDs and this phase ledger. | Owner-approved consolidation. See [migration record](../devlog/documentation-consolidation.md). |
| 2026-12-16 | Complete P10-M01 after verified integration. | [PR #25](https://github.com/mee-lan/mr-white/pull/25) merged at [`0bb4351`](https://github.com/mee-lan/mr-white/commit/0bb4351c5ef8f6ba145a0e9d5331dd6fd8077baa) after all three CI checks passed. |
| 2026-12-17 | Validate the P10-M02 staging design locally. | [Staging rehearsal devlog](../devlog/2026-12-17-staging-rehearsal.md) records HTTPS, metrics, restore, and rollback evidence. |
| 2026-12-19 | Select Azure for the first cloud rehearsal and replace the Docker Hub workflow with GHCR under P10-M02-T03. | AWS phone verification blocked cloud work. Use one registry for staging and portfolio releases, with manual Azure provisioning to follow. |
