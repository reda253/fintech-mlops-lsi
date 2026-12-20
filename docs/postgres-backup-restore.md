# PostgreSQL backup and restore rehearsal (Refs #40)

This is a logical backup of the `fintech` database and a restore into a new,
disconnected database on the same PostgreSQL 17 instance. It does not overwrite
the source or cover loss of the instance. Run only in an approved maintenance
window: the restore consumes CPU, disk and WAL on the shared instance. Prefer
a disposable separate instance for a full disaster recovery rehearsal.

## Preconditions

- Agree a 30-minute window with the whole team, including Omar/Basma (ML),
  simulator/k6 operators and anyone demonstrating the application. Freeze merges
  and deployments for that window. Do not send an announcement from a script.
  Prefer the state after PR #140 is merged AND its Transaction image is actually
  deployed: a Git merge alone does not run Flyway V2. Record the live image and
  migration versions. If rehearsing before that state, repeat afterwards.
- Confirm the pod, source database, free disk space (including restore/WAL),
  and who may handle the backup. Suspend application and background writes
  from the source report through the dump and comparison. A dump is internally
  consistent even with concurrent writes, but separate counts can then differ.
- Use a new private, access-restricted directory on encrypted storage outside
  any checkout and outside the cluster. Keep a protected copy off the host
  according to team policy. Dumps include application data and password hashes;
  never upload them to Git, chat, or CI artifacts.
- This dump excludes global roles/passwords. Same-instance roles already exist.
  For a separate instance, provision roles using the matching bootstrap and
  approved Secrets before restoring; do not rerun bootstrap on the live database.
  Object owners and ACLs are restored, but database-level settings and CONNECT
  grants must be reviewed separately. Restore only a trusted archive.

## Stop writers and keep a restart plan

Create the private run directory below first. Before changing anything, record
Deployments/StatefulSets, their replica counts, CronJob suspension flags, running
Jobs and relevant Argo CD synchronization settings in that directory. Inspect
all namespaces: an empty `ml` namespace in an earlier run is not current evidence.
Reserve enough capacity for both the restore and one additional probe Pod.

Stop external load first (simulator, k6, demos, ML scripts and manual jobs).
Pause scheduled work and any reconciler/auto-sync that would undo the maintenance
scaling. Let relay/consumer services drain the outbox and broker queues before
stopping them. Then scale down the six database-writing services in `fintech`
(auth, customer, transaction, risk, notification, audit), any deployed simulator
and MLflow wherever they actually run. Stop active k6/ML Jobs deliberately;
suspending a CronJob does not stop Jobs already created. Keep PostgreSQL and
RabbitMQ running. Gateway/frontend may stay up, with expected login/API failures.
Do not restart ml-service just to perform the backup.

If unpublished events remain after scaling down, do not delete them or mark them
published by SQL. Restart the required relay/consumer services, drain normally,
then stop them and repeat the gate. An empty outbox alone does not prove the
RabbitMQ queues are empty; inspect queue ready/unacknowledged counts too.

Record the exact commands to restore the original replica counts and scheduler/
reconciler settings before proceeding. On any failure, stop the probe Pod first,
then restart services against the ORIGINAL `fintech` database. Never change their
DB_URL to the scratch database. Resume MLflow last, verify baseline health/login,
and report the failure; do not continue the shared GitOps cutover.

## Backup and comparison (Windows CMD)

Run these commands from the repository root, one at a time. Stop on errors.
Use CMD redirection for the binary stream, not a PowerShell text pipeline.
Choose a new folder for each run. Stop if mkdir reports it already exists.

```cmd
set "BACKUP_DIR=%LOCALAPPDATA%\fintech-backups\before-first-sync-01"
mkdir "%BACKUP_DIR%"
kubectl --context kind-fintech -n fintech get deployments -o "custom-columns=NAME:.metadata.name,REPLICAS:.spec.replicas" > "%BACKUP_DIR%\replicas-before.txt"
kubectl --context kind-fintech get deployments,statefulsets,cronjobs,jobs -A > "%BACKUP_DIR%\workloads-before.txt"
```

After the agreed maintenance stop/drain, run the read-only gate. Inspect only
session metadata, never raw query texts. This gate rejects all other client
connections, including idle pools, MLflow and migrators, not just `*_user` roles.
It also rejects prepared transactions and unpublished events in every outbox.
Stop on a nonzero exit code. After #140 is deployed, add
`-v require_transaction_v2=true` to the gate command.

```cmd
kubectl --context kind-fintech -n data exec postgres-0 -- psql -X -v ON_ERROR_STOP=1 -U postgres -d fintech -c "SELECT usename, state, count(*) FROM pg_stat_activity WHERE datname = current_database() AND pid <> pg_backend_pid() AND backend_type = 'client backend' GROUP BY usename, state;"
kubectl --context kind-fintech -n data exec -i postgres-0 -- psql -XqAt -v ON_ERROR_STOP=1 -U postgres -d fintech < deploy\sql\check_postgres_backup_ready.sql
echo Backup start: %DATE% %TIME%
kubectl --context kind-fintech -n data exec -i postgres-0 -- psql -XqAt -v ON_ERROR_STOP=1 -v with_checksums=true -U postgres -d fintech < deploy\sql\verify_postgres_restore.sql > "%BACKUP_DIR%\source.txt"
kubectl --context kind-fintech -n data exec postgres-0 -- pg_dump -U postgres -Fc -d fintech > "%BACKUP_DIR%\fintech.dump.part"
echo Backup end: %DATE% %TIME%
kubectl --context kind-fintech -n data exec -i postgres-0 -- pg_restore --list < "%BACKUP_DIR%\fintech.dump.part" > "%BACKUP_DIR%\toc.txt"
ren "%BACKUP_DIR%\fintech.dump.part" fintech.dump
certutil -hashfile "%BACKUP_DIR%\fintech.dump" SHA256
```

A failed dump can leave a partial file: never rename it or treat it as a backup.
The table of contents is a format check, not proof of restoration. Record the
checksum privately and verify it after copying the archive.

## Restore and verify

Create the fixed scratch database only if it does not already exist. If
`createdb` fails, stop; never restore into or drop a pre-existing database.
No service should use this name. Revoking public CONNECT keeps ordinary
application roles out; the postgres superuser can still restore and verify.

```cmd
kubectl --context kind-fintech -n data exec postgres-0 -- createdb -U postgres -T template0 fintech_restore_test
kubectl --context kind-fintech -n data exec postgres-0 -- psql -X -v ON_ERROR_STOP=1 -U postgres -d postgres -c "REVOKE CONNECT ON DATABASE fintech_restore_test FROM PUBLIC;"
echo Restore start: %DATE% %TIME%
kubectl --context kind-fintech -n data exec -i postgres-0 -- pg_restore -U postgres --single-transaction --exit-on-error -d fintech_restore_test < "%BACKUP_DIR%\fintech.dump"
echo Restore end: %DATE% %TIME%
kubectl --context kind-fintech -n data exec -i postgres-0 -- psql -XqAt -v ON_ERROR_STOP=1 -v with_checksums=true -U postgres -d fintech_restore_test < deploy\sql\verify_postgres_restore.sql > "%BACKUP_DIR%\restored.txt"
fc /b "%BACKUP_DIR%\source.txt" "%BACKUP_DIR%\restored.txt"
```

Never add `--clean`, `--create`, `--no-owner` or `--no-acl` to this restore.
Expect identical reports and exit code 0 from each SQL check and the comparison.
The report checks every physical table's count, all Flyway history fields and
schema/table owners, plus
Auth account totals (including enabled admin and demo counts); D35 asserts
the audit schema AND audit table belong to `audit_migrator`, with only effective
INSERT/SELECT table access for `audit_user` and no schema CREATE permission.
The optional `with_checksums=true` compares row content including duplicates,
empty tables and tables without an `id`; use the SAME flag on both reports.
Hashes use stable session formatting and sorted row hashes. They detect rehearsal
differences, not malicious tampering; aggregating row hashes needs memory/time
headroom and can reach PostgreSQL's aggregate size limit on very large tables.
An empty business dataset does not
prove content equality or predict a production recovery time.

## Start one service on the copy

Only after both reports match, generate a standalone Transaction probe from the
live Deployment. The renderer reads workload configuration, not Secret values,
and does not create any resources. Review the JSON: DB_URL MUST end in
`/fintech_restore_test`, the image must match the recorded live image, Flyway
must be false, and no existing Service selector may match its labels.
No init container, envFrom, dataset volume, original Pod label or PVC is copied.
Outbox and Rabbit listeners are disabled and broker/JWKS targets use loopback.
The #140 re-evaluation job's first tick is deferred for 24 hours, beyond the
Pod's 300-second hard lifetime. Database sessions are initialized read-only,
and Customer/Risk/Auth targets also use loopback. No API test writes are sent.
The runtime DB credential references are reused; no passwords are exported.

```cmd
python -B deploy/bootstrap/postgres_restore_probe.py > "%BACKUP_DIR%\transaction-probe.json"
type "%BACKUP_DIR%\transaction-probe.json"
kubectl --context kind-fintech -n data exec postgres-0 -- psql -X -v ON_ERROR_STOP=1 -U postgres -d fintech_restore_test -c "GRANT CONNECT ON DATABASE fintech_restore_test TO transaction_user;"
kubectl --context kind-fintech -n fintech create -f "%BACKUP_DIR%\transaction-probe.json"
kubectl --context kind-fintech -n fintech wait --for=condition=Ready pod/transaction-restore-check --timeout=240s
```

Stop if the Pod already exists; do not replace or delete someone else's probe.
Record its UID after creation and the Ready result. The Pod's readiness probe
checks `readinessState,db`; this proves startup/database readiness, not business
processing or RabbitMQ delivery. A schema/image mismatch must fail rather than
be repaired by running migrations on the restored copy.

Delete ONLY the probe created by this run, after checking its UID, then revoke
its temporary database CONNECT. Re-run the restored report and `fc /b` to detect
any unexpected startup changes. Delete the scratch database only afterwards.

```cmd
kubectl --context kind-fintech -n fintech get pod transaction-restore-check -o "custom-columns=NAME:.metadata.name,UID:.metadata.uid"
kubectl --context kind-fintech -n fintech delete pod transaction-restore-check --wait=true
kubectl --context kind-fintech -n data exec postgres-0 -- psql -X -v ON_ERROR_STOP=1 -U postgres -d fintech_restore_test -c "REVOKE CONNECT ON DATABASE fintech_restore_test FROM transaction_user;"
kubectl --context kind-fintech -n data exec -i postgres-0 -- psql -XqAt -v ON_ERROR_STOP=1 -v with_checksums=true -U postgres -d fintech_restore_test < deploy\sql\verify_postgres_restore.sql > "%BACKUP_DIR%\restored-after-probe.txt"
fc /b "%BACKUP_DIR%\source.txt" "%BACKUP_DIR%\restored-after-probe.txt"
```

## Preserve Customer matching separately

`pg_dump` does NOT back up Kubernetes Secrets. The same original
`CARD_HMAC_KEY` representation must be retained, with the target Sealed Secrets
private-key recovery material or approved separate key backup. Do not rotate,
regenerate, print or send it with reports. Copied fingerprints plus table checksums
prove the values survived, not that the correct HMAC key is available.

For populated Customer data, also verify one approved private lookup against the
copy with the SAME key and a matching Customer image in an isolated probe, using
a known card held outside Git and a valid JWT. It must return the same customer
ID as the source. Do not expose raw cards/tokens in command history, logs or the
results document. Record only pass/fail. An empty table makes this check NOT
APPLICABLE, not PASS; the synthetic Customer rehearsal is separate evidence.

When finished, after confirming this is the scratch database created by this
run, remove only that database. Do not use force:

```cmd
kubectl --context kind-fintech -n data exec postgres-0 -- dropdb -U postgres fintech_restore_test
```

Record the backup date, restore duration, and pass/fail evidence without raw
reports. A rehearsal is not the cutover backup: repeat on the final pre-sync
state and retain that verified archive. If rollback is needed, freeze writes,
agree on acceptable data loss since the dump and use a separately reviewed
recovery plan; do not overwrite the source using this runbook. Rehearse again
with representative data before experiments or the demo.

References: [pg_dump](https://www.postgresql.org/docs/17/app-pgdump.html)
and [pg_restore](https://www.postgresql.org/docs/17/app-pgrestore.html).

## Validation evidence

On 14 November 2026, a disposable PostgreSQL 17 container with synthetic data
restored a custom-format archive. The two SQL reports matched. Granting
column-level UPDATE to audit_user in the restored fixture made the audit
check fail as expected. The shared Kubernetes database and the CMD transfer
steps have not been rehearsed.

## MLflow 3.18.0 rehearsal (5 December 2026)

Same isolation principle, applied to the `mlflow` schema only, before the D58
server upgrade. Nothing was written to the cluster.

```bash
# 1. logical backup of the mlflow schema (read-only on the source)
kubectl -n data exec <postgres-pod> -- pg_dump -U mlflow_user -d fintech \
  -n mlflow --no-owner --no-privileges | gzip -9 > mlflow_3172.sql.gz

# 2. disposable copy, same PostgreSQL major version
docker run -d --name mlflow-rehearsal-pg -p 55433:5432 \
  -e POSTGRES_USER=mlflow_user -e POSTGRES_PASSWORD=rehearsal \
  -e POSTGRES_DB=fintech postgres:17-alpine
docker exec mlflow-rehearsal-pg psql -U mlflow_user -d fintech \
  -c "create schema mlflow authorization mlflow_user;" \
  -c "alter role mlflow_user set search_path = mlflow, public;"
zcat mlflow_3172.sql.gz | docker exec -i mlflow-rehearsal-pg \
  psql -U mlflow_user -d fintech

# 3. same server version as the target, against the copy only
mlflow server --backend-store-uri postgresql://mlflow_user:rehearsal@127.0.0.1:55433/fintech \
  --artifacts-destination ./artifacts --serve-artifacts --host 127.0.0.1 --port 5055
```

Results: 65 tables and Alembic head `dc11669786a5` restored; the 3.18.0 server
migrated to `f4a9b2c7d1e6` and answered `/health`. Row counts were identical
before and after (6 experiments, 32 runs, 313 metrics, 77 params, 433 tags,
2 registered models, 6 model versions, 79 version tags). `fraud-detector` kept
v1 `@champion` and v3 `@challenger`; `models:/fraud-detector@challenger` loaded
under 3.18.0 and reproduced the 100-case fixture prediction sets. The full
suites passed on 3.18.0 (564 `ml/`, 36 `ml-service/`).

The rehearsal was repeated with the image that will actually be deployed,
`ghcr.io/mlflow/mlflow:v3.18.0-full` (digest `sha256:a8459ca0…`), against a
second restore of the same dump: same migration, same registry, and the model
version served 100/100 expected prediction sets. A bind-mounted artifact
directory needs a readable owner or the `:z` SELinux label, otherwise every
artifact request returns 500; the PVC is unaffected.

The MLflow schema migration has no downgrade path: rollback means restoring
this dump and returning to the previous image tag, not an Alembic downgrade.


## Provenance update from Omar — 12 December 2026

Source: PR152 comment 7596507842 (Omar). The following are **reported hashes**,
not independently verified local archive integrity. The private bundle is on
Omar's machine at `~/mlflow-rehearsal-20261205.tar.gz`; a targeted search of
this checkout and local Downloads did not find it. No backup was downloaded,
extracted, restored or published by this update.

| File | Reported SHA-256 |
|---|---|
| mlflow-rehearsal-20261205.tar.gz | dc093bc26992f9c2fcff263f78765d1610616cd067410a9af549156a3ca54a72 |
| SHA256SUMS | 93c3dec6b13a9225ea5c7bcff90e360e144dd8d75a09c5afbfa5c0e29c5ce67a |
| mlflow-20261205.sql.gz | cf8b000d9f81c3bfd48c73776578ad7e1cde6a48ebaaadbc386ce7d489565e82 |
| mlartifacts-20261205.tar.gz | 113510af0fc020cc8cdfdc5ee67053ccef651dc7cce5d7ec95ba21b572d8edd5 |
| candidate_model.joblib | aa1565caf7fed3af833a5613fd76416b6489c9a9f31ee8c523d65e5d9113da33 |
| metadata.json | 5b769922d9e50a1e991ab50e1008577f03f3b0197b4249c9145a7d6edf23b693 |
| reference_100_synthetic.json | 12657889e784394403be0b401b2256248ea2cebb9078b08b52785e25f529c1e2 |
| restore-check.sh | 3f5d8c8e3b4971e24137f002f22e7683da813f86fcf47cd4963ca8c066bf2053 |

Reported provenance: PostgreSQL 17.11, source pod `postgres-76f444c97c-wbbcv`,
`postgres:17-alpine`, schema-only dump as mlflow_user with --no-owner and
--no-privileges, 65 tables at Alembic dc11669786a5, empty mlflow.secrets table;
artifact PVC copy 3.9 MB / 170 files. This differs from the separate Windows
shared cluster's StatefulSet pod postgres-0. Source cluster identity and full
image digests still need to accompany acquisition. The archive reportedly
contains no credentials; it remains private and must be treated as sensitive.
The schema-only rehearsal does not prove restoration of service owners/ACLs
or the complete shared database.

Evidence boundaries:

- December 5 restoration/migration, metadata parity and challenger loading:
  documented success above, not rerun here.
- Outer archive, internal SHA256SUMS and member integrity: **not independently
  verified** until the actual bundle is accessible. Verify the outer hash,
  inspect safe member paths, verify the manifest hash and every listed member
  before execution; never load a model pickle merely to check a checksum.
- Champion v1: Omar reports December 10 18:35 UTC model API/metrics showing v1
  in real mode, with registry alias champion and exact URI models:/fraud-detector/1.
  That proves reported serving at that observation, **not champion loading after
  migration of the shared server to 3.18.0**.
- November 21 rollback: documented fraud-detector-smoke v3 -> v2 parity 0.0,
  and synthetic v1 expected difference 0.2. This is smoke-model evidence only.
- Production fraud-detector rollback: **not exercised**. D20 requires a reviewed
  serving-version Git change; alias movement alone cannot change loaded pods.

The December 5 success remains accepted as documented rehearsal evidence;
missing archive access is not a reason to repeat its successful tests. Before
shared cutover, take and verify a new coordinated DB/artifact backup pair and
explicitly authorize that rollout and any production recovery exercise.
