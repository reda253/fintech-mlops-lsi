"""Unit tests validating the 9 Grafana dashboards, Prometheus rules, Discord alerts and runbooks (Issue #51: §8.3-8.5)."""

import json
from pathlib import Path
import unittest


K8S_DIR = Path(__file__).resolve().parent
MONITORING_DIR = K8S_DIR.parent
DASHBOARDS_DIR = MONITORING_DIR / "dashboards"
RUNBOOKS_DIR = MONITORING_DIR / "runbooks"

EXPECTED_DASHBOARDS = (
    ("01-system-health.json", "fintech-01-system-health"),
    ("02-microservices-performance.json", "fintech-02-microservices-red"),
    ("03-kubernetes-cluster.json", "fintech-03-kubernetes-cluster"),
    ("04-load-and-scalability.json", "fintech-04-load-scalability"),
    ("05-high-availability.json", "fintech-05-high-availability"),
    ("06-ml-inference.json", "fintech-06-ml-inference"),
    ("07-model-performance.json", "fintech-07-model-performance"),
    ("08-prediction-uncertainty.json", "fintech-08-prediction-uncertainty"),
    ("09-errors-and-alerts.json", "fintech-09-errors-alerts"),
)

EXPECTED_RECORDING_RULES = (
    "app:http_requests:rate1m",
    "app:http_errors:ratio1m",
    "app:http_latency:p95_1m",
    "ml:review_rate:10m",
    "ml:inference_latency:p95_1m",
    "risk:conformal_coverage:30m",
    "risk:precision:30m",
    "risk:recall:30m",
)

EXPECTED_SUBJECT_ALERTS = (
    "HighContainerCpuUsage",
    "HighGatewayResponseLatency",
    "HighGatewayErrorRate",
    "HighMlUncertaintyReviewRate",
    "KubernetesPodCrashOrNotReady",
    "ServiceUnavailable",
)

EXPECTED_PLATFORM_ALERTS = (
    "HpaMaxedOut",
    "CircuitBreakerOpen",
    "OutboxBacklogHigh",
    "RabbitMqDlqMessagesPresent",
    "ConformalCoverageDrop",
    "MlModelNotLoaded",
    "HighMlInferenceLatency",
    "ArgoCdApplicationDegraded",
    "KubernetesNodeNotReady",
    "PersistentVolumeUsageHigh",
)


class DashboardsAlertsRunbooksSpecTests(unittest.TestCase):
    def test_nine_dashboards_exist_and_have_valid_json_and_annotations(self):
        self.assertTrue(DASHBOARDS_DIR.is_dir(), f"Missing directory: {DASHBOARDS_DIR}")
        for filename, expected_uid in EXPECTED_DASHBOARDS:
            path = DASHBOARDS_DIR / filename
            self.assertTrue(path.is_file(), f"Missing dashboard JSON: {path}")
            data = json.loads(path.read_text(encoding="utf-8"))
            self.assertEqual(data.get("uid"), expected_uid)
            self.assertTrue(data.get("panels"), f"Dashboard {filename} has no panels")
            annotations = data.get("annotations", {}).get("list", [])
            self.assertTrue(annotations, f"Dashboard {filename} is missing deployment/experiment annotations")

    def test_recording_rules_match_section_8_3(self):
        rules_path = K8S_DIR / "prometheus-rules.yaml"
        self.assertTrue(rules_path.is_file(), "Missing prometheus-rules.yaml")
        content = rules_path.read_text(encoding="utf-8")
        self.assertIn("kind: PrometheusRule", content)
        for record_name in EXPECTED_RECORDING_RULES:
            self.assertIn(f"record: {record_name}", content, f"Missing recording rule: {record_name}")

    def test_alert_rules_match_section_8_5(self):
        content = (K8S_DIR / "prometheus-rules.yaml").read_text(encoding="utf-8")
        for alert_name in (*EXPECTED_SUBJECT_ALERTS, *EXPECTED_PLATFORM_ALERTS):
            self.assertIn(f"alert: {alert_name}", content, f"Missing alert rule: {alert_name}")
        self.assertIn("dashboard_url:", content)
        self.assertIn("runbook_url:", content)

    def test_alertmanager_discord_routing_and_inhibition_section_8_5(self):
        am_path = K8S_DIR / "alertmanager-discord.yaml"
        self.assertTrue(am_path.is_file(), "Missing alertmanager-discord.yaml")
        content = am_path.read_text(encoding="utf-8")
        self.assertIn("kind: AlertmanagerConfig", content)
        self.assertIn("discord-critical", content)
        self.assertIn("discord-warning", content)
        self.assertIn("repeatInterval: 30m", content)
        self.assertIn("repeatInterval: 4h", content)
        self.assertIn("sendResolved: true", content)
        self.assertIn("value: ServiceUnavailable", content)
        self.assertIn("name: alertmanager-discord-webhooks", content)

    def test_runbooks_exist_for_all_alert_categories(self):
        expected_runbooks = (
            "README.md",
            "cpu-high.md",
            "high-latency-and-errors.md",
            "ml-uncertainty-and-coverage.md",
            "pod-crash-and-service-down.md",
            "platform-ha-outbox-dlq.md",
        )
        for filename in expected_runbooks:
            path = RUNBOOKS_DIR / filename
            self.assertTrue(path.is_file(), f"Missing runbook file: {path}")
            self.assertGreater(path.stat().st_size, 200, f"Runbook {filename} is unexpectedly short")


if __name__ == "__main__":
    unittest.main()
