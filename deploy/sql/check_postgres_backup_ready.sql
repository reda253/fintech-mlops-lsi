-- Read-only maintenance gate, run immediately before the source report/dump.
-- No query texts, passwords or event payloads are printed.
\set ON_ERROR_STOP on
BEGIN READ ONLY;

DO $$
DECLARE item record; pending bigint;
BEGIN
    IF current_database() <> 'fintech' THEN
        RAISE EXCEPTION 'Maintenance gate requires the source database fintech';
    END IF;
    -- Include idle pools, mlflow and migrators, not only roles ending in _user.
    IF EXISTS (SELECT 1 FROM pg_stat_activity
               WHERE datname = current_database() AND pid <> pg_backend_pid()
                 AND backend_type = 'client backend') THEN
        RAISE EXCEPTION 'Other client connections remain; keep the dump on hold';
    END IF;
    IF EXISTS (SELECT 1 FROM pg_prepared_xacts WHERE database = current_database()) THEN
        RAISE EXCEPTION 'Prepared transactions remain';
    END IF;
    FOR item IN SELECT n.nspname, c.relname FROM pg_class c
                JOIN pg_namespace n ON n.oid = c.relnamespace
                WHERE c.relkind IN ('r', 'p') AND c.relname = 'outbox_events'
                  AND n.nspname !~ '^pg_' AND n.nspname <> 'information_schema'
                ORDER BY n.nspname
    LOOP
        EXECUTE format('SELECT count(*) FROM %I.%I WHERE published_at IS NULL',
                       item.nspname, item.relname) INTO pending;
        IF pending <> 0 THEN
            RAISE EXCEPTION 'Unpublished outbox events remain in %.% (%)',
                item.nspname, item.relname, pending;
        END IF;
    END LOOP;
END $$;

-- Opt in after PR #140 AND the corresponding image/migration are deployed.
\if :{?require_transaction_v2}
\else
\set require_transaction_v2 false
\endif
\if :require_transaction_v2
DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM transaction.flyway_schema_history WHERE version = '2' AND success) THEN
        RAISE EXCEPTION 'Expected deployed Transaction Flyway V2';
    END IF;
END $$;
\endif
SELECT 'PASS: no other clients, prepared transactions or unpublished outbox events';
COMMIT;
