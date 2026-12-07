# Kubernetes Deployment for `ml-service` (FastAPI)

This directory defines the Kubernetes manifests for deploying the FastAPI `ml-service` to the `ml` namespace.

## Architecture & Configuration

- **Replicas & Rollout:** 2 initial replicas managed with `RollingUpdate` strategy (`maxSurge: 1`, `maxUnavailable: 0`).
- **Autoscaling (HPA):** `autoscaling/v2` targeting 70% CPU utilization, scaling between 2 and 5 pods.
- **High Availability & Resiliency:**
  - `PodDisruptionBudget` (`minAvailable: 1`).
  - `topologySpreadConstraints` across `kubernetes.io/hostname` to evenly distribute pods between worker nodes.
- **Resource Sizing (Aligned with P4 Platform Spec §6.3):**
  - CPU Requests / Limits: `250m` / `1000m`
  - Memory Requests / Limits: `384Mi` / `768Mi`
- **Model Cache Persistence:** Mounts a `hostPath` volume at `/tmp/model-cache` (§6.10). An unprivileged `initContainer` sets ownership to `UID 10001:10001` with `775` permissions so the non-root application container can persist downloaded models across pod restarts.
- **Probes & Graceful Shutdown:**
  - Startup & Liveness: `GET /health/live` (port 8000).
  - Readiness: `GET /health/ready` (port 8000).
  - `preStop` hook: `sleep 5` ensuring in-flight requests complete before termination.

## Model modes

The `ml-service-config` ConfigMap controls where predictions come from:

| Mode | Config | Behaviour |
|---|---|---|
| Mock | `MODEL_MODE: "mock"`, `MODEL_URI: ""` | Deterministic amount heuristic, no MLflow dependency |
| Real | `MODEL_MODE: "real"`, `MODEL_URI: "models:/fraud-detector/<n>"` | Loads the packaged pyfunc artifact from MLflow, `alpha` from model metadata |

The committed ConfigMap serves the version **pinned in Git** (D20, §5.5). Promote in two steps:

1. Register the candidate as a provisional version with the `challenger` alias.
2. After the registry and non-regression gates pass, run `register_champion.py --promote-version <n> --gates <report>` to move `champion`, then open a PR that pins the ConfigMap on the exact version:

```yaml
MODEL_MODE: "real"
MODEL_URI: "models:/fraud-detector/<n>"
```

The `champion` alias is governance metadata; the ConfigMap is what the pods load and what `git revert` restores. A fresh Argo CD deployment therefore never depends on an alias whose target can move under it — but it does depend on the pinned version existing in the registry.

For dashboard or rollback drills, the **live kind cluster** can be pointed at the synthetic validation model instead:

```bash
kubectl -n ml patch configmap ml-service-config --type merge \
  -p '{"data":{"MODEL_MODE":"real","MODEL_URI":"models:/fraud-detector-smoke/1"}}'
kubectl -n ml rollout restart deploy/ml-service
```

Do not commit that smoke URI. The production ConfigMap must name the exact `models:/fraud-detector/<n>` version served, never the `@champion` alias.

### Fail-safe behaviour

- Model missing / unreachable: the process stays up, `/health/ready` and `/predict` return **503**, and the pod remains `Running 0/1`. There is no `CrashLoopBackOff`, and the rollout stops before replacing healthy replicas (`maxUnavailable: 0`).
- Warm-up inference error (bad signature, corrupt artifact): same 503 state.
- Model output missing or malformed: prediction falls back to `[0, 1]` (`REVUE`), never `[0]` (`APPROUVER`).
- An empty conformal set `[]` is preserved and treated as `REVUE` by the caller.

---

## Local Deployment & Verification (kind)

### 1. Build & Load Container Image into kind
```bash
docker build -t fintech-ml-service:dev ml-service
kind load docker-image fintech-ml-service:dev --name fintech
```

### 2. Apply Manifests
```bash
kubectl apply -k deploy/k8s/ml-service
```

### 3. Verify Rollout & Health
```bash
# Wait for rollout
kubectl -n ml rollout status deploy/ml-service

# Check pods are distributed across workers
kubectl -n ml get pods -l app=ml-service -o wide

# Check HPA status
kubectl -n ml get hpa ml-service-hpa

# Check PDB status
kubectl -n ml get pdb ml-service-pdb
```

### 4. Test Endpoints & Cache Permissions
```bash
# Port-forward to local port 8000
kubectl -n ml port-forward svc/ml-service 8000:8000

# Probes and metrics
curl -s http://localhost:8000/health/live
curl -s http://localhost:8000/health/ready
curl -s http://localhost:8000/metrics | head -n 20

# Test cache directory write access inside pod
POD_NAME=$(kubectl -n ml get pods -l app=ml-service -o jsonpath='{.items[0].metadata.name}')
kubectl -n ml exec -it "$POD_NAME" -c ml-service -- touch /tmp/model-cache/.write-test
kubectl -n ml exec -it "$POD_NAME" -c ml-service -- ls -la /tmp/model-cache/
```

### 5. Real-mode validation against the cluster registry

The cluster MLflow registry is reachable from the host through a port-forward:

```bash
kubectl -n ml port-forward svc/mlflow 5001:5000

# In another shell: register a synthetic smoke model (does not touch fraud-detector)
PYTHONPATH=. python -m ml.src.pipeline.run \
  --tracking-uri http://localhost:5001 --test-mode \
  --model-name fraud-detector-smoke --alpha 0.02
```

Then apply the smoke overlay shown above and verify:

```bash
kubectl -n ml port-forward svc/ml-service 8000:8000

curl -s http://localhost:8000/health/ready
curl -s http://localhost:8000/api/v1/ml/model      # name/version/alpha 0.02/mode real
curl -s -X POST http://localhost:8000/predict -H 'Content-Type: application/json' -d @request.json
curl -s "http://localhost:8000/api/v1/ml/viz/pca?view=class"
```

`/api/v1/ml/model` must reflect the URI-derived name and version; `/predict` must return a conformal set; `/viz` must return points downloaded from the model version's run.

To prove the fail-safe, point `MODEL_URI` at a nonexistent version, restart, and confirm the new pod stays `Running 0/1` (503 on `/health/ready` and `/predict`) while the old Ready replicas keep serving. Restore the smoke URI afterwards.

---

## Integration Notes (P4 Handover & Observability)

- **`servicemonitor.yaml` Caveat:**  
  `servicemonitor.yaml` targets Prometheus Operator (`monitoring.coreos.com/v1`). It is intentionally excluded from `kustomization.yaml` until P4 deploys the Prometheus CRDs (`kube-prometheus-stack`). Once available, add `- servicemonitor.yaml` to `resources:` in `kustomization.yaml`.
- **GitOps & Argo CD:**  
  This folder is structured for direct inclusion into Argo CD application definitions under `deploy/overlays/` or cluster app sets.
