import http from 'k6/http';
import { check } from 'k6';
import { SharedArray } from 'k6/data';
import { randomBytes } from 'k6/crypto';
import exec from 'k6/execution';
import { Counter, Rate, Trend } from 'k6/metrics';
import { profile, phaseAt, stages } from './transaction-profile.mjs';

const base = __ENV.BASE_URL;
if (!base || !__ENV.PAYLOADS || !__ENV.RUN_ID) throw new Error('BASE_URL, PAYLOADS and unique RUN_ID required');
if (__ENV.RUN_ID.length > 24) throw new Error('RUN_ID must be at most 24 characters');
const payloads = new SharedArray('transactions', () => {
  const data = JSON.parse(open(__ENV.PAYLOADS));
  if (!Array.isArray(data) || !data.length) throw new Error('Nonempty payload array required');
  return data;
});
const schedule = profile(__ENV);
const durations = new Trend('transaction_duration_ms', true);
const errors = new Rate('transaction_errors');
const attempts = new Counter('transaction_attempts');
const accepted = new Counter('transaction_accepted');
const decisions = new Counter('transaction_decisions');
const thresholds = { dropped_iterations: ['count==0'] };
for (const step of schedule) {
  thresholds[`transaction_attempts{phase:${step.phase}}`] = ['count>0'];
  if (step.phase.startsWith('capacity-') || ['normal', 'recovery'].includes(step.phase)) {
    thresholds[`checks{phase:${step.phase}}`] = ['rate>0.99'];
    thresholds[`transaction_duration_ms{phase:${step.phase}}`] = ['p(95)<500'];
    thresholds[`transaction_errors{phase:${step.phase}}`] = ['rate<0.01'];
  } else if (step.phase === 'high') {
    thresholds[`checks{phase:${step.phase}}`] = ['rate>0.99'];
    thresholds[`transaction_duration_ms{phase:${step.phase}}`] = ['p(95)<2000'];
    thresholds[`transaction_errors{phase:${step.phase}}`] = ['rate<0.01'];
  }
}
export const options = {
  scenarios: { transactions: { executor: 'ramping-arrival-rate', startRate: 0, timeUnit: '1s',
    preAllocatedVUs: 20, maxVUs: 200, stages: stages(schedule) } },
  thresholds,
  summaryTrendStats: ['avg', 'med', 'p(95)', 'p(99)', 'max', 'count'],
};
function login() {
  const response = http.post(`${base}/api/v1/auth/login`, JSON.stringify({ username: __ENV.K6_USERNAME, password: __ENV.K6_PASSWORD }), { headers: { 'Content-Type': 'application/json' } });
  if (response.status !== 200 || !response.json('accessToken')) throw new Error('SIMULATEUR login failed');
  return { token: response.json('accessToken'), expires: Date.now() + (Number(response.json('expiresIn')) - 60) * 1000 };
}
export function setup() {
  return { ...login(), nonce: Array.from(new Uint8Array(randomBytes(8)), x => x.toString(16).padStart(2, '0')).join('') };
}
let credentials;
export default function (data) {
  if (!credentials) credentials = { token: data.token, expires: data.expires };
  if (!Number.isFinite(credentials.expires) || credentials.expires <= Date.now()) credentials = login();
  const i = exec.scenario.iterationInTest;
  const phase = phaseAt(schedule, exec.instance.currentTestRunDuration / 1000);
  const body = { ...payloads[i % payloads.length], transNum: `${__ENV.RUN_ID}-${data.nonce}-${i}` };
  const response = http.post(`${base}/api/v1/transactions`, JSON.stringify(body), {
    headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${credentials.token}` },
    timeout: '10s', tags: { phase, operation: 'transaction' },
  });
  durations.add(response.timings.duration, { phase });
  attempts.add(1, { phase });
  errors.add(response.status === 0 || response.status >= 500, { phase });
  let parsed;
  try { parsed = response.json(); } catch (_) { parsed = null; }
  const expected = `fraud-detector:${__ENV.EXPECTED_MODEL_VERSION || '1'}`;
  check(response, {
    'transaction accepted': r => [200, 201, 202].includes(r.status),
    'transaction identity and state': () => parsed && parsed.id && parsed.transNum === body.transNum
      && ['APPROUVEE', 'EN_REVUE', 'BLOQUEE', 'EN_ATTENTE'].includes(parsed.status),
    'no approval without expected model': () => !parsed || (parsed.status !== 'APPROUVEE'
      || (parsed.risk && parsed.risk.modelVersion === expected)),
  }, { phase });
  if (parsed && parsed.status) decisions.add(1, { phase, decision: parsed.status });
  if ([200, 201, 202].includes(response.status) && parsed && parsed.id) accepted.add(1, { phase });
}
export function handleSummary(data) {
  // Do not export environment variables, credentials or input payloads.
  const report = { metrics: data.metrics, state: data.state, root_group: data.root_group };
  return { 'summary.json': JSON.stringify(report), stdout: JSON.stringify(report) };
}
