# simulator/ — Owner P3 (@omar-aouichi)

Replays Sparkov transactions chronologically against the platform, generates unique `trans_num`
identifiers for idempotency, and dispatches delayed true labels (`is_fraud`) to simulate
chargebacks (**Decision D19**, §5.9).

---

## 1. Features

1. **Chronological Replay**: Reads a Sparkov CSV, sorts strictly by `trans_date_trans_time`, and
   preserves chronological order.
2. **Idempotency Support**: Each transaction carries a unique `trans_num` (`CreateTransactionRequest`
   contract) required for Traefik retry testing and idempotent processing in `transaction-service`.
3. **Live submission**: logs in through `POST /api/v1/auth/login` with a SIMULATEUR account, reuses
   the access token (refreshing it once on `401`), and posts each transaction to
   `POST /api/v1/transactions` through the gateway.
4. **Simulated Chargebacks**: schedules true ground truth labels and dispatches them after a
   configurable delay to `POST /api/v1/risk/feedback` (`{transNum, isFraud, reportedAt}`), draining
   pending labels before exiting. Once matched by `FeedbackMatchingJob` (D67), they populate the
   production metrics `risk_feedback_total{decision,truth}`,
   `risk_conformal_evaluated_total{truth}`, `risk_conformal_covered_total{truth}` and
   `risk_review_agreement_total{analyst_decision,truth}`.

Replaying traffic is **not** an evaluation. The dataset is **not committed** to the repository:
the default path `ml/data/raw/fraudTrain.csv` only resolves if you put a development file there
(or set `DATA_PATH`); otherwise always pass `--data-path /path/to/fraudTrain.csv`. Do not use the
frozen final test set (`fraudTest.csv`) for demo or load traffic — it belongs to the single D48
evaluation program.

---

## 2. Usage

### Local CLI (dry run, no HTTP call)

```bash
# From the repository root, in a virtual environment with simulator/requirements.txt installed.
# Pass the actual path to your development CSV (the dataset is not part of the repo):
python -m simulator.app.main --data-path /path/to/fraudTrain.csv --dry-run --limit 50
```

### Live mode (gateway required)

The gateway must be reachable and the SIMULATEUR account provisioned (D47):

```bash
python -m simulator.app.main \
  --data-path /path/to/fraudTrain.csv \
  --tps 5 --limit 20 --feedback-delay 30 --no-dry-run
```

For a quick demo, slice a few rows first:
`head -n 6 /path/to/fraudTrain.csv > /tmp/fraudTrain-5.csv`.

Each transaction is posted to `POST /api/v1/transactions`; accepted transactions (`200` duplicate,
`201` decided, `202` `EN_ATTENTE`) get a scheduled chargeback. After the last transaction the
simulator waits for the remaining delayed labels and posts them to
`POST /api/v1/risk/feedback`. Refused requests are logged, the run continues, and the process exits
non-zero at the end if any live request failed.

Docker image (`python -m app.main` in `/app`): pass `--no-dry-run` and the environment variables
below to go live.

### Options

| Flag | Default | Description |
|---|---|---|
| `--data-path` | `ml/data/raw/fraudTrain.csv` | Sparkov CSV file; the dataset is not committed, so pass your local path |
| `--tps` | `10.0` | Target transactions per second |
| `--feedback-delay` | `120.0` | Delay in seconds before sending the simulated chargeback |
| `--[no-]dry-run` | dry run enabled | `--no-dry-run` enables live HTTP submission |
| `--limit` | `None` | Optional limit on number of replayed transactions |

### Environment variables

| Variable | Default | Description |
|---|---|---|
| `GATEWAY_URL` | `http://localhost:8080` | api-gateway base URL |
| `AUTH_USERNAME` / `AUTH_PASSWORD` | `simulator` / `simulator` | SIMULATEUR account used for login |
| `DATA_PATH` | `ml/data/raw/fraudTrain.csv` | Default CSV path (overridden by `--data-path`) |
| `TPS` | `10.0` | Default pacing |
| `FEEDBACK_DELAY_SECONDS` | `120.0` | Default chargeback delay |
| `DRY_RUN` | `true` | Default mode (`--no-dry-run` overrides) |
| `LIMIT` | unset | Default transaction limit |

---

## 3. Testing

```bash
cd simulator && pytest -v
```

The tests cover chronological replay, payload mapping, the scheduler, authenticated live
submission, `401` token refresh, delayed feedback dispatch, failure accounting and dry-run
isolation (HTTP mocked with `httpx.MockTransport`). They run in `Python CI` (`python-ci.yml`).
