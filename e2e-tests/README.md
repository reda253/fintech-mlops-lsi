# e2e-tests/ — owner P1

Seven end-to-end checks that run after every deployment (§7.7), as an Argo CD PostSync Job. If one fails, the deployment is treated as failed and can be rolled back.

## Where the code is

The implementation is a Python script with no dependency. It lives with the deployment tooling, not in this folder:

| What | File |
|---|---|
| The 7 checks | [`deploy/bootstrap/postsync_e2e.py`](../deploy/bootstrap/postsync_e2e.py) |
| Unit tests | [`deploy/bootstrap/test_postsync_e2e.py`](../deploy/bootstrap/test_postsync_e2e.py) |
| Image build | [`deploy/bootstrap/postsync_image.py`](../deploy/bootstrap/postsync_image.py), [`deploy/images/validation/`](../deploy/images/validation/) |
| PostSync Job | [`deploy/gitops/validation/postsync.json`](../deploy/gitops/validation/postsync.json) |

## The 7 checks

| # | Name in the output | What must be true |
|---|---|---|
| 1 | `health` | Every URL of `E2E_HEALTH_URLS` answers `200` with a healthy status |
| 2 | `authentication` | ANALYSTE, ADMIN and SIMULATEUR can log in; `GET /api/v1/transactions` without a token is `401` |
| 3 | `transaction` | `POST /api/v1/transactions` returns `APPROUVEE`, `EN_REVUE` or `BLOQUEE`, with the expected model version |
| 4 | `model-version` | `/api/v1/ml/model` returns exactly `E2E_MODEL_VERSION` |
| 5 | `asynchronous-audit` | The `transaction.decided.*` event of check 3 is in the audit within 15 s |
| 6 | `human-review` | A transaction goes to `EN_REVUE`, the analyst approves it, its status becomes `APPROUVEE` |
| 7 | `network-boundary` | `POST /predict` is `404` |

Pods are cold right after a rollout, and the first card lookup can exceed its 500 ms timeout. transaction-service then answers `503` "retry with the same transNum", so the script retries it, up to 5 attempts. Any other error fails at once.

## Configuration

| Variable | Content |
|---|---|
| `E2E_BASE_URL` | Public entry point: the Ingress, or the frontend in Compose. Not the gateway: it answers `401` on `/predict`, so check 7 would fail |
| `E2E_HEALTH_URLS` | JSON array of health URLs |
| `E2E_MODEL_VERSION` | Version number being served, or `mock` with `MODEL_MODE=mock`. Aliases such as `champion` are refused |
| `E2E_FIXTURE` | Path of a JSON file with two transactions, `normal` and `review` |
| `E2E_CREDENTIALS` | Path of a JSON file with the `analyst`, `admin` and `simulator` accounts. Never commit it |

Fixture format. The card must belong to a customer in the database. `transNum` is added by the script.

```json
{
  "normal": {"cardNumber": "<known card>", "transDateTime": "2020-06-21T12:14:25", "amount": 100.0, "category": "grocery_pos", "merchant": "e2e", "merchLat": 34.01, "merchLong": -118.02},
  "review": {"cardNumber": "<known card>", "transDateTime": "2020-06-21T12:14:25", "amount": 300.0, "category": "grocery_pos", "merchant": "e2e", "merchLat": 34.01, "merchLong": -118.02}
}
```

`review` must always end in `EN_REVUE`. The mock does it for any amount from 200 to 500. With the real model, use a transaction known to be uncertain from the model evaluation.

Credentials format: `{"analyst": {"username": "…", "password": "…"}, "admin": {…}, "simulator": {…}}`. The local demo accounts are in [`services/auth-service/README.md`](../services/auth-service/README.md).

## Run it locally

Start the platform with [`docs/local-platform.md`](../docs/local-platform.md) (ml-service in mock mode), write the two JSON files outside Git, then from the repository root in Git Bash:

```bash
export E2E_BASE_URL=http://127.0.0.1:8087
export E2E_MODEL_VERSION=mock
export E2E_FIXTURE=/path/to/transactions.json
export E2E_CREDENTIALS=/path/to/accounts.json
export E2E_HEALTH_URLS='["http://127.0.0.1:8081/actuator/health/readiness","http://127.0.0.1:8089/actuator/health/readiness","http://127.0.0.1:8090/actuator/health/readiness","http://127.0.0.1:8084/actuator/health/readiness","http://127.0.0.1:8085/actuator/health/readiness","http://127.0.0.1:8086/actuator/health/readiness","http://127.0.0.1:8000/health/ready"]'
python -B deploy/bootstrap/postsync_e2e.py
```

Success prints `{"passed": [...]}` with the 7 names and exits `0`. A failure prints the name of the failed check and exits `1`. Each run logs in 3 times and the gateway allows 5 logins per minute, so wait a minute between runs.

Unit tests, without any service:

```bash
cd deploy/bootstrap && python -B -m unittest test_postsync_e2e test_postsync_image
```

After any change to the script, update the image tag in `postsync.json`: it is a hash of the image inputs. `python -B deploy/bootstrap/postsync_image.py` prints the new one.

## Status

- The 7 checks pass against the real services in Docker Compose with the mock model, also right after a restart.
- Not yet run on the cluster. The Job still needs a published image, its ConfigMaps and Secret (`p4-e2e-target`, `p4-e2e-fixture`, `p4-e2e-accounts`, `p4-e2e-trust`) and a `review` transaction for the real model.
