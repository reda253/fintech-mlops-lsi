# Monitoring integration handoff for P5

Latest integration evidence and remaining approvals are in
[P4 infrastructure validation](p4-integration-validation.md). The observations
below retain their original 8 December date.

## Verified preparation, 8 December 2026

Reuse monitoring/k8s/kube-prometheus-stack-values.yaml and its dashboards,
rules, receivers and ServiceMonitors. No P5 source files were changed.
Official chart kube-prometheus-stack 94.5.0 was downloaded and rendered with
those values, including CRDs. Local package SHA-256:
e55d5d2b3293cc6724c0a7296e523570c6146ef9b0c93166665b9b52b273f16b.
This is a candidate pin for review with P5, not a deployed release.
Ten existing monitoring unit tests passed. Runtime target discovery, dashboards
and alert delivery have not been validated on this machine.

Shared cluster: only Traefik Helm release is installed; ServiceMonitor CRD is
absent. Metrics Server is healthy and node samples have 10–20 second windows.
The ML-service deployment is absent, so its HPA behavior cannot be measured here.

## Memory gate before isolated installation

Docker total: 8,163,373,056 bytes (7.60 GiB). Five existing kind node containers
used approximately 6.0 GiB at the observed instant. This is not an acceptable
margin for adding the full monitoring stack without threatening shared pods.
Existing chart values request 800 MiB for operator/Prometheus/Alertmanager/
Grafana/kube-state-metrics plus 32 MiB per node exporter (excluding sidecars,
webhooks, Loki, Alloy, pod overhead and growth). Prometheus alone permits 1 GiB.
P4 architecture already budgets about 9.5 GiB at minimum for the full platform.
Review Docker memory allocation and host headroom with P5 before install;
changing Docker's memory can restart all clusters and needs coordination.
Do not lower retention/resources arbitrarily to obtain a green installation.

## Installation gates

1. Agree chart pin and measured memory budget with P5. Use an isolated lab.
2. Prepare Grafana credentials with an out-of-band Secret (existingSecret
   grafana-admin-credentials). Keep Prometheus/Grafana APIs private. Alertmanager
   delivery credentials must come from the existing protected mechanism.
3. Install the chart, then wait for established ServiceMonitor and PrometheusRule
   CRDs and operator readiness. Do not suppress missing-CRD errors.
4. Apply P5's monitoring manifests only after that gate. Its central
   monitoring/k8s/servicemonitors.yaml already includes ML-service in namespace
   ml with release=prometheus. Leave deploy/k8s/ml-service/servicemonitor.yaml
   excluded to avoid scraping ML-service twice.
5. Check /api/v1/targets and verify each intended target is UP. An absent
   deployment is not a failed exporter and must not be reported as monitored.
6. Prove alert delivery and dashboard panels in the lab, then obtain shared
   deployment authorization. Preserve existing PVCs and sealing material.

## Required observations during an approved capacity run

- CPU usage: rate(container_cpu_usage_seconds_total{container!="",image!=""}[1m]).
- CPU throttling ratio: rate(container_cpu_cfs_throttled_periods_total[1m]) /
  rate(container_cpu_cfs_periods_total[1m]); align labels and exclude zero denominators.
- Memory: container_memory_working_set_bytes versus kube_pod_container_resource_limits.
- HTTP and model-only latency: keep separate histogram series and units;
  model histogram ml_inference_duration_seconds_bucket is in seconds.
- Desired/current/ready replicas: kube_horizontalpodautoscaler_status_desired_replicas,
  kube_deployment_status_replicas_available and pod readiness.
- Pod creation-to-ready: Kubernetes creationTimestamp and Ready transition
  timestamps. Keep event timestamps; Prometheus scrape cadence bounds accuracy.
- HPA reaction: first sustained CPU/request >70%, recommendation, new pod
  creation, scheduling and readiness, then model-ready/warmup. A late response
  can arise at different stages; do not assign CPU throttling without counters.

Read-only collection:

    python -B deploy/bootstrap/hpa_diagnostics.py --context <actual-context> --output <new-private-json>

Collect repeatedly on Omar's actual context during identical 2/3/4/5-replica
runs. No measurements are fabricated from this preparation.

## Prepared k6 remote-write integration

Official runs now require `--remote-write-url https://<reviewed-prometheus-host>/api/v1/write`
and `K6_PROMETHEUS_RW_USERNAME` / `K6_PROMETHEUS_RW_PASSWORD` in the child
environment. The URL must share the reviewed Prometheus HTTPS origin, contain
no credentials/query/fragment, and TLS verification is enforced. Raw JSON
timeseries are retained alongside `experimental-prometheus-rw`; p95/p99/min/max
are exported with a bounded per-run tag. Credentials are not written into the
coordinator report or the k6 summary.

The three new validation tests pass. Receiver availability, authentication,
scrape/query behavior and real metric delivery remain unverified until P5
provides the protected experiment-only endpoint. No public receiver was enabled.
The output flags follow [Grafana's remote-write documentation](https://grafana.com/docs/k6/latest/results-output/real-time/prometheus-remote-write/).
