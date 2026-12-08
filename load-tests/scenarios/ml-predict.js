// k6 scenario for ml-service POST /predict (internal endpoint, never routed).
//
// /predict is not exposed through the api-gateway (contracts/gateway-routes.md),
// so this scenario must run inside the cluster: a Job in the `ml` namespace or
// `kubectl run` with `grafana/k6`. Port-forwarding is fine for a smoke test but
// must not be used for the reported numbers.
//
// Usage:
//   k6 run -e SCENARIO=smoke  -e BASE_URL=http://ml-service.ml.svc.cluster.local:8000 ml-predict.js
//   k6 run -e SCENARIO=target -e PAYLOADS=/scripts/payloads.json ml-predict.js
//
// See README.md in this directory for the full procedure.

import http from "k6/http";
import { check } from "k6";
import { Trend } from "k6/metrics";
import { randomBytes } from "k6/crypto";
import { SharedArray } from "k6/data";
import { contractIssues, expectedValues, isAllowedSet } from "./checks.mjs";

const BASE_URL = (__ENV.BASE_URL || "http://ml-service.ml.svc.cluster.local:8000").replace(/\/+$/, "");
const PAYLOADS_PATH = __ENV.PAYLOADS || "/scripts/payloads.json";
const RESULTS_DIR = (__ENV.RESULTS_DIR || "").replace(/\/+$/, "");
const SCENARIO = __ENV.SCENARIO || "smoke";
const EXPECTED = expectedValues({
  alpha: __ENV.EXPECTED_ALPHA,
  modelName: __ENV.EXPECTED_MODEL,
  modelVersion: __ENV.EXPECTED_VERSION,
});

// 200+ sustained TPS is the platform target; one /predict per transaction.
// The strict 50 ms figure is the *model* p95, which /predict reports as
// inference_ms: it is recorded here as model_inference_ms and enforced as a
// threshold on every profile except smoke. http_req_duration also contains
// FastAPI, JSON framing and the network hop, so the two must not be conflated.
const PROFILES = {
  smoke: {
    executor: "per-vu-iterations",
    vus: 1,
    iterations: 10,
    maxDuration: "1m",
  },
  baseline: {
    executor: "constant-arrival-rate",
    rate: 50,
    timeUnit: "1s",
    duration: "2m",
    preAllocatedVUs: 10,
    maxVUs: 60,
  },
  target: {
    executor: "constant-arrival-rate",
    rate: 200,
    timeUnit: "1s",
    duration: "5m",
    // Pre-allocate enough VUs that the startup ramp cannot drop iterations;
    // at 200 rps a handful are used once the pods are warm.
    preAllocatedVUs: 100,
    maxVUs: 300,
  },
  stress: {
    executor: "ramping-arrival-rate",
    startRate: 50,
    timeUnit: "1s",
    stages: [
      { target: 200, duration: "1m" },
      { target: 400, duration: "2m" },
      { target: 400, duration: "2m" },
    ],
    preAllocatedVUs: 50,
    maxVUs: 400,
  },
  soak: {
    executor: "constant-arrival-rate",
    rate: 200,
    timeUnit: "1s",
    duration: "30m",
    preAllocatedVUs: 50,
    maxVUs: 300,
  },
};

function buildOptions(name) {
  if (!Object.prototype.hasOwnProperty.call(PROFILES, name)) {
    throw new Error(
      `SCENARIO inconnu: ${name} (attendu: ${Object.keys(PROFILES).join(", ")})`,
    );
  }
  const thresholds = {
    // Hard stop: the README promises an abort above 1 % of failed requests.
    http_req_failed: [
      { threshold: "rate<0.001" },
      { threshold: "rate<0.01", abortOnFail: true, delayAbortEval: "10s" },
    ],
    checks: ["rate>0.999"],
  };
  if (name !== "smoke") {
    thresholds[`http_req_duration{scenario:${name}}`] = ["p(95)<50", "p(99)<150"];
    // The 50 ms gate is about model-only latency, not the HTTP round trip.
    // /predict returns its own measurement, so the load test can enforce the
    // gate itself instead of depending on a Prometheus the cluster may not run.
    thresholds.model_inference_ms = ["p(95)<50"];
    // An arrival-rate executor that cannot spawn enough VUs silently reports
    // fewer requests than requested; that is a finding, not a valid run.
    thresholds.dropped_iterations = ["count==0"];
  }
  return {
    scenarios: { [name]: PROFILES[name] },
    thresholds,
    summaryTrendStats: ["avg", "min", "med", "p(90)", "p(95)", "p(99)", "max", "count"],
    tags: { suite: "ml-predict", profile: name },
  };
}

export const options = buildOptions(SCENARIO);

// Model-only latency, as measured and reported by the service. This is the
// number the 50 ms quality gate refers to; http_req_duration also carries
// connection setup and JSON framing.
const modelLatency = new Trend("model_inference_ms", true);

const payloads = new SharedArray("predict payloads", () => {
  const parsed = JSON.parse(open(PAYLOADS_PATH));
  if (!Array.isArray(parsed) || parsed.length === 0) {
    throw new Error(`PAYLOADS doit etre un tableau non vide: ${PAYLOADS_PATH}`);
  }
  return parsed;
});

function uuidv4() {
  const bytes = new Uint8Array(randomBytes(16));
  bytes[6] = (bytes[6] & 0x0f) | 0x40; // version 4
  bytes[8] = (bytes[8] & 0x3f) | 0x80; // variant 10xx
  const hex = Array.from(bytes, (b) => b.toString(16).padStart(2, "0"));
  return [
    hex.slice(0, 4).join(""),
    hex.slice(4, 6).join(""),
    hex.slice(6, 8).join(""),
    hex.slice(8, 10).join(""),
    hex.slice(10, 16).join(""),
  ].join("-");
}

export default function () {
  const payload = payloads[Math.floor(Math.random() * payloads.length)];
  const body = JSON.stringify(payload);
  const response = http.post(`${BASE_URL}/predict`, body, {
    headers: {
      "Content-Type": "application/json",
      // Pydantic validates this header as a UUID: a non-UUID value returns 422.
      "X-Correlation-Id": uuidv4(),
    },
    tags: { endpoint: "/predict" },
  });

  let parsed = null;
  try {
    parsed = response.json();
  } catch (_) {
    parsed = null;
  }
  const problems = contractIssues(parsed, EXPECTED);
  if (problems.length > 0) {
    console.warn(`/predict hors contrat: ${problems.join("; ")}`);
  }
  if (parsed !== null && typeof parsed.inference_ms === "number") {
    modelLatency.add(parsed.inference_ms);
  }

  check(response, {
    "status is 200": (r) => r.status === 200,
    "prediction_set is [], [0], [1] or [0,1]": () =>
      parsed !== null && isAllowedSet(parsed.prediction_set),
    "alpha is the expected alpha": () => parsed !== null && parsed.alpha === EXPECTED.alpha,
    "served by the expected real model": () =>
      parsed !== null &&
      parsed.model !== undefined &&
      parsed.model.name === EXPECTED.modelName &&
      String(parsed.model.version) === EXPECTED.modelVersion &&
      parsed.model.version !== "mock",
    "inference_ms is reported": () =>
      parsed !== null && typeof parsed.inference_ms === "number" && parsed.inference_ms >= 0,
  });
}

export function handleSummary(data) {
  const metrics = data.metrics;
  const p95 = metrics.http_req_duration?.values?.["p(95)"] ?? NaN;
  const p99 = metrics.http_req_duration?.values?.["p(99)"] ?? NaN;
  const failed = metrics.http_req_failed?.values?.rate ?? NaN;
  const checksRate = metrics.checks?.values?.rate ?? NaN;
  const count = metrics.http_reqs?.values?.count ?? 0;
  const rps = metrics.http_reqs?.values?.rate ?? 0;
  const checksPassed = metrics.checks?.values?.passes ?? 0;
  const checksFailed = metrics.checks?.values?.fails ?? 0;
  const modelP95 = metrics.model_inference_ms?.values?.["p(95)"] ?? NaN;
  const modelP99 = metrics.model_inference_ms?.values?.["p(99)"] ?? NaN;
  const fmt = (value) => (Number.isFinite(value) ? `${value.toFixed(2)} ms` : "n/a");

  const summary = [
    `profile            ${SCENARIO}`,
    `requests           ${count} (${rps.toFixed(1)}/s)`,
    `http_req_failed    ${(failed * 100).toFixed(3)} %`,
    `checks             ${(checksRate * 100).toFixed(3)} % (${checksPassed} ok / ${checksFailed} ko)`,
    `http p95           ${p95.toFixed(2)} ms`,
    `http p99           ${p99.toFixed(2)} ms`,
    `model p95          ${fmt(modelP95)}   (gate: < 50 ms, model-only)`,
    `model p99          ${fmt(modelP99)}`,
    "",
    "Cross-check from Prometheus when the ServiceMonitor is installed:",
    '  histogram_quantile(0.95, sum by (le) (rate(ml_inference_duration_seconds_bucket[1m])))',
  ].join("\n");

  const output = { stdout: `${summary}\n` };
  // A completed Job's pod cannot be `kubectl cp`-ed from, so the machine-readable
  // summary is also emitted on stdout, one line, prefixed for reliable grep.
  output.stdout += `K6_SUMMARY_JSON ${JSON.stringify(data)}\n`;
  if (RESULTS_DIR) {
    output[`${RESULTS_DIR}/summary.json`] = JSON.stringify(data, null, 2);
  }
  return output;
}
