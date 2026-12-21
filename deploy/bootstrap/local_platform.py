"""Non-destructive local Compose startup and repeatable PostgreSQL bootstrap."""

from __future__ import annotations

import argparse
import ctypes
import os
from pathlib import Path
import secrets
import subprocess
import sys


ROOT = Path(__file__).resolve().parents[2]
COMPOSE_FILES = (
    "docker-compose.yml",
    "docker-compose.customer.yml",
    "docker-compose.transaction.yml",
    "docker-compose.apps.yml",
    "docker-compose.frontend.yml",
)
SERVICES = ("auth", "customer", "transaction", "risk", "notification", "audit")
DB_ROLES = {service: f"{service}_user" for service in SERVICES}
DB_ROLES["mlflow"] = "mlflow_user"
DB_ROLES["audit_migrator"] = "audit_migrator"


def _quote(value: str) -> str:
    if "\x00" in value:
        raise ValueError("NUL in a local password")
    return "'" + value.replace("'", "''") + "'"


def bootstrap_sql(passwords: dict[str, str]) -> str:
    """Only create missing roles/schemas; never replace passwords or data."""
    missing = DB_ROLES.keys() - passwords.keys()
    if missing:
        raise ValueError(f"Missing database passwords: {sorted(missing)}")
    lines = ["BEGIN;", "REVOKE CREATE ON SCHEMA public FROM PUBLIC;"]
    for name, role in DB_ROLES.items():
        lines.append(
            "DO $$ BEGIN IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = "
            + _quote(role)
            + ") THEN EXECUTE 'CREATE ROLE "
            + role
            + " LOGIN PASSWORD ' || quote_literal("
            + _quote(passwords[name])
            + "); END IF; END $$;"
        )
    for name in SERVICES + ("mlflow",):
        owner = "audit_migrator" if name == "audit" else DB_ROLES[name]
        lines.append(f"CREATE SCHEMA IF NOT EXISTS {name} AUTHORIZATION {owner};")
        lines.append(
            "DO $$ BEGIN IF (SELECT pg_get_userbyid(nspowner) FROM pg_namespace "
            + f"WHERE nspname = '{name}') <> '{owner}' THEN "
            + f"RAISE EXCEPTION 'Schema {name} has unexpected owner'; END IF; END $$;"
        )
    for name, role in DB_ROLES.items():
        schema = "audit" if name in ("audit", "audit_migrator") else name
        lines.append(f"ALTER ROLE {role} SET search_path = {schema};")
    lines.extend(
        (
            "GRANT USAGE ON SCHEMA audit TO audit_user;",
            "ALTER DEFAULT PRIVILEGES FOR ROLE audit_migrator IN SCHEMA audit "
            "GRANT SELECT, INSERT ON TABLES TO audit_user;",
            "ALTER DEFAULT PRIVILEGES FOR ROLE audit_migrator IN SCHEMA audit "
            "GRANT USAGE ON SEQUENCES TO audit_user;",
            "GRANT SELECT, INSERT ON ALL TABLES IN SCHEMA audit TO audit_user;",
            "GRANT USAGE ON ALL SEQUENCES IN SCHEMA audit TO audit_user;",
            "DO $$ BEGIN IF EXISTS (SELECT 1 FROM pg_class c JOIN pg_namespace n "
            "ON n.oid = c.relnamespace WHERE n.nspname = 'audit' "
            "AND c.relkind IN ('r','p') AND "
            "(has_table_privilege('audit_user', c.oid, 'UPDATE') "
            "OR has_table_privilege('audit_user', c.oid, 'DELETE'))) "
            "THEN RAISE EXCEPTION 'audit_user has write privileges beyond INSERT'; "
            "END IF; END $$;",
            "COMMIT;",
        )
    )
    return "\n".join(lines) + "\n"


def read_local_env(path: Path) -> dict[str, str]:
    values: dict[str, str] = {}
    for line in path.read_text(encoding="utf-8").splitlines():
        if not line or line.startswith("#"):
            continue
        key, sep, value = line.partition("=")
        if not sep or not key.replace("_", "").isalnum():
            raise ValueError(f"Invalid local environment file: {path.name}")
        values[key] = value
    return values


def create_missing_local_files() -> None:
    rabbit = {"RABBITMQ_USER": "fintech", "RABBITMQ_PASSWORD": "fintech"}
    for service in SERVICES:
        path = ROOT / f".env.{service}.local"
        if path.exists():
            continue
        values = {"DB_PASSWORD": secrets.token_urlsafe(36)}
        if service in ("auth", "transaction", "risk", "audit", "notification"):
            values.update(rabbit)
        if service == "customer":
            values["CARD_HMAC_KEY"] = secrets.token_urlsafe(48)
        if service == "transaction":
            values.update(
                TX_SERVICE_USERNAME="simulateur1",
                TX_SERVICE_PASSWORD="simulateur-demo-2026",
            )
        if service == "audit":
            values["FLYWAY_PASSWORD"] = secrets.token_urlsafe(36)
        with path.open("x", encoding="utf-8") as stream:
            stream.write("".join(f"{key}={value}\n" for key, value in values.items()))
        os.chmod(path, 0o600)
        print(f"Created {path.name}; keep it outside Git and reuse it between runs")
    key = ROOT / "secrets" / "jwt-private.pem"
    if not key.exists():
        key.parent.mkdir(exist_ok=True)
        subprocess.run(
            ["openssl", "genpkey", "-algorithm", "RSA", "-pkeyopt", "rsa_keygen_bits:2048", "-out", str(key)],
            check=True,
            stdout=subprocess.DEVNULL,
            stderr=subprocess.DEVNULL,
        )
        os.chmod(key, 0o600)
        print("Created local RSA 2048 PKCS#8 signing key")


def load_passwords() -> dict[str, str]:
    files = {name: read_local_env(ROOT / f".env.{name}.local") for name in SERVICES}
    passwords = {name: files[name]["DB_PASSWORD"] for name in SERVICES}
    passwords["audit_migrator"] = files["audit"]["FLYWAY_PASSWORD"]
    # The base Compose file uses this local-only default for MLflow.
    passwords["mlflow"] = os.environ.get("MLFLOW_DB_PASSWORD", "mlflow")
    for name, values in files.items():
        if not values.get("DB_PASSWORD") or "replace-with" in values["DB_PASSWORD"]:
            raise ValueError(f"Set a real DB_PASSWORD in .env.{name}.local")
        if name in ("auth", "transaction", "risk", "audit", "notification"):
            if not values.get("RABBITMQ_USER") or not values.get("RABBITMQ_PASSWORD") or "replace-with" in values["RABBITMQ_PASSWORD"]:
                raise ValueError(f"Set RABBITMQ_USER and RABBITMQ_PASSWORD in .env.{name}.local")
    if len(files["customer"].get("CARD_HMAC_KEY", "").encode()) < 32 or "replace-with" in files["customer"]["CARD_HMAC_KEY"]:
        raise ValueError("Keep a stable CARD_HMAC_KEY of at least 32 bytes")
    if not files["audit"].get("FLYWAY_PASSWORD") or "replace-with" in files["audit"]["FLYWAY_PASSWORD"]:
        raise ValueError("Missing audit Flyway password")
    if not files["transaction"].get("TX_SERVICE_USERNAME") or not files["transaction"].get("TX_SERVICE_PASSWORD") or "replace-with" in files["transaction"]["TX_SERVICE_PASSWORD"]:
        raise ValueError("Set the local SIMULATEUR credentials in .env.transaction.local")
    return passwords


def free_memory_bytes() -> int:
    if sys.platform == "win32":
        class MEMORYSTATUSEX(ctypes.Structure):
            _fields_ = [("dwLength", ctypes.c_ulong), ("dwMemoryLoad", ctypes.c_ulong)] + [
                (name, ctypes.c_ulonglong)
                for name in ("ullTotalPhys", "ullAvailPhys", "ullTotalPageFile", "ullAvailPageFile", "ullTotalVirtual", "ullAvailVirtual", "ullAvailExtendedVirtual")
            ]

        status = MEMORYSTATUSEX()
        status.dwLength = ctypes.sizeof(status)
        if not ctypes.windll.kernel32.GlobalMemoryStatusEx(ctypes.byref(status)):
            raise OSError("Cannot read Windows available memory")
        return status.ullAvailPhys
    data = (Path("/proc/meminfo").read_text(encoding="ascii"))
    for line in data.splitlines():
        if line.startswith("MemAvailable:"):
            return int(line.split()[1]) * 1024
    raise OSError("Cannot read available memory")


def compose(*args: str, env: dict[str, str] | None = None, input_text: str | None = None) -> None:
    command = ["docker", "compose"]
    for path in COMPOSE_FILES:
        command += ["-f", path]
    command += list(args)
    subprocess.run(command, cwd=ROOT, env=env, input=input_text, text=True, check=True)


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("action", choices=("up", "stop", "ps"))
    parser.add_argument("--no-build", action="store_true", help="Use already loaded compatible images")
    args = parser.parse_args()
    if args.action == "stop":
        compose("stop")
        return
    if args.action == "ps":
        compose("ps")
        return
    available = free_memory_bytes()
    print(f"Available host RAM: {available / 1024**3:.2f} GiB")
    if available < 6 * 1024**3:
        raise SystemExit("At least 6 GiB free host RAM is required before full local startup; no containers changed")
    sparkov = Path(os.environ.get("SPARKOV_DATA_DIR", str(ROOT / "ml/data/raw"))).resolve()
    if not all((sparkov / name).is_file() for name in ("fraudTrain.csv", "fraudTest.csv")):
        raise SystemExit("Set SPARKOV_DATA_DIR to the existing directory containing fraudTrain.csv and fraudTest.csv")
    create_missing_local_files()
    passwords = load_passwords()
    env = dict(os.environ, SPARKOV_DATA_DIR=str(sparkov))
    compose("up", "-d", "--wait", "postgres", "rabbitmq", env=env)
    compose("exec", "-T", "postgres", "psql", "-X", "-v", "ON_ERROR_STOP=1", "-U", "fintech", "-d", "fintech", env=env, input_text=bootstrap_sql(passwords))
    print("Database roles and schemas verified; existing passwords and data were not changed")
    compose("up", "-d", "--wait", "--no-build" if args.no_build else "--build", env=env)
    compose("ps", env=env)


if __name__ == "__main__":
    main()
