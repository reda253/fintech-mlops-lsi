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

The additional maintenance gate, content hashes and copy-readiness probe require
a new rehearsal; the November result above does not validate these additions.
Use [the results template](postgres-restore-results-template.md) after execution.

Offline probe tests (no cluster changes):

```cmd
python -B -m unittest discover -s deploy/bootstrap -p test_postgres_restore_probe.py
```

Opt-in SQL tests use only synthetic data in a new Docker container, with no
published ports or shared volumes. Docker Desktop must be running. These check
a real pg_dump/pg_restore, duplicate/no-id/empty table hashes, changed content,
wrong audit ownership, column UPDATE grants and pending outbox rejection:

```cmd
set "FINTECH_RUN_RESTORE_SQL_TESTS=1"
python -B -m unittest discover -s deploy/bootstrap -p test_postgres_restore_sql.py
set "FINTECH_RUN_RESTORE_SQL_TESTS="
```

On 4 December 2026 the five probe unit tests and all five opt-in SQL tests passed
after starting Docker Desktop. The synthetic PostgreSQL container was removed.
The shared Kubernetes restore and actual restored-service startup have NOT been
executed. A skipped SQL suite is not restoration evidence.
