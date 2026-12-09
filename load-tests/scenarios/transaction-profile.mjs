// Pure workload construction, shared by k6 and Node tests.
export function profile(env) {
  const name = env.PROFILE || 'main';
  const minimum = Number(env.C_MIN), maximum = Number(env.C_MAX);
  if (name === 'capacity') {
    const steps = Number(env.STEPS || 10);
    if (!Number.isInteger(steps) || steps < 1 || steps > 50) throw new Error('STEPS must be 1..50');
    return Array.from({ length: steps }, (_, i) => ({
      phase: `capacity-${(i + 1) * 10}`, rate: (i + 1) * 10, ramp: 1, hold: 119,
    }));
  }
  if (!Number.isFinite(minimum) || !Number.isFinite(maximum) ||
      !(minimum > 0) || !(maximum >= minimum)) throw new Error('Measured C_MIN/C_MAX required');
  if (name === 'normal') return [{ phase: 'normal', rate: Math.ceil(minimum * .5), ramp: 1, hold: 599 }];
  if (name !== 'main') throw new Error('PROFILE must be capacity, normal or main');
  return [
    { phase: 'warmup', rate: Math.ceil(minimum * .5), ramp: 120, hold: 0 },
    { phase: 'normal', rate: Math.ceil(minimum * .5), ramp: 0, hold: 300 },
    { phase: 'ramp-high', rate: Math.ceil(maximum * .8), ramp: 120, hold: 0 },
    { phase: 'high', rate: Math.ceil(maximum * .8), ramp: 0, hold: 480 },
    { phase: 'ramp-overload', rate: Math.ceil(maximum * 1.5), ramp: 60, hold: 0 },
    { phase: 'overload', rate: Math.ceil(maximum * 1.5), ramp: 0, hold: 300 },
    { phase: 'ramp-recovery', rate: Math.ceil(minimum * .5), ramp: 60, hold: 0 },
    { phase: 'recovery', rate: Math.ceil(minimum * .5), ramp: 0, hold: 480 },
    { phase: 'cooldown', rate: 0, ramp: 120, hold: 0 },
  ];
}
export function phaseAt(schedule, elapsedSeconds) {
  let end = 0;
  for (const item of schedule) {
    end += item.ramp + item.hold;
    if (elapsedSeconds < end) return item.phase;
  }
  return 'finished';
}
export function stages(schedule) {
  return schedule.flatMap(p => [
    ...(p.ramp ? [{ target: p.rate, duration: `${p.ramp}s` }] : []),
    ...(p.hold ? [{ target: p.rate, duration: `${p.hold}s` }] : []),
  ]);
}
