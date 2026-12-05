import copy
import unittest

from postgres_restore_probe import DATABASE, probe


class RestoreProbeTests(unittest.TestCase):
    def setUp(self):
        self.deployment = {"kind": "Deployment", "metadata": {"name": "transaction-service", "namespace": "fintech"},
            "spec": {"template": {"spec": {"containers": [{"image": "fixture:reviewed", "resources": {},
                "env": [{"name": name, "valueFrom": {"secretKeyRef": {"name": "transaction-service-db", "key": key}}}
                        for name, key in (("DB_USER", "username"), ("DB_PASSWORD", "password"))],
                "envFrom": [{"secretRef": {"name": "must-not-copy"}}]}],
                "volumes": [{"hostPath": {"path": "/real-data"}, "name": "data"}]}}}}

    def test_targets_only_copy_without_migrations_or_messaging(self):
        pod = probe(self.deployment)
        app = pod["spec"]["containers"][0]
        env = {v["name"]: v.get("value") for v in app["env"]}
        self.assertTrue(env["DB_URL"].endswith("/" + DATABASE))
        for name in ("SPRING_FLYWAY_ENABLED", "FINTECH_OUTBOX_ENABLED",
                     "SPRING_RABBITMQ_LISTENER_SIMPLE_AUTO_STARTUP", "SPRING_RABBITMQ_LISTENER_DIRECT_AUTO_STARTUP"):
            self.assertEqual("false", env[name])
        self.assertNotIn("envFrom", app)
        self.assertNotIn("app", pod["metadata"]["labels"])
        self.assertFalse(pod["spec"]["automountServiceAccountToken"])
        self.assertLess(pod["spec"]["activeDeadlineSeconds"] * 1000,
                        int(env["TRANSACTION_REEVALUATION_INTERVAL_MS"]))
        self.assertEqual("SET default_transaction_read_only = on",
                         env["SPRING_DATASOURCE_HIKARI_CONNECTION_INIT_SQL"])
        self.assertTrue(all("hostPath" not in v and "persistentVolumeClaim" not in v for v in pod["spec"]["volumes"]))

    def test_does_not_mutate_live_template(self):
        before = copy.deepcopy(self.deployment)
        probe(self.deployment)
        self.assertEqual(before, self.deployment)

    def test_rejects_wrong_workload(self):
        self.deployment["metadata"]["name"] = "auth-service"
        with self.assertRaises(ValueError):
            probe(self.deployment)

    def test_rejects_inline_or_optional_credentials(self):
        entry = self.deployment["spec"]["template"]["spec"]["containers"][0]["env"][0]
        entry["valueFrom"]["secretKeyRef"]["optional"] = True
        with self.assertRaises(ValueError):
            probe(self.deployment)
        entry["valueFrom"]["secretKeyRef"].pop("optional")
        entry["value"] = "must-not-copy"
        with self.assertRaises(ValueError):
            probe(self.deployment)

    def test_rejects_init_containers(self):
        self.deployment["spec"]["template"]["spec"]["initContainers"] = [{"name": "migration"}]
        with self.assertRaises(ValueError):
            probe(self.deployment)
