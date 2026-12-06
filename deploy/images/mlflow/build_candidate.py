"""Build a local, identifiable MLflow 3.17.2 security candidate; never install it.

The 3.17.2 base stays visible to scanners, with an explicit local revision.
This tool creates no exemption
and performs no network requests. All inputs are checked against reviewed pins.
"""
from __future__ import annotations

import argparse
import ast
import base64
import csv
from email.parser import BytesParser
import hashlib
import io
import json
from pathlib import Path
import re
import zipfile

ROOT = Path(__file__).resolve().parent
MODULE = "mlflow/store/tracking/file_store.py"
DIST_INFO = "mlflow_skinny-3.17.2.dist-info"
CANDIDATE_VERSION = "3.17.2+fintech.security.1"
CANDIDATE_DIST_INFO = f"mlflow_skinny-{CANDIDATE_VERSION}.dist-info"
HUNK = re.compile(r"@@ -(\d+)(?:,(\d+))? \+(\d+)(?:,(\d+))? @@(?:.*)\n")


def sha256(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def require_hash(data: bytes, expected: str, label: str) -> None:
    if sha256(data) != expected:
        raise ValueError(f"{label}: SHA256 mismatch; refusing to build")


def apply_patch(source: str, patch: str) -> str:
    """Apply only this single-file unified diff, with exact context and counts."""
    lines = patch.splitlines(keepends=True)
    if lines[:2] != [f"--- a/{MODULE}\n", f"+++ b/{MODULE}\n"]:
        raise ValueError("Unexpected patch target")
    original = source.splitlines(keepends=True)
    output: list[str] = []
    cursor, index, hunks = 0, 2, 0
    while index < len(lines):
        match = HUNK.fullmatch(lines[index])
        if not match:
            raise ValueError("Invalid unified diff hunk")
        old_start, old_count, new_start, new_count = (
            int(value) if value is not None else 1 for value in match.groups()
        )
        start = old_start - 1 if old_count else old_start
        if not cursor <= start <= len(original):
            raise ValueError("Overlapping or invalid hunk position")
        output.extend(original[cursor:start])
        cursor = start
        expected_new = new_start - 1 if new_count else new_start
        if len(output) != expected_new:
            raise ValueError("Invalid new-file hunk position")
        consumed = produced = 0
        index += 1
        while index < len(lines) and not lines[index].startswith("@@ "):
            line = lines[index]
            if line[:1] not in {" ", "+", "-"}:
                raise ValueError("Unsupported patch line")
            if line[0] in " -":
                if cursor >= len(original) or original[cursor] != line[1:]:
                    raise ValueError("Patch context does not match")
                cursor += 1
                consumed += 1
            if line[0] in " +":
                output.append(line[1:])
                produced += 1
            index += 1
        if (consumed, produced) != (old_count, new_count):
            raise ValueError("Invalid hunk line counts")
        hunks += 1
    if not hunks:
        raise ValueError("Empty patch")
    output.extend(original[cursor:])
    return "".join(output)


def wheel_record(entries: dict[str, bytes]) -> bytes:
    record_name = f"{CANDIDATE_DIST_INFO}/RECORD"
    buffer = io.StringIO(newline="")
    writer = csv.writer(buffer, lineterminator="\n")
    for name, data in sorted(entries.items()):
        if name == record_name:
            continue
        digest = base64.urlsafe_b64encode(hashlib.sha256(data).digest()).rstrip(b"=")
        writer.writerow([name, "sha256=" + digest.decode("ascii"), len(data)])
    writer.writerow([record_name, "", ""])
    return buffer.getvalue().encode("utf-8")


def candidate_bytes(official: bytes, patch: bytes, manifest: dict) -> bytes:
    if (manifest["schema"], manifest["upstream_version"], manifest["internal_version"]) != (
        1, "3.17.2", CANDIDATE_VERSION
    ):
        raise ValueError("Unexpected candidate identity")
    require_hash(official, manifest["official_wheel"]["sha256"], "Official wheel")
    require_hash(patch, manifest["patch_sha256"], "Patch")
    with zipfile.ZipFile(io.BytesIO(official)) as archive:
        names = archive.namelist()
        if len(names) != len(set(names)):
            raise ValueError("Duplicate wheel entries")
        if any(name.endswith(("/RECORD.jws", "/RECORD.p7s")) for name in names):
            raise ValueError("Signed upstream wheel requires a separate signing review")
        entries = {name: archive.read(name) for name in names}
    metadata = BytesParser().parsebytes(entries[f"{DIST_INFO}/METADATA"])
    if (metadata["Name"], metadata["Version"]) != ("mlflow-skinny", "3.17.2"):
        raise ValueError("Unexpected wheel package metadata")
    metadata_name = f"{DIST_INFO}/METADATA"
    version_header = b"\nVersion: 3.17.2\n"
    if entries[metadata_name].count(version_header) != 1:
        raise ValueError("Unexpected version header")
    entries[metadata_name] = entries[metadata_name].replace(
        version_header, f"\nVersion: {CANDIDATE_VERSION}\n".encode(), 1
    )
    source = entries[MODULE]
    require_hash(source, manifest["source_sha256"], "Original FileStore")
    patched = apply_patch(source.decode("utf-8"), patch.decode("utf-8")).encode("utf-8")
    require_hash(patched, manifest["patched_source_sha256"], "Patched FileStore")
    ast.parse(patched)
    entries[MODULE] = patched
    wheel_name = f"{DIST_INFO}/WHEEL"
    wheel_metadata = BytesParser().parsebytes(entries[wheel_name])
    if wheel_metadata.get("Build") or wheel_metadata.get_all("Tag") != ["py3-none-any"]:
        raise ValueError("Unexpected upstream wheel build or tags")
    if wheel_metadata.get('Wheel-Version') != '1.0' or wheel_metadata.get('Root-Is-Purelib') != 'true':
        raise ValueError("Unexpected wheel format")
    entries[wheel_name] = b"Wheel-Version: 1.0\nGenerator: fintech-security-candidate-1\nRoot-Is-Purelib: true\nTag: py3-none-any\n\n"
    provenance = {
        "build_kind": "internal-security-candidate",
        "not_upstream_release": True,
        "pins": manifest,
    }
    entries = {
        name.replace(DIST_INFO + '/', CANDIDATE_DIST_INFO + '/', 1)
        if name.startswith(DIST_INFO + '/') else name: data
        for name, data in entries.items()
    }
    entries[f"{CANDIDATE_DIST_INFO}/fintech-security-provenance.json"] = (
        json.dumps(provenance, indent=2, sort_keys=True) + "\n"
    ).encode("utf-8")
    entries[f"{CANDIDATE_DIST_INFO}/RECORD"] = wheel_record(entries)
    output = io.BytesIO()
    # Stored ZIP entries avoid platform-dependent compressor output. Every
    # timestamp and permission is fixed; the upstream licenses are preserved.
    with zipfile.ZipFile(output, "w", compression=zipfile.ZIP_STORED) as archive:
        for name, data in sorted(entries.items()):
            info = zipfile.ZipInfo(name, date_time=(1980, 1, 1, 0, 0, 0))
            info.create_system = 3
            info.external_attr = 0o100644 << 16
            archive.writestr(info, data)
    return output.getvalue()


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--wheel", type=Path, required=True, help="Official, unmodified PyPI wheel")
    parser.add_argument("--output-dir", type=Path, required=True, help="Local candidate artifacts only")
    args = parser.parse_args()
    manifest = json.loads((ROOT / "security-manifest.json").read_text(encoding="utf-8"))
    if args.wheel.name != manifest["official_wheel"]["filename"]:
        raise ValueError("Unexpected input filename")
    built = candidate_bytes(args.wheel.read_bytes(), (ROOT / "filestore-security.patch").read_bytes(), manifest)
    args.output_dir.mkdir(parents=True, exist_ok=True)
    name = f"mlflow_skinny-{CANDIDATE_VERSION}-py3-none-any.whl"
    output = args.output_dir / name
    if output.exists():
        require_hash(output.read_bytes(), sha256(built), "Existing output")
    else:
        with output.open("xb") as stream:
            stream.write(built)
    print(json.dumps({"file": str(output), "sha256": sha256(built), "status": "LOCAL CANDIDATE; NOT DEPLOYED; NO SCAN EXEMPTION"}, indent=2))


if __name__ == "__main__":
    main()
