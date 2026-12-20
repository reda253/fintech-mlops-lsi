// Explicit inventory prevents silently losing tests after a rename or deletion.
import assert from 'node:assert/strict';
import { readdirSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { spawnSync } from 'node:child_process';

const directory = new URL('./tests/', import.meta.url);
const expected = ['checks.test.mjs', 'transaction-profile.test.mjs'];
const discovered = readdirSync(directory).filter(name => name.endsWith('.test.mjs')).sort();
assert.deepEqual(discovered, expected, 'Test inventory changed: review the expected file list');
for (const name of expected) {
  console.log(`Executing required test file: ${name}`);
  const result = spawnSync(process.execPath, ['--test', fileURLToPath(new URL(name, directory))],
                           { stdio: 'inherit' });
  if (result.error) throw result.error;
  if (result.status !== 0) process.exit(result.status ?? 1);
}
console.log(`Verified all ${expected.length} required test files executed successfully`);
