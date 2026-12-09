import test from 'node:test';
import assert from 'node:assert/strict';
import { profile, phaseAt, stages } from '../scenarios/transaction-profile.mjs';

test('capacity holds each 10 rps step for two minutes including one-second ramp', () => {
  const p = profile({ PROFILE: 'capacity', STEPS: '3' });
  assert.deepEqual(p.map(x => x.rate), [10, 20, 30]);
  assert.ok(p.every(x => x.ramp + x.hold === 120));
  assert.equal(phaseAt(p, 120), 'capacity-20');
  assert.equal(stages(p).length, 6);
});
test('main scenario is calibrated and lasts 34 minutes', () => {
  const p = profile({ C_MIN: '100', C_MAX: '200' });
  assert.equal(p.reduce((sum, x) => sum + x.ramp + x.hold, 0), 34 * 60);
  assert.equal(p.find(x => x.phase === 'normal').rate, 50);
  assert.equal(p.find(x => x.phase === 'high').rate, 160);
  assert.equal(p.find(x => x.phase === 'overload').rate, 300);
});
test('unmeasured or unbounded profiles are rejected', () => {
  assert.throws(() => profile({}));
  assert.throws(() => profile({ C_MIN: '1', C_MAX: 'Infinity' }));
  assert.throws(() => profile({ C_MIN: 'NaN', C_MAX: '100' }));
  assert.throws(() => profile({ PROFILE: 'capacity', STEPS: '999' }));
  assert.throws(() => profile({ PROFILE: 'wrong', C_MIN: '1', C_MAX: '2' }));
});
