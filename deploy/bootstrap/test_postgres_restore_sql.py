"""Opt-in real PostgreSQL regression checks; uses only a disposable Docker container."""

import os
from pathlib import Path
import subprocess
import time
import unittest
from uuid import uuid4


ROOT = Path(__file__).resolve().parents[2]
IMAGE = "postgres:17-alpine@sha256:eee6c6e1b0894fa4fe0075eb054af9fd1cf39a35321c2d4110626cfe506411fb"


@unittest.skipUnless(os.environ.get("FINTECH_RUN_RESTORE_SQL_TESTS") == "1",
                     "Set FINTECH_RUN_RESTORE_SQL_TESTS=1 for the disposable PostgreSQL rehearsal")
class RestoreSqlTests(unittest.TestCase):
    @classmethod
    def docker(cls, *args, data=None, check=True):
        return subprocess.run(["docker", *args], input=data, capture_output=True,
                              check=check, timeout=60)

    @classmethod
    def sql(cls, database, text, *variables, check=True):
        return cls.docker("exec", "-i", cls.container, "psql", "-XqAt", "-v", "ON_ERROR_STOP=1",
                          "-U", "postgres", "-d", database, *variables, data=text.encode(), check=check)

    @classmethod
    def setUpClass(cls):
        cls.container = "fintech-restore-fixture-" + uuid4().hex[:12]
        # Explicit opt-in only. No ports, volumes, live kubeconfig or live Secrets.
        cls.docker("run", "-d", "--name", cls.container, "--network", "none",
                   "--tmpfs", "/var/lib/postgresql/data:rw,size=128m",
                   "-e", "POSTGRES_HOST_AUTH_METHOD=trust", "-e", "POSTGRES_DB=fintech", IMAGE)
        cls.addClassCleanup(lambda: cls.docker("rm", "-f", cls.container))
        deadline = time.monotonic() + 45
        while cls.docker("exec", cls.container, "pg_isready", "-h", "127.0.0.1", "-U", "postgres",
                         check=False).returncode:
            if time.monotonic() >= deadline:
                raise RuntimeError("Synthetic PostgreSQL did not become ready")
            time.sleep(1)
        fixture = """
        CREATE ROLE audit_migrator; CREATE ROLE audit_user;
        CREATE SCHEMA audit AUTHORIZATION audit_migrator;
        CREATE SCHEMA auth; CREATE SCHEMA customer; CREATE SCHEMA transaction;
        CREATE SCHEMA risk; CREATE SCHEMA notification;
        SET ROLE audit_migrator;
        CREATE TABLE audit.audit_events(id int, detail text);
        GRANT USAGE ON SCHEMA audit TO audit_user;
        GRANT SELECT, INSERT ON audit.audit_events TO audit_user;
        RESET ROLE;
        CREATE TABLE auth.users(id int, username text, roles text[], enabled boolean);
        INSERT INTO auth.users VALUES (1,'fixture',ARRAY['ADMIN'],true);
        CREATE TABLE customer.no_id(value text);
        INSERT INTO customer.no_id VALUES ('duplicate'),('duplicate'),(NULL);
        CREATE TABLE customer.empty_table(value text);
        CREATE TABLE transaction.outbox_events(id int, published_at timestamptz);
        CREATE TABLE transaction.flyway_schema_history(installed_rank int, version text,
            checksum int, success boolean, description text);
        INSERT INTO transaction.flyway_schema_history VALUES (1,'2',17,true,'fixture');
        """
        cls.sql("fintech", fixture)
        cls.archive = cls.docker("exec", cls.container, "pg_dump", "-U", "postgres", "-Fc", "-d", "fintech").stdout

    def setUp(self):
        self.docker("exec", self.container, "createdb", "-U", "postgres", "-T", "template0", "fintech_restore_test")
        self.addCleanup(lambda: self.docker("exec", self.container, "dropdb", "-U", "postgres", "fintech_restore_test"))
        self.docker("exec", "-i", self.container, "pg_restore", "-U", "postgres", "--single-transaction",
                    "--exit-on-error", "-d", "fintech_restore_test", data=self.archive)

    def report(self, database, check=True):
        return self.sql(database, (ROOT / "deploy/sql/verify_postgres_restore.sql").read_text(),
                        "-v", "with_checksums=true", check=check)

    def test_restore_matches_including_duplicates_empty_tables_and_no_id(self):
        self.assertEqual(self.report("fintech").stdout, self.report("fintech_restore_test").stdout)

    def test_same_count_different_content_is_detected(self):
        self.sql("fintech_restore_test", "UPDATE customer.no_id SET value='changed' WHERE value IS NULL;")
        self.assertNotEqual(self.report("fintech").stdout, self.report("fintech_restore_test").stdout)

    def test_bad_audit_owner_is_rejected(self):
        self.sql("fintech_restore_test", "ALTER SCHEMA audit OWNER TO postgres;")
        self.assertNotEqual(0, self.report("fintech_restore_test", check=False).returncode)

    def test_column_update_privilege_is_rejected(self):
        self.sql("fintech_restore_test", "GRANT UPDATE(detail) ON audit.audit_events TO audit_user;")
        self.assertNotEqual(0, self.report("fintech_restore_test", check=False).returncode)

    def test_gate_accepts_v2_then_rejects_unpublished_outbox(self):
        gate = (ROOT / "deploy/sql/check_postgres_backup_ready.sql").read_text()
        self.sql("fintech", gate, "-v", "require_transaction_v2=true")
        try:
            self.sql("fintech", "INSERT INTO transaction.outbox_events VALUES (1,NULL);")
            self.assertNotEqual(0, self.sql("fintech", gate, check=False).returncode)
        finally:
            self.sql("fintech", "DELETE FROM transaction.outbox_events;")
