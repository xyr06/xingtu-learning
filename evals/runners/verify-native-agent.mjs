import assert from 'node:assert/strict';
import { randomInt, randomUUID } from 'node:crypto';
import { performance } from 'node:perf_hooks';

const base = (process.argv[2] ?? 'http://127.0.0.1:8090/api').replace(/\/$/, '');
const flags = process.argv.slice(3);
assert.ok(flags.length <= 1 && flags.every(flag => ['--model', '--unauthorized'].includes(flag)),
  'Use at most one of --model or --unauthorized after the API base URL.');
const expectModel = flags.includes('--model');
const unauthorized = flags.includes('--unauthorized');
const modelError = unauthorized ? 'MODEL_UNAUTHORIZED' : 'MODEL_NOT_CONFIGURED';
const latencySamples = 1;
const wait = ms => new Promise(resolve => setTimeout(resolve, ms));

async function request(path, { token, body, code = 200, status } = {}) {
  const response = await fetch(base + path, {
    method: body ? 'POST' : 'GET',
    headers: { ...(token && { Token: token }), ...(body && { 'Content-Type': 'application/json' }) },
    body: body && JSON.stringify(body),
    signal: AbortSignal.timeout(10_000),
  });
  if (status) assert.equal(response.status, status, path);
  assert.ok(response.ok, `${path} returned HTTP ${response.status}`);
  if (path === '/ready') return;
  const result = await response.json();
  assert.equal(result.code, code, `${path}: ${result.message ?? 'unexpected response'}`);
  return result.data;
}

async function user() {
  const credentials = { mobile: `139${randomInt(10_000_000, 99_999_999)}`, password: randomUUID() };
  await request('/user/register', { body: { ...credentials, confirmPassword: credentials.password } });
  return (await request('/user/login', { body: credentials })).token;
}

function shanghaiDate(offset) {
  const parts = new Intl.DateTimeFormat('en-CA', { timeZone: 'Asia/Shanghai', year: 'numeric', month: '2-digit', day: '2-digit' })
    .formatToParts(new Date());
  const part = type => Number(parts.find(item => item.type === type).value);
  return new Date(Date.UTC(part('year'), part('month') - 1, part('day') + offset)).toISOString().slice(0, 10);
}

await request('/ready', { status: 200 });
const token = await user();
const other = await user();
const capabilities = await request('/agent/capabilities', { token });
assert.ok(capabilities.modes.includes('learning_qa') && capabilities.modes.includes('feedback_adjustment'));
assert.equal(capabilities.engine, 'native');
if (unauthorized) assert.equal(capabilities.modelStatus, 'UNVERIFIED');
if (!expectModel && !unauthorized) assert.equal(capabilities.modelStatus, 'NOT_CONFIGURED');
const courses = await request('/chat/courses', { token });
const courseId = courses.find(course => course.courseName === '计算机网络')?.id;
assert.ok(courseId, 'original sample course missing');

if (!expectModel && !unauthorized) {
  await request('/agent/runs', {
    token, status: 200, code: 40911,
    body: { clientRequestId: randomUUID(), mode: 'profile', message: '建立学习画像' },
  });
  await request('/chat/send', {
    token, status: 200, code: 40911,
    body: { mode: 'learning_qa', courseKnowledgeId: courseId, content: 'TCP 三次握手的作用是什么？' },
  });
  console.log(JSON.stringify({ noKeyBehavior: 'verified', modelResult: modelError }));
  process.exit(0);
}

const getRun = id => request(`/agent/runs/${id}`, { token });
const create = body => request('/agent/runs', {
  token, status: 202, body: { clientRequestId: randomUUID(), message: '原创课程学习验证', ...body },
});

async function poll(id) {
  for (let attempt = 0; attempt < 80; attempt++) {
    const run = await getRun(id);
    if (!['QUEUED', 'RUNNING'].includes(run.status)) return run;
    await wait(250);
  }
  throw new Error('Run did not finish within the smoke test window');
}

const reply = (run, fields) => request(`/agent/runs/${run.runId}/input`, {
  token, body: { questionId: run.nextAction.questionId, expectedVersion: run.version, ...fields },
});

async function confirm(run) {
  assert.equal(run.status, 'WAITING_CONFIRMATION', run.error ?? run.status);
  const { draftId, draftVersion, baseVersion } = run.result.draft;
  const body = { draftId, draftVersion, baseVersion };
  const path = `/agent/runs/${run.runId}/confirm`;
  await request(path, { token: other, body, code: 404 });
  const accepted = await request(path, { token, body });
  assert.equal(accepted.status, 'SUCCEEDED');
  assert.deepEqual(await request(path, { token, body }), accepted);
  return accepted.result.committed;
}

const first = await create({ mode: 'auto', message: '请建立学习档案' });
assert.equal(first.status, 'WAITING_INPUT');
assert.deepEqual(first.nextAction.fields, ['courseId', 'goal']);
const second = await reply(first, { courseId, planning: { goal: '均衡复习教材', foundation: '了解分层' } });
const profileRequest = await reply(second, { planning: { deadline: shanghaiDate(4), dailyMinutes: 60 } });
const { taskId } = await confirm(await poll(profileRequest.runId));
assert.ok(taskId);
const pathRequest = await create({ mode: 'learning_path', targetTaskId: taskId, planning: { startDate: shanghaiDate(1) } });
const { pathId } = await confirm(await poll(pathRequest.runId));
assert.ok(pathId);
const dailyRequest = await create({ mode: 'daily_plan', targetTaskId: taskId });
const daily = await poll(dailyRequest.runId);
assert.equal(daily.result.draft.preview.dailyPlans.length, 4);
await confirm(daily);
const adjustmentRequest = await create({
  mode: 'feedback_adjustment', targetTaskId: taskId,
  planning: { dailyMinutes: 30, deadline: shanghaiDate(6), reviewMove: { from: shanghaiDate(2), to: shanghaiDate(6) } },
});
const adjustment = await poll(adjustmentRequest.runId);
const adjusted = adjustment.result.draft.preview;
assert.equal(adjusted.previousEndDate, shanghaiDate(4));
assert.equal(adjusted.endDate, shanghaiDate(6));
assert.equal(adjusted.changes.filter(change => change.kind === 'ADD').length, 2);
assert.ok(adjusted.changes.some(change => change.kind === 'MOVE' && change.targetDate === shanghaiDate(6)));
assert.ok(adjusted.dailyPlans.every(day => day.estimatedMinutes <= 30));
await confirm(adjustment);

async function firstStage(id, acceptedAt) {
  const response = await fetch(`${base}/agent/runs/${id}/events`, {
    headers: { Token: token, Accept: 'text/event-stream', 'Last-Event-ID': '1' }, signal: AbortSignal.timeout(10_000),
  });
  assert.ok(response.headers.get('content-type')?.startsWith('text/event-stream'));
  const reader = response.body.pipeThrough(new TextDecoderStream()).getReader();
  let buffer = '';
  try {
    while (true) {
      const { value, done } = await reader.read();
      if (done) break;
      buffer = (buffer + value).replace(/\r\n/g, '\n');
      let end;
      while ((end = buffer.indexOf('\n\n')) >= 0) {
        const event = buffer.slice(0, end);
        buffer = buffer.slice(end + 2);
        const lines = event.split('\n');
        const type = lines.find(line => line.startsWith('event:'))?.slice(6).trim();
        assert.notEqual(type, 'run.accepted', 'server replayed an acknowledged event');
        if (type === 'step.started') {
          const payload = JSON.parse(lines.filter(line => line.startsWith('data:'))
            .map(line => line.slice(5).trimStart()).join('\n'));
          assert.equal(payload.runId, id);
          assert.equal(payload.payload.stage, 'RETRIEVING');
          return Math.round(performance.now() - acceptedAt);
        }
      }
    }
  } finally {
    await reader.cancel();
  }
  throw new Error('SSE stream did not produce a stage event');
}

const stages = [];
for (let runIndex = 0; runIndex < latencySamples; runIndex++) {
  const qa = await create({ mode: 'learning_qa', courseId, message: 'TCP 超时重传如何恢复数据？' });
  stages.push(await firstStage(qa.runId, performance.now()));
  const result = await poll(qa.runId);
  if (expectModel) {
    assert.equal(result.status, 'SUCCEEDED');
    assert.ok(result.result?.trust?.passed && result.result?.citations?.length);
    assert.equal((await request('/agent/capabilities', { token })).modelStatus, 'VERIFIED');
  } else {
    assert.equal(result.status, 'FAILED');
    assert.equal(result.error, modelError);
    assert.deepEqual(result.result.citations, []);
    assert.equal(result.result.trust.passed, false);
    assert.equal(result.result.trust.reason, modelError);
    if (unauthorized) {
      assert.equal((await request('/agent/capabilities', { token })).modelStatus, 'UNVERIFIED');
    }
  }
}
stages.sort((left, right) => left - right);
const p95 = stages[Math.ceil(stages.length * 0.95) - 1];
console.log(JSON.stringify({
  planningStages: 4, firstStageP95Ms: p95, firstStageMs: stages, testedWithModel: expectModel,
  modelResult: expectModel ? 'VERIFIED' : modelError,
}));
