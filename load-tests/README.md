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

Capacity is separate: reuse `calibration.py` with each approved capacity-step
summary. All passing steps give a lower bound, not a saturation ceiling.
No C_min/C_max is supplied by this change. The current coordinator deliberately
refuses capacity execution without the reviewed fixed-replica procedure, and C9
is a lab mechanism test rather than a completed shared experiment campaign.

Keep payloads, credentials, raw SQL snapshots and recordings outside Git. Never
substitute fabricated observations, unit fixtures or same-host smoke tests for
official runs. Review HTTPS trust, scoped auth, P5 remote-write, monitoring,
backups, fixture approval and recovery before any authorized campaign.
