# Resource diagnosis and candidate monitoring profile

16 December correction: the component table below totals **1184 MiB requests**,
not 1284; limits total 2412 MiB. Historical combined budgets later in this file
used the incorrect subtotal. The corrected current totals and live observation
are in the [delivery checkpoint](p4-delivery-validation-20261216.md).

Read-only observation: Windows reports 16,849,256,448 physical bytes, 12 logical
CPUs, 16,454,352 KiB OS-visible RAM. Docker reports 8,163,373,056 bytes (7.60 GiB).
No %USERPROFILE%/.wslconfig exists. This is consistent with WSL2's documented
default cap of 50% Windows memory, not evidence that the machine has only 8 GB.
Reference: https://learn.microsoft.com/en-us/windows/wsl/wsl-config

Before the authorized stop, the restore cluster used about 694 MiB; all five
kind node containers together used about 6.1 GiB. The idle restore cluster had
no Jobs, CronJobs, StatefulSets or active pg_dump/pg_restore/psql processes.
Only fintech-gitops-restore-control-plane was stopped, preserving its container
and both mounts. No other cluster was stopped and no container/volume was deleted.
Principal nodes stayed Ready; all eight applications were available; PostgreSQL
and RabbitMQ pods stayed Running and PVC UIDs/volume names stayed unchanged.

After the stop, kind containers consume about 5.4 GiB plus new small lab
fixtures. Windows free RAM was 1,190,356 KiB on the later recovery check versus
roughly 0.9–1.1 GiB before; another immediate sample was only 455,240 KiB.
Container usage removal is measurable; host free RAM is affected by concurrent
workloads and WSL reclamation. Do not claim a fixed 694 MiB host-memory gain.

## WSL plan, not applied

Candidate initial cap: `[wsl2]` followed by `memory=10GB` in .wslconfig. There
is no current file to merge, but recheck before any write and preserve every
existing key if it appears. Keep CPU/swap/network defaults unchanged initially.
10 GB leaves at most roughly 6 GB physical for Windows; 12 GB leaves roughly
4 GB. Current Windows headroom does not justify 12 GB. Close unneeded host
applications and measure again before requesting a 10 GB change/restart.
Do not use swap as capacity for the official latency experiments.

The resource change and WSL/Docker restart remain unauthorized. Recovery plan:
record contexts, image versions, PVC names/UIDs and artifact references first;
after restart verify Docker allocation, all intended nodes, application rollouts,
postgres/rabbit pods and unchanged PVC identities. MLflow is absent here, so
artifact/model recovery must be checked on its actual host. Restarting the
restore lab later uses the same container: docker start fintech-gitops-restore-control-plane.

## Monitoring candidate, chart 94.5.0

Use existing P5 values plus deploy/monitoring/light-values.yaml. This keeps
Prometheus, Grafana, Alertmanager, exporters, Loki, Alloy and all ServiceMonitor
discovery/rules; only sizing and Prometheus retention/storage are adjusted.
P5 must approve the shorter one-day retention and persist exported experiment
evidence outside the retention window. No existing PVC is resized by this plan.

| Component | Instances | Request MiB each | Limit MiB each |
|---|---:|---:|---:|
| Prometheus | 1 | 384 | 768 |
| Grafana | 1 | 96 | 192 |
| Grafana dashboard/datasource sidecars | 2 | 16 | 48 |
| Alertmanager | 1 | 32 | 96 |
| Operator | 1 | 48 | 96 |
| kube-state-metrics | 1 | 24 | 64 |
| Node exporter | 3 | 24 | 64 |
| Prometheus/Alertmanager reloaders | 2 | 24 | 48 |
| Loki, existing P5 manifest | 1 | 256 | 512 |
| Alloy, existing P5 DaemonSet | 3 | 64 | 100 |
| **Steady-state subtotal** | | **1184 MiB** | **2412 MiB** |

Admission jobs, init containers, runtime overhead, buffers/page cache and
optional chart sidecars add transient usage. Requests/limits are configuration
bounds, not observed expected consumption. Runtime consumption remains to be
measured; lower requests do not prove a lower working set.

Current 7.6 GiB allocation minus ~5.4 GiB existing kind usage leaves ~2.2 GiB
before new fixtures, operator jobs, monitoring or app rolling surges. The
monitoring limits alone sum to ~2.36 GiB. The full stack is therefore still
BLOCKED for installation at current allocation. Increasing the cap also needs
physical host headroom. Do not stop the active GitOps lab or shared workloads
without separate authorization.

After P5 review and memory clearance: validate the profile in the lab, establish
CRDs/operator readiness, activate the SINGLE central P5 ServiceMonitor set,
prove targets UP and CPU/throttling/memory/latency/replica/event panels and
alerts. No runtime monitoring result is claimed from a successful Helm render.

## Final sampling and scheduling budget

After the extra isolated tests, four running kind nodes used about 5.54 GiB
(lab 1.511, principal 0.769, workers 1.741 and 1.514 GiB). Four preserved local
Git fixture servers added about 81 MiB. Windows free physical memory in this
sample was 1,639,548 KiB; this is a point measurement, not a guaranteed gain.
The restore node remained exited with both mounts, and principal nodes and
application availability remained healthy. No additional node was stopped.

Rendered application/data/ML requests total 6144 MiB at minimum replicas and
10368 MiB at configured HPA maxima (workload-memory-budget.json in local
evidence). Adding the candidate monitoring requests gives 7428 / 11652 MiB,
before Argo CD, Kubernetes, rolling surges, test Jobs and Windows. Consequently
even a 10 GiB Docker cap cannot reserve all HPA maxima. A 12 GiB cap does not
prove sufficient headroom either. Resolve measured workload/P5 sizing and host
headroom before requesting any allocation change or multi-worker experiment.
