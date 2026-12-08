import assert from 'node:assert/strict';
import { createHash } from 'node:crypto';
import { readFileSync, writeFileSync } from 'node:fs';
import { basename } from 'node:path';

const [packetPath, reportPath] = process.argv.slice(2);
if (!packetPath || process.argv.length > 4) {
  throw new Error('Usage: node evals/runners/prepare-course-review.mjs <new-review-packet.json> [holdout-report.json]');
}
const read = name => readFileSync(new URL(name, import.meta.url));
const readText = name => read(name).toString('utf8').trim();
const hash = input => createHash('sha256').update(input).digest('hex');
const dataset = 'm6-qa-holdout-v1.jsonl';
const graphSnapshot = read('../../softwareCup_backend/multi-agent-backend/src/main/resources/demo/course-knowledge.json');
const graph = JSON.parse(graphSnapshot);
const datasetSnapshot = read(`../datasets/${dataset}`);
const samples = datasetSnapshot.toString('utf8').trim().split(/\r?\n/).map(line => JSON.parse(line));
const casesById = new Map(samples.map(sample => [sample.id, sample]));
const sourceById = new Map(graph.chapters.flatMap(chapter => chapter.knowledgePoints.map(point => [
  `knowledge-point:${point.knowledgePointId}`,
  { chapter: chapter.chapterTitle, title: point.name, summary: point.summary },
])));
const repeatIds = readText('../datasets/m6-qa-repeat-v1.txt').split(/\r?\n/);
const baselineName = 'm6-qa-holdout-v1';
const repeats = [1, 2, 3].map(run => `m6-qa-repeat-v1-${run}`);
const verifiedVariant = 'bm25_with_verifier';
assert.equal(casesById.size, 40);
assert.equal(new Set(repeatIds).size, 30);

function audit(name, expectedIds, externalReport) {
  const raw = externalReport ? readFileSync(externalReport) : read(`../reports/${name}.json`);
  const report = JSON.parse(raw);
  assert.equal(report.dataset, dataset, name);
  if (report.datasetSha256) assert.equal(report.datasetSha256, hash(datasetSnapshot), name);
  if (report.corpusSeedSha256) assert.equal(report.corpusSeedSha256, hash(graphSnapshot), name);
  if (!externalReport) assert.deepEqual(report.variants, [verifiedVariant], name);
  assert.equal(report.stopped, false, name);
  assert.equal(report.plannedCases, expectedIds.length, name);
  if (report.caseIds) assert.deepEqual([...report.caseIds].sort(), [...expectedIds].sort(), name);
  const verifiedRows = report.observations.filter(row => row.variant === verifiedVariant);
  assert.deepEqual(verifiedRows.map(row => row.caseId).sort(), [...expectedIds].sort(), name);
  const observations = verifiedRows.map(({ caseId, kind, response }) => {
    const sample = casesById.get(caseId);
    assert.equal(kind, sample?.kind, caseId);
    const evidence = response.sources.map((id, index) => {
      const publicPoint = sourceById.get(id);
      const fixtureIndex = sample.conflicts?.findIndex((_, fixture) => id === `${caseId}-${fixture}`) ?? -1;
      const point = publicPoint ?? (fixtureIndex >= 0 ? {
        chapter: '合成冲突资料',
        title: `练习要求 ${fixtureIndex + 1}`,
        summary: sample.conflicts[fixtureIndex],
        origin: 'evaluation_fixture'
      } : undefined);
      assert.ok(point?.summary, `${name}/${caseId} has an unknown source ${id}`);
      return { number: index + 1, sourceId: id, ...point };
    });
    assert.equal(new Set(response.sources).size, evidence.length, caseId);
    const answer = response.answer.trim();
    if (!response.verified) {
      assert.equal(answer, '', `${name}/${caseId} has an unverified published answer`);
      assert.equal(evidence.length, 0, caseId);
      return { caseId, question: sample.question, answer: response.displayedAnswer ?? '',
        expected: sample.rubric, claims: [], evidence };
    }
    assert.ok(answer && evidence.length && !response.error, caseId);
    const claims = answer.split(/\n+/).map(text => {
      const references = [...text.matchAll(/\[(\d+)\]/g)].map(match => Number(match[1]));
      assert.ok(references.length, `${name}/${caseId} has a claim without a citation`);
      assert.ok(references.every(number => number > 0 && number <= evidence.length), caseId);
      return { text, references };
    });
    return { caseId, question: sample.question, answer, expected: sample.rubric, claims, evidence };
  });
  return {
    name, reportSha256: hash(raw), observations,
    checkedCitations: observations.reduce((total, row) => total + row.evidence.length, 0),
  };
}

const baseline = audit(reportPath ? basename(reportPath) : baselineName, [...casesById.keys()], reportPath);
const audited = reportPath ? [baseline] : [baseline, ...repeats.map(name => audit(name, repeatIds))];
const labels = Object.fromEntries(baseline.observations.filter(row => row.claims.length)
  .map(row => [row.caseId, row.claims.map(() => null)]));
const caseJudgments = Object.fromEntries(samples.map(row => [row.id, null]));
const packet = {
  course: { name: graph.courseName, version: graph.courseVersion, sourceSha256: hash(graphSnapshot) },
  dataset: { name: dataset, sha256: hash(datasetSnapshot) },
  observations: baseline.observations,
  independentReview: { reportSha256: baseline.reportSha256, variant: verifiedVariant, method: '', labels, caseJudgments },
};
writeFileSync(packetPath, JSON.stringify(packet, null, 2) + '\n', { flag: 'wx' });

console.log(JSON.stringify(audited.map(({ name, reportSha256, observations, checkedCitations }) => ({
  name, reportSha256, cases: observations.length, checkedCitations,
})), null, 2));
