# P4 review — 8 December 2026

Update, 9 December: PR150 and PR151 are now merged as `bb5332667baeb416964dd826a173876033405dd3`
and `3c6fe6703f2c52f6182f7d8a0ebf6229ec1ad974`. Merge `be0a2b9` preserves the
P4 branch and these two contributions. The review below describes their
pre-merge state. No migration or rollout was performed by this update.

## PR 150: GO for review, migration still requires approval

Reviewed HEAD `94bc81dd004c6ca3f1036bbd0f74b07ff30fbec9`:
17 successful check runs, none failed/pending; mergeable/clean at observation.
Only MLflow startupProbe is added: /health, period 5 s, timeout 5 s,
failureThreshold 60 (approximately 300 s). Kubernetes defers liveness and
readiness probes until startup succeeds. This protects a cold boot from the
existing short liveness window and retains Recreate for the single RWO PVC.

The reported 39 restarts explain the problem, but no migration-duration trace
is attached. Five minutes is a bounded allowance, not proof every migration
will complete within it. Record actual startup duration during the approved
cutover; investigate if it approaches the limit. A probe-triggered restart
can still occur after the startup budget is exhausted. No reason to block
the targeted improvement was found. Do not apply it separately to the live
single pod without coordinating the resulting restart.
Python CI is path-filtered and does not trigger for this deploy-only diff;
its two jobs explain the 17 checks here versus 19 on the load-tests PR.

## PR 151: GO for review

Reviewed HEAD `e727c981b8b6d1c8526f47175edd9df29885d985`:
19 successful check runs, none failed/pending; mergeable/clean at observation.
Adds model_inference_ms Trend and p95<50 threshold on non-smoke profiles,
using the response inference_ms. Existing error, dropped-iteration and HTTP
latency checks remain. Numeric values are milliseconds and k6 time Trends
use milliseconds; summaryTrendStats already includes p95/p99.

The API contract checks reject a missing/negative inference_ms. For diagnosis,
also compare model metric samples with successful responses, and enforce
finite nonnegative samples if that input validation is later tightened.
Reported 6000-request baseline and 100-case/smoke measurements are author
evidence, not rerun here. The actual model timing boundary should always be
documented: a response timer does not include HTTP queueing or serialization.

Neither review grants merge permission or establishes readiness for shared
deployment. PR metadata and check results are saved locally under
output/p4-audit-20261208/pr-150.json and pr-151.json.

## Capacity: no change to limits or minimum replicas yet

Omar reports 200 rps for 5 minutes: 2 replicas HTTP p95 112 ms, model p95
15.1 ms; 5 replicas HTTP p95 3.78 ms, model p95 1.73 ms; zero errors.
Raw results, machine budget, exact version, payloads, warmup and timestamps
are not available here, so the figures are reported rather than independently
verified. Two replicas satisfy the architecture model p95<50 ms; they fail
the existing stricter ML HTTP p95<50 ms load-test gate. End-to-end p95<500 ms
cannot be inferred from an internal /predict benchmark.

The cluster on this machine currently has no ML-service or HPA. Its healthy
Metrics Server cannot explain an HPA event on Omar's different environment.
Collect diagnostics there using deploy/bootstrap/hpa_diagnostics.py, with
repeat snapshots around an approved identical 200 rps run. Keep CPU limits
unchanged. Record metrics timestamp/window, HPA conditions/recommendations,
first CPU crossing, desired replicas, creation/Ready times and model startup.
Use Prometheus throttled_periods/periods counters; do not conclude throttling
from an HTTP p95 difference alone.

Ask Omar to provide comparable 3- and 4-replica results and the existing 2/5
raw summaries. Keep model version, image digest, data, alpha, hardware and
arrival profile fixed; record drops, client CPU and warmup. Select the lowest
replica count satisfying the agreed gates and measured whole-machine memory
budget. No new sizing architecture decision is adopted before those data.

## Migration evidence location

Original bundle is reported at `~/mlflow-rehearsal-20261205.tar.gz` on Omar's
machine. This local Windows checkout cannot resolve that remote home path.
Request its private SHA-256 manifest, source cluster identity, dump/artifact
timestamps, logs and full image digest. Do not publish the bundle or secrets.
Use D58 (the earlier PR description called it D54 before renumbering).
Keep documented successful migration and challenger predictions as acquired.
Explicit champion loading and executed rollback remain separate evidence gates.
Before shared migration: merge PR150 by authorization, include its probe in
the approved server manifest, take a fresh coherent DB/artifact backup, verify
both hashes and restore instructions, then approve the actual cutover. D20
remains models:/fraud-detector/1; alias preservation does not change serving.
