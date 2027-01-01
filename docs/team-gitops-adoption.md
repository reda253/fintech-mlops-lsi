# Team GitOps adoption plan (Refs #40)

## Current transport decision - D69

Reda approved local kind delivery for Argo CD, Redis, Dex, Sealed Secrets and PostSync only. Follow [local delivery](local-kind-controller-delivery.md): fresh blocking scans, private archives, configuration-digest tags, `Never` and verification on all three nodes. Historical GHCR controller/PostSync prerequisites below are superseded; application image policies and Secrets are unchanged. The final corrected Argo export and reviewed generated patches are still required: never deploy old lab images. Keep redistribution/publication blocks and the suspended watcher. Shared adoption still needs a recent verified backup/restore plan, full candidate Git SHA, its exact rendered/live Argo diff, all node receipts and explicit team authorization. This PR authorizes no load, sync or resource adoption.


This is a candidate for manual adoption, not a deployment instruction.
The team-release overlay pins the eight application images from GHCR run
43243659942, attempt 1, source 64b1d7d. The Git revision containing the
adoption manifests is a separate revision from the image source commit.

The Argo CD project allows only the project repository and Deployments,
Services, ConfigMaps and Ingresses in the existing fintech namespace. The
Application has no auto-sync or cascading deletion finalizer, has pruning
disabled, and fails if another Application tracks a resource. These are
Application-level rules, not a replacement for controller RBAC. The candidate
does not include PostgreSQL, RabbitMQ, PVCs, Secrets, ingress-test, ML workloads
or the simulator. The existing Ingress and TLS reference remain unchanged.

## Read-only review (Windows CMD)

Run from the repository root:

```cmd
python -B -m unittest discover -s deploy/bootstrap -p test_team_adoption.py
python -B deploy/bootstrap/check_team_adoption.py --inventory "%USERPROFILE%\Downloads\registry-release (1)\registry-release.json"
kubectl kustomize deploy/gitops/team/bootstrap
```

The checker compares the rendered digests with the inventory, and checks
resource identities, Deployment/Service selectors, replica counts and existing
Argo tracking annotations or owner references. It does not read Secrets or
apply resources. It is a structural check, not the full Argo CD diff.

For the Kubernetes dry-run diff, if Windows cannot find diff.exe, temporarily
add Git for Windows' tools to the PATH in this CMD window:

```cmd
set "PATH=%ProgramFiles%\Git\usr\bin;%PATH%"
kubectl --context kind-fintech diff -k deploy/overlays/team-release
```

Exit 1 means differences; an exit code above 1 means the check failed.
On 12 November 2026 the structural and dry-run checks passed: the eight
Deployments change image, and Auth also switches ConfigMap and gains three
Secret references. A new Auth ConfigMap is rendered. Existing Services and
Ingress showed no change in the Kubernetes diff. The old Auth ConfigMap and
ingress-test were outside the candidate. No resources were changed.

## Before approval for the first sync

1. Agree with Reda on a maintenance window and keep team access restricted
   until the Auth and ingress checks pass. Verify PostgreSQL backups and a
   recovery procedure using the [PostgreSQL rehearsal](postgres-backup-restore.md).
   Do not assume reverting only the image reverses
   Flyway V2 or the D47 account changes.
2. Install and verify Argo CD and Sealed Secrets separately on the intended
   cluster, with a private Argo CD API, and test backup of the new sealing
   key. Do not reuse keys from either lab.
3. Prepare the dedicated signing key and initial admin out of band. Use
   the target cluster's certificate, strict scope, and the exact names
   auth-signing and auth-bootstrap-admin in fintech. Customer also requires
   the stable customer-hmac Secret described in
   [Customer wiring](customer-hmac-seed.md); never regenerate it for populated
   data. Verify the generated
   Secrets exist without displaying their values. The Application does not
   manage these Secrets. Do not reuse or disclose real credentials in Git,
   command logs or chat.
4. Register the project/Application only after the above gates. Review the
   full Argo CD diff at the exact approved manifest commit: no deletions,
   selector changes, unrelated resources or loss of ownership labels.
   Confirm GHCR pull access and node capacity for rolling updates.
5. With explicit approval, sync that revision manually, without Prune,
   Force or Replace. Stop on any rollout, migration or health failure.
   Verify the eight rollouts, frontend HTTPS, anonymous 401, all three demo
   logins denied, a working named ADMIN, and unchanged PostgreSQL/RabbitMQ
   resources and PVCs. Verify real frontend login separately; the Auth lab
   does not prove the frontend is configured for it.

Once the named admin is verified, arrange individual accounts and remove the
bootstrap references in a reviewed follow-up before removing their Secret.
Do not rerun the old first-install bundle on the adopted cluster. Continuous
sync, app-of-apps and rollback validation remain follow-up work for #40.


## 26 December checkpoint — prepared, not adopted

Exact inspected candidate Git revision: `376fc6853990eb721b2a061064924a104a20ca92`. This is the reviewed-source baseline for the inventory below, NOT an authorization to deploy the old image release. Publication and the final digest-reference PR will produce a new exact candidate; approve that full SHA before sync. Do not substitute a moving main branch in a recorded Argo diff.

No recent private shared-cluster backup receipt was found at the inspected local `%LOCALAPPDATA%/fintech-backups` location. The existing PostgreSQL/MLflow restoration reports are historical scope-specific evidence, not a fresh complete pre-adoption backup. Do not create a supposedly current dump from the stopped cluster or substitute the separate Compose database. Required before cutover: approved writer-drain window, full fintech custom-format dump, private SHA256/copy receipt, original replica/scheduler state, backup of MLflow artifacts and sealing/signing/customer-HMAC material via protected handling, isolated restore with owners/ACL/Flyway and counts/checksums, D35 audit restrictions and one readiness probe on the copy. Use postgres-backup-restore.md; preserve source data/PVCs and never publish dumps or raw Secrets as CI artifacts. Recovery returns services to the ORIGINAL database and restores prior approved Git state; image rollback does not undo Flyway/account changes.

A live Argo diff was NOT executed: shared cluster/controllers remain stopped and shared installation is unauthorized. After approved bootstrap and publication, the read-only comparison for the recorded SHA is:

```powershell
argocd app diff fintech-team --revision 376fc6853990eb721b2a061064924a104a20ca92
```

This command requires an already authorized private Argo connection and existing Application; do not register or sync an Application merely to obtain a diff. Recompute the diff at the NEW reviewed release SHA after updating digests. Preserve sanitized diff plus Argo exit status, current/target revisions, resource/PVC UIDs, managedFields and rollout headroom. Reject deletions, selector changes, Force/Replace/force-conflicts, unexpected namespace/ownership changes. Prune remains disabled on first adoption.

### Full currently rendered workload-image inventory

These are configured references, not freshly verified remote pull/scan receipts. Controller and PostSync final GHCR digests do not exist yet; no placeholder digest is invented.

| Workload/container | Configured reference | Admission |
|---|---|---|
| fintech/api-gateway/app | ghcr.io/reda253/fintech-mlops-lsi/api-gateway@sha256:5267606552a6199b58afe1f2f4ffef0066b7cbd04f429a147d2edfaa20320147 | pinned, compatibility review required |
| fintech/audit-service/app | ghcr.io/reda253/fintech-mlops-lsi/audit-service@sha256:f5b6f907b3368af2a76f2aefa89ccaf3005309035d18280c013f978369e3aa6d | pinned, compatibility review required |
| fintech/auth-service/app | ghcr.io/reda253/fintech-mlops-lsi/auth-service@sha256:4fc8ca98421011b7b55405cc32ea5caddf00ddda41862dc05766a1a5e37af295 | pinned, compatibility review required |
| fintech/customer-service/app | ghcr.io/reda253/fintech-mlops-lsi/customer-service@sha256:8d7a9f002e6932be50ea8821db498212968b9b2a8b9db82a649598709a595e87 | pinned, compatibility review required |
| fintech/frontend/app | ghcr.io/reda253/fintech-mlops-lsi/frontend@sha256:b130b15f5cb3ec26504ce4e625775cd1a55bb2b3ed0a3f6ec95a41a8f3f78d53 | pinned, compatibility review required |
| fintech/notification-service/app | ghcr.io/reda253/fintech-mlops-lsi/notification-service@sha256:30598c39d91074d8a57a83154d184e2409feff6df4d114f07ff25402316612a4 | pinned, compatibility review required |
| fintech/risk-service/app | ghcr.io/reda253/fintech-mlops-lsi/risk-service@sha256:1d951ccc7048bd224e41ee72320a644cb471cc192b9e5904f4a8b0524e0fedb1 | pinned, compatibility review required |
| fintech/transaction-service/app | ghcr.io/reda253/fintech-mlops-lsi/transaction-service@sha256:6a111692c00a5460633fb16f163524adcf85cc1c08fb3e7bc57fe847a44dd2f3 | pinned, compatibility review required |
| ml/ml-service/init-cache-permissions | fintech-ml-service:dev | BLOCKED: mutable/unpublished reference |
| ml/ml-service/ml-service | fintech-ml-service:dev | BLOCKED: mutable/unpublished reference |
| data/postgres/postgres | fintech-postgres:REPLACE_WITH_COMMIT_SHA | BLOCKED: mutable/unpublished reference |
| data/rabbitmq/rabbitmq | rabbitmq:4.3.6-management-alpine@sha256:3505b6096cdbc083bcc363e74366f575ecd0c1a55be4dadcbc60fa08e34647e1 | pinned, compatibility review required |

The eight team-release application digests originate from source64b1d7d. Reconcile them with current Auth/Customer/Transaction/Risk/JWT/security requirements; immutable is not proof of compatibility. ML main/init and any other mutable references must be replaced only by reviewed real published receipts. Also require four final private controller digests, a separate PostSync digest and current approved MLflow/Traefik/CNI/monitoring identities. Upstream source digests in controller locks are not final published controller digests.

Proposed staffed window: 28 December09:00–12:00 local time, after Hakima acceptance and explicit authorization of the memory/service transition. First30min admission/backup checks, next90min authorized bootstrap/diff/manual adoption, final60min health/data checks and controlled Git-sync evidence or approved recovery. Reda/P4 must confirm participants/time zone and authorization; no resource is changed by proposing the slot. If any receipt/diff/memory/security gate is missing, do not start cutover. Keep29December for authorized business HA/PostSync and30December for protected rollback, with31December as evidence/recovery buffer; performance/chaos cannot be promised before the31December deadline without separate admission and windows.
