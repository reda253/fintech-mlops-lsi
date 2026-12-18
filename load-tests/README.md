# load-tests/ — owner P4

k6 scenarios, chaos scripts, experiment results.

## P4 load and chaos evidence

Existing execution remains opt-in. `make experiment NAME=C4 RUN=1` prints a
plan only. It does not authorize a fault, load, or shared configuration change.
See `docs/specs/P4_DevOps_1.md`, D28 (second generator) and D29 (three runs).

## Offline campaign review

`campaign_review.py` inventories the main scenario and C1-C9, runs 1-3, using
existing `coordinator.json`, `before.json`, `after.json` and `summary.json` files.
It does not contact Kubernetes, PostgreSQL, Grafana or Prometheus. Evidence must
stay inside the selected root; a run number/directory cannot count twice.

Create a manifest with actual paths relative to your private evidence root:

```json
{
  "runs": [{"name": "C1", "run": 1, "directory": "C1-run-1"}],
  "videos": {"C1": "videos/C1.mp4"}
}
```

```cmd
python -B load-tests/campaign_review.py --manifest output/campaign-manifest.json --root output/campaign --output output/campaign-review.json
```

Exit 1 means evidence is incomplete, not that the tool injected a fault.
It requires a completed coordinator, a second generator, matching before/after
identities and SQL prefixes, no reported collection gaps, metrics/SQL snapshots,
three finite observations and a nonempty video file. It reports median/min/max
and retains nonzero k6 exit codes. Video hashes prove file identity only; a human
must review the video and evaluate each experiment's hypothesis. An inventory
is not an experiment verdict or proof of exactly-once transaction behavior.

Capacity is separate. First review a Git change that fixes each workload and HPA
at its minimum or maximum; this tool never scales workloads. After approval and
deployment, capture the read-only admission snapshot:

```sh
python load-tests/capacity_guard.py --context kind-fintech --mode capacity-min --steps 10 --output capacity-min.json
```

Have the team approve that file's SHA256 and the memory budget, duration and
second generator. Pass `--capacity-snapshot capacity-min.json` and
`--capacity-snapshot-sha256 <approved-sha256>` to `run_experiment.py`, together
with the existing HTTPS, authentication, monitoring and fixture arguments.
Its default remains a plan; `--execute` still needs explicit authorization.
The coordinator checks fixed replicas throughout the run and aborts on drift.
Repeat for capacity-max only after reviewing its larger memory requirements.
Analyze each actual result with:

```sh
python load-tests/calibration.py --mode C_min --summary RUN/summary.json --coordinator RUN/coordinator.json --output calibration-min.json
```

All passing steps give a lower bound, not a saturation ceiling. Nonzero k6
exits remain in the report. No measured C_min/C_max is supplied by this change.
Each run binds its summary, frozen private payloads, scenario, workload images,
resources and exact MODEL_URI by hash. Three runs must use the same provenance
and distinct SQL run IDs to qualify for comparison. HPA replica changes remain
allowed during main/chaos runs, unlike the fixed capacity calibration.

C5 plans a 90-second outage (allowed range 90–120 seconds), which needs explicit
authorization. It records node taints and checks recovery; it does not claim
that eviction happens exactly 30 seconds after power loss. C6/C7 use graceful
Pod replacements, not forced crashes. C9 remains an isolated lab mechanism
test, not a completed shared/protected-GitHub recovery experiment.

Keep payloads, credentials, raw SQL snapshots and recordings outside Git. Never
substitute fabricated observations, unit fixtures or same-host smoke tests for
official runs. Review HTTPS trust, scoped auth, P5 remote-write, monitoring,
backups, fixture approval and recovery before any authorized campaign.
