"""Render (never deploy) an isolated Transaction readiness Pod for the scratch DB."""

import copy
import json
import subprocess


CONTEXT = "kind-fintech"
NAME = "transaction-restore-check"
DATABASE = "fintech_restore_test"


def probe(deployment):
    if (deployment.get("kind") != "Deployment"
            or deployment.get("metadata", {}).get("name") != "transaction-service"
            or deployment["metadata"].get("namespace") != "fintech"):
        raise ValueError("Expected the live fintech/transaction-service Deployment")
    source = deployment["spec"]["template"]["spec"]
    if len(source.get("containers", [])) != 1 or source.get("initContainers"):
        raise ValueError("Expected one application container and no init containers")
    app = source["containers"][0]
    # Copy credential references only, never values or external broker credentials.
    env = []
    for name in ("DB_USER", "DB_PASSWORD"):
        entries = [entry for entry in app.get("env", []) if entry["name"] == name]
        if len(entries) != 1:
            raise ValueError("Missing unique DB credential reference")
        ref = entries[0].get("valueFrom", {}).get("secretKeyRef", {})
        if ref.get("name") != "transaction-service-db" or ref.get("optional"):
            raise ValueError("Unexpected database credential ownership")
        expected_key = "username" if name == "DB_USER" else "password"
        if ref.get("key") != expected_key or "value" in entries[0]:
            raise ValueError("Expected a required DB Secret key reference")
        env.append(copy.deepcopy(entries[0]))
    overrides = {
        "DB_URL": f"jdbc:postgresql://postgres.data.svc.cluster.local:5432/{DATABASE}",
        "SPRING_FLYWAY_ENABLED": "false",
        "SPRING_JPA_HIBERNATE_DDL_AUTO": "validate",
        "SPRING_DATASOURCE_HIKARI_CONNECTION_INIT_SQL": "SET default_transaction_read_only = on",
        "FINTECH_OUTBOX_ENABLED": "false",
        # #140 has an unconditional scheduled re-evaluation job. Keep its first
        # tick beyond this Pod's hard lifetime, with read-only DB sessions too.
        "TRANSACTION_REEVALUATION_INTERVAL_MS": "86400000",
        "TRANSACTION_REEVALUATION_BATCH_SIZE": "0",
        "CUSTOMER_URL": "http://127.0.0.1:9",
        "RISK_URL": "http://127.0.0.1:9",
        "AUTH_URL": "http://127.0.0.1:9",
        "SPRING_RABBITMQ_HOST": "127.0.0.1",
        "SPRING_RABBITMQ_PORT": "9",
        "SPRING_RABBITMQ_LISTENER_SIMPLE_AUTO_STARTUP": "false",
        "SPRING_RABBITMQ_LISTENER_DIRECT_AUTO_STARTUP": "false",
        "JWKS_URI": "http://127.0.0.1:9/.well-known/jwks.json",
        "MANAGEMENT_ENDPOINT_HEALTH_PROBES_ENABLED": "true",
        "MANAGEMENT_ENDPOINT_HEALTH_GROUP_READINESS_INCLUDE": "readinessState,db",
    }
    env.extend({"name": name, "value": value} for name, value in overrides.items())
    container = {
        "name": "app", "image": app["image"], "imagePullPolicy": app.get("imagePullPolicy", "IfNotPresent"),
        "env": env, "ports": [{"name": "http", "containerPort": 8083}],
        "securityContext": {"allowPrivilegeEscalation": False, "readOnlyRootFilesystem": True,
                            "capabilities": {"drop": ["ALL"]}},
        "resources": copy.deepcopy(app["resources"]),
        "volumeMounts": [{"name": "tmp", "mountPath": "/tmp"}],
        "readinessProbe": {"httpGet": {"path": "/actuator/health/readiness", "port": "http"},
                           "periodSeconds": 5, "timeoutSeconds": 3},
    }
    pod = {"apiVersion": "v1", "kind": "Pod",
           "metadata": {"name": NAME, "namespace": "fintech",
                        "labels": {"fintech.local/restore-check": "true"}},
           "spec": {"automountServiceAccountToken": False, "restartPolicy": "Never", "activeDeadlineSeconds": 300,
                    "securityContext": {"runAsNonRoot": True, "runAsUser": 10001,
                                        "runAsGroup": 10001, "fsGroup": 10001,
                                        "seccompProfile": {"type": "RuntimeDefault"}},
                    "containers": [container], "volumes": [{"name": "tmp", "emptyDir": {"sizeLimit": "128Mi"}}]}}
    if source.get("imagePullSecrets"):
        pod["spec"]["imagePullSecrets"] = copy.deepcopy(source["imagePullSecrets"])
    return pod


if __name__ == "__main__":
    result = subprocess.run(["kubectl", "--context", CONTEXT, "-n", "fintech", "get", "deployment",
                             "transaction-service", "-o", "json"], check=True, capture_output=True,
                            text=True, encoding="utf-8", timeout=30)
    print(json.dumps(probe(json.loads(result.stdout)), indent=2))
