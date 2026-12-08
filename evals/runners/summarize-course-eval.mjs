import { readFileSync } from 'node:fs';
import { createHash } from 'node:crypto';

const reportPath = process.argv[2];
if (!reportPath) throw new Error('Usage: node summarize-course-eval.mjs <raw-report.json> [completed-review.json]');
const raw = readFileSync(reportPath);
const report = JSON.parse(raw);
const { dataset, model, requests, stopped, inputUsdPerMillion, outputUsdPerMillion, observations } = report;
const refusals = new Set(['NO_EVIDENCE', 'INSUFFICIENT_EVIDENCE', 'CLAIM_VERIFICATION_FAILED', 'EVIDENCE_CONFLICT']);
const count = (rows, predicate) => rows.filter(predicate).length;
const sum = (rows, key) => rows.reduce((total, row) => total + row[key], 0);
const quantile = (sorted, fraction) => sorted[Math.ceil(sorted.length * fraction) - 1];
const relevantRefusal = ({ response }) => !response.answer.trim() && (!response.error || refusals.has(response.error));
const estimatedCost = (inputTokens, outputTokens) =>
  Number(((inputTokens * inputUsdPerMillion + outputTokens * outputUsdPerMillion) / 1e6).toFixed(6));

const observedVariants = [...new Set(observations.map(row => row.variant))];
const observedCases = [...new Set(observations.map(row => row.caseId))];
const variantsPlanned = report.variants ?? observedVariants;
const casesPlanned = report.caseIds ?? observedCases;
const plannedCases = report.plannedCases ?? casesPlanned.length;
const cells = new Set(observations.map(row => JSON.stringify([row.caseId, row.variant])));
if (cells.size !== observations.length || new Set(variantsPlanned).size !== variantsPlanned.length
    || new Set(casesPlanned).size !== casesPlanned.length) {
  throw new Error('A comparison must list each case and variant pair at most once');
}
if (observedCases.some(id => !casesPlanned.includes(id))
    || observedVariants.some(variant => !variantsPlanned.includes(variant))
    || (report.caseIds && casesPlanned.length !== plannedCases)) {
  throw new Error('Observations do not match the declared cases and variants');
}
const plannedRows = plannedCases * variantsPlanned.length;
const completeMatrix = !stopped && observations.length === plannedRows && observedCases.length === plannedCases;
if (!stopped && !completeMatrix) throw new Error('The report marks an incomplete comparison as finished');
const completedRequests = sum(observations, 'requests');
const completedInput = sum(observations, 'inputTokens');
const completedOutput = sum(observations, 'outputTokens');
const totalInput = report.observedInputTokens ?? completedInput;
const totalOutput = report.observedOutputTokens ?? completedOutput;
if (requests < completedRequests || totalInput < completedInput || totalOutput < completedOutput
    || (completeMatrix && (requests !== completedRequests || totalInput !== completedInput || totalOutput !== completedOutput))) {
  throw new Error('Response counts or token totals do not match the raw report');
}

const totals = {
  plannedRows,
  observedRows: observations.length,
  completeMatrix,
  inputTokens: totalInput,
  outputTokens: totalOutput,
  estimatedUsd: estimatedCost(totalInput, totalOutput),
  requestsInInterruptedCase: requests - completedRequests,
};

const variants = observedVariants.map(variant => {
  const rows = observations.filter(row => row.variant === variant);
  const answerable = rows.filter(row => row.kind === 'answerable');
  const insufficient = rows.filter(row => row.kind === 'insufficient');
  const conflicts = rows.filter(row => row.kind === 'conflict');
  const latencies = rows.map(row => row.elapsedMs).sort((left, right) => left - right);
  const inputTokens = sum(rows, 'inputTokens');
  const outputTokens = sum(rows, 'outputTokens');
  return {
    variant,
    cases: rows.length,
    published: count(rows, ({ response }) => response.answer.trim()),
    answerable: answerable.length,
    rubricTermHits: count(answerable, row => row.rubricTermsPresent),
    rubricTermAndCitationHits: count(answerable, row => row.rubricTermsPresent && row.expectedReference),
    insufficient: insufficient.length,
    insufficientRefusals: count(insufficient, relevantRefusal),
    conflicts: conflicts.length,
    conflictRefusals: count(conflicts, relevantRefusal),
    otherFailures: count(rows, ({ response }) => response.error && !refusals.has(response.error)),
    reasonCounts: Object.fromEntries([...new Set(rows.map(row => row.response.error).filter(Boolean))]
      .sort().map(reason => [reason, count(rows, row => row.response.error === reason)])),
    meanMs: Math.round(sum(rows, 'elapsedMs') / rows.length),
    p50Ms: quantile(latencies, 0.50),
    p95Ms: quantile(latencies, 0.95),
    requests: sum(rows, 'requests'),
    inputTokens,
    outputTokens,
    estimatedUsd: estimatedCost(inputTokens, outputTokens),
  };
});

const reviewPath = process.argv[3];
let declarationReview;
let caseReview;
if (reviewPath) {
  const input = JSON.parse(readFileSync(reviewPath, 'utf8'));
  const { labels, reportSha256, method, caseJudgments, variant } = input.independentReview ?? input;
  if (reportSha256 !== createHash('sha256').update(raw).digest('hex')) throw new Error('Review belongs to a different report');
  if (!method?.trim()) throw new Error('Review method is required');
  if (variant && !observedVariants.includes(variant)) throw new Error('Reviewed variant is missing from the report');
  if (!variant && observedVariants.length !== 1) throw new Error('A multi-variant review must designate a variant');
  const assessed = variant ? observations.filter(row => row.variant === variant) : observations;
  const published = assessed.filter(({ response }) => response.verified);
  if (published.length !== Object.keys(labels).length) throw new Error('Incomplete review coverage');
  const reviewed = published.flatMap(row => {
    const outcomes = labels[row.caseId];
    const declarations = row.response.answer.trim().split(/\n+/);
    if (outcomes?.length !== declarations.length || outcomes.some(value => !['supported', 'partial', 'unsupported'].includes(value))) {
      throw new Error(`Review labels do not match ${row.caseId}`);
    }
    return outcomes;
  });
  declarationReview = { method, declarations: reviewed.length, supported: count(reviewed, value => value === 'supported') };
  if (caseJudgments) {
    const ids = new Set(assessed.map(row => row.caseId));
    if (ids.size !== assessed.length || ids.size !== Object.keys(caseJudgments).length
        || [...ids].some(id => !['pass', 'fail'].includes(caseJudgments[id]))) {
      throw new Error('Case judgments must assess each observation in the selected variant');
    }
    caseReview = Object.fromEntries(['answerable', 'insufficient', 'conflict'].map(kind => {
      const rows = assessed.filter(row => row.kind === kind);
      return [kind, { cases: rows.length, passed: count(rows, row => caseJudgments[row.caseId] === 'pass') }];
    }));
  }
}

console.log(JSON.stringify({ dataset, model, requests, stopped, totals, variants, declarationReview, caseReview }, null, 2));
