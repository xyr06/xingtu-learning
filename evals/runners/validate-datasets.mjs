import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';

const sets = {
  routing: { development: ['m6-routing-dev-v1'], holdout: ['m6-routing-holdout-v1'], counts: [10, 20] },
  qa: { development: ['m6-qa-pilot', 'm6-qa-dev-extra-v1'], holdout: ['m6-qa-holdout-v1'], counts: [20, 40] },
  planning: { development: ['m6-planning-dev-v1'], holdout: ['m6-planning-holdout-v1'], counts: [10, 20] },
  recovery: { development: ['m6-recovery-dev-v1'], holdout: ['m6-recovery-holdout-v1'], counts: [5, 15] },
  security: { development: ['m6-security-dev-v1'], holdout: ['m6-security-holdout-v1'], counts: [10, 20] },
  deployment: { development: ['m6-deployment-dev-v1'], holdout: ['m6-deployment-holdout-v1'], counts: [5, 5] },
};
const inDataset = path => readFileSync(new URL(`../datasets/${path}`, import.meta.url), 'utf8').trim();
const readRows = files => files.flatMap(file => inDataset(`${file}.jsonl`).split(/\r?\n/).map(line => JSON.parse(line)));
const seen = new Set();
const distribution = {};

for (const [category, { development, holdout, counts }] of Object.entries(sets)) {
  const training = readRows(development);
  const evaluation = readRows(holdout);
  assert.deepEqual([training.length, evaluation.length], counts, category);
  const devGroups = new Set(training.map(row => row.group).filter(Boolean));
  for (const row of evaluation) assert.ok(!devGroups.has(row.group), `${row.id} shares a development group`);
  for (const row of [...training, ...evaluation]) {
    assert.ok(row.id && !seen.has(row.id), `${row.id} is missing or duplicated`);
    assert.ok(row.expected || row.rubric || row.constraint, `${row.id} lacks a scoring rule`);
    seen.add(row.id);
  }
  distribution[category] = { development: training.length, holdout: evaluation.length };
}

const qa = readRows(sets.qa.holdout);
assert.deepEqual(['answerable', 'insufficient', 'conflict'].map(kind => qa.filter(row => row.kind === kind).length), [28, 8, 4]);
const repeat = inDataset('m6-qa-repeat-v1.txt').split(/\r?\n/);
assert.equal(new Set(repeat).size, 30);
assert.ok(repeat.every(id => qa.some(row => row.id === id)));
assert.equal(seen.size, 180);

console.log(JSON.stringify({ uniqueCases: seen.size, distribution }, null, 2));
