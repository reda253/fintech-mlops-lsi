-- Read-only report. Keep output private; compare it byte for byte on both databases.
\set ON_ERROR_STOP on
BEGIN ISOLATION LEVEL REPEATABLE READ READ ONLY;
SET LOCAL timezone = 'UTC';
SET LOCAL datestyle = 'ISO, YMD';
SET LOCAL extra_float_digits = 3;
SET LOCAL bytea_output = 'hex';
SET LOCAL intervalstyle = 'postgres';

-- Names/owners, not cluster-local OIDs. A missing schema must fail explicitly.
DO $$
BEGIN
    IF EXISTS (
        SELECT 1 FROM unnest(ARRAY['auth','customer','transaction','risk','notification','audit']) AS s(name)
        WHERE NOT EXISTS (SELECT 1 FROM pg_namespace WHERE nspname = s.name)
    ) THEN
        RAISE EXCEPTION 'Missing service schema';
    END IF;
END $$;

SELECT json_build_array('schema-owner', nspname, pg_get_userbyid(nspowner))
FROM pg_namespace WHERE nspname !~ '^pg_' AND nspname <> 'information_schema'
ORDER BY nspname COLLATE "C";

SELECT json_build_array('table-owner', n.nspname, c.relname, pg_get_userbyid(c.relowner))
FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace
WHERE c.relkind IN ('r', 'p') AND n.nspname !~ '^pg_' AND n.nspname <> 'information_schema'
ORDER BY n.nspname COLLATE "C", c.relname COLLATE "C";

-- Count physical tables once, including partition leaves but not their parents.
SELECT format(
    'SELECT json_build_array(''rows'', %L, %L, count(*)) FROM ONLY %I.%I;',
    n.nspname, c.relname, n.nspname, c.relname
)
FROM pg_catalog.pg_class c
JOIN pg_catalog.pg_namespace n ON n.oid = c.relnamespace
WHERE c.relkind = 'r'
  AND n.nspname !~ '^pg_' AND n.nspname <> 'information_schema'
ORDER BY n.nspname COLLATE "C", c.relname COLLATE "C"
\gexec

-- Optional content comparison: no assumption that a table has an id column.
-- Sort row hashes with C collation, preserving duplicate multiplicity. The outer
-- MD5 is a rehearsal difference detector, not a cryptographic integrity proof.
-- Aggregate size is 32 bytes/row plus overhead; allow disk/memory/time headroom.
\if :{?with_checksums}
\else
\set with_checksums false
\endif
\if :with_checksums
SELECT format(
    'SELECT json_build_array(''content-md5'', %L, %L,
       md5(coalesce(string_agg(row_hash, '''' ORDER BY row_hash COLLATE "C"), '''')))
     FROM (SELECT md5(row_to_json(t)::text) AS row_hash FROM ONLY %I.%I AS t) AS hashes;',
    n.nspname, c.relname, n.nspname, c.relname
)
FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace
WHERE c.relkind = 'r' AND n.nspname !~ '^pg_' AND n.nspname <> 'information_schema'
ORDER BY n.nspname COLLATE "C", c.relname COLLATE "C"
\gexec
\endif

SELECT format(
    'SELECT json_build_array(''flyway'', %L, row_to_json(h))
     FROM %I.flyway_schema_history AS h ORDER BY installed_rank;',
    n.nspname, n.nspname
)
FROM pg_catalog.pg_class c
JOIN pg_catalog.pg_namespace n ON n.oid = c.relnamespace
WHERE c.relkind = 'r' AND c.relname = 'flyway_schema_history'
  AND n.nspname !~ '^pg_' AND n.nspname <> 'information_schema'
ORDER BY n.nspname COLLATE "C"
\gexec

DO $$
BEGIN
    IF (SELECT pg_get_userbyid(nspowner) FROM pg_namespace WHERE nspname = 'audit')
           IS DISTINCT FROM 'audit_migrator'
       OR (SELECT pg_get_userbyid(c.relowner) FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace
           WHERE n.nspname = 'audit' AND c.relname = 'audit_events') IS DISTINCT FROM 'audit_migrator'
       OR NOT has_schema_privilege('audit_user', 'audit', 'USAGE')
       OR has_schema_privilege('audit_user', 'audit', 'CREATE')
       OR NOT has_table_privilege('audit_user', 'audit.audit_events', 'INSERT')
       OR NOT has_table_privilege('audit_user', 'audit.audit_events', 'SELECT')
       OR has_table_privilege('audit_user', 'audit.audit_events', 'UPDATE, DELETE, TRUNCATE, REFERENCES, TRIGGER, MAINTAIN')
       OR has_any_column_privilege('audit_user', 'audit.audit_events', 'UPDATE, REFERENCES')
    THEN
        RAISE EXCEPTION 'D35: unexpected audit ownership or audit_user privileges';
    END IF;
END $$;

-- Check D47 state without exposing usernames or password hashes.
SELECT json_build_array('auth', count(*),
    count(*) FILTER (WHERE enabled AND 'ADMIN' = ANY(roles)),
    count(*) FILTER (WHERE enabled AND username IN ('admin', 'analyste1', 'simulateur1')))
FROM auth.users;
COMMIT;
