"""Safety checks for local database bootstrap (no Docker required)."""

import unittest

from local_platform import bootstrap_sql


class LocalPlatformBootstrapTest(unittest.TestCase):
    def test_repeatable_bootstrap_does_not_reset_existing_passwords(self):
        names = ("auth", "customer", "transaction", "risk", "notification", "audit", "mlflow", "audit_migrator")
        sql = bootstrap_sql({name: "sample'password" for name in names})
        self.assertEqual(sql.count("IF NOT EXISTS (SELECT 1 FROM pg_roles"), 8)
        self.assertNotIn("ALTER ROLE auth_user PASSWORD", sql)
        self.assertIn("CREATE SCHEMA IF NOT EXISTS audit AUTHORIZATION audit_migrator", sql)
        self.assertIn("has_table_privilege('audit_user'", sql)
        self.assertIn("sample''password", sql)
        self.assertTrue(sql.startswith("BEGIN;"))
        self.assertTrue(sql.endswith("COMMIT;\n"))

    def test_missing_password_fails_before_database_access(self):
        with self.assertRaisesRegex(ValueError, "Missing database passwords"):
            bootstrap_sql({"auth": "sample"})


if __name__ == "__main__":
    unittest.main()
