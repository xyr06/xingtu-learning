import assert from 'node:assert/strict';
import { spawn } from 'node:child_process';
import { randomUUID } from 'node:crypto';
import { once } from 'node:events';
import { createServer } from 'node:http';
import { join, resolve } from 'node:path';
import { setTimeout as pause } from 'node:timers/promises';

const [jarArgument] = process.argv.slice(2);
if (!jarArgument || !process.env.DEMO_DB_URL) {
  throw new Error('Pass the backend JAR and set DEMO_DB_URL to a dedicated test schema.');
}
const jar = resolve(jarArgument);
const java = process.env.JAVA_HOME ? join(process.env.JAVA_HOME, 'bin', 'java') : 'java';
const fixtureKey = 'synthetic-agent-engine-key';
const fixtureSecret = 'synthetic-agent-engine-secret';
const fixtureCalls = [];
const fixtureErrors = [];
const legacyQuestion = '请补充本次复习的学习目标。';
const legacyEvent = 'engine-fixture-profile-event';
const profile = {
  courseName: '计算机网络', learningGoal: '复习传输层', foundationLevel: '了解分层',
  availableTime: '每天 45 分钟', weakPoints: ['TCP'], errorPreference: [], resourcePreference: [],
};

function workflowResponse(value) {
  return { code: 0, choices: [{ finish_reason: 'stop', delta: { content: JSON.stringify(value) } }] };
}

const fixture = createServer(async (request, response) => {
  try {
    assert.equal(request.method, 'POST');
    assert.equal(request.headers.authorization, `Bearer ${fixtureKey}:${fixtureSecret}`);
    const chunks = [];
    for await (const chunk of request) chunks.push(chunk);
    const body = JSON.parse(Buffer.concat(chunks).toString('utf8'));
    fixtureCalls.push(request.url);
    const reply = request.url === '/resume'
      ? workflowResponse(profile)
      : request.url === '/profile'
        ? { code: 0, choices: [{ finish_reason: 'interrupt' }],
            event_data: { event_id: legacyEvent, need_reply: true, value: { content: legacyQuestion } } }
        : workflowResponse({ routeType: 'chat', chatReply: '旧版路由回执' });
    switch (request.url) {
      case '/router':
        assert.equal(body.flow_id, 'fixture-router');
        break;
      case '/profile':
        assert.equal(body.flow_id, 'fixture-profile');
        break;
      case '/resume':
        assert.equal(body.event_id, legacyEvent);
        assert.equal(body.event_type, 'resume');
        break;
      default:
        throw new Error('Unexpected fixture workflow path');
    }
    response.writeHead(200, { 'content-type': 'application/json' });
    response.end(JSON.stringify(reply));
  } catch (error) {
    fixtureErrors.push(error.message);
    response.writeHead(400, { 'content-type': 'application/json' });
    response.end(JSON.stringify({ code: 1, message: 'Fixture contract mismatch' }));
  }
});
fixture.listen(0, '127.0.0.1');
await once(fixture, 'listening');
const fixtureUrl = `http://127.0.0.1:${fixture.address().port}`;
const sharedEnv = {
  ...process.env,
  APP_ENV_IMPORTS: 'optional:file:./.env.engine-smoke-disabled[.properties]',
  DEMO_JWT_SECRET: randomUUID() + randomUUID(),
  XFYUN_AGENT_API_KEY: fixtureKey,
  XFYUN_AGENT_API_SECRET: fixtureSecret,
  XFYUN_ROUTER_FLOW_ID: 'fixture-router',
  XFYUN_PROFILE_BUILD_FLOW_ID: 'fixture-profile',
  DEEPSEEK_API_KEY: 'local-test-no-network',
  DEEPSEEK_BASE_URL: 'http://127.0.0.1:1',
  QWEN_LONG_API_KEY: '',
  QWEN_VL_API_KEY: '',
};

async function withBackend(engine, action) {
  const child = spawn(java, [
    '-jar', jar, '--agent.conversation.model-enabled=false', '--spring.profiles.active=demo', '--server.port=0', '--server.address=127.0.0.1',
    `--agent.router-url=${fixtureUrl}/router`,
    `--agent.profile-build-url=${fixtureUrl}/profile`,
    `--agent.profile-resume-url=${fixtureUrl}/resume`,
  ], { env: { ...sharedEnv, AGENT_ENGINE: engine }, windowsHide: true, stdio: ['ignore', 'pipe', 'pipe'] });
  let output = '';
  let failure;
  child.on('error', error => { failure = error; });
  for (const stream of [child.stdout, child.stderr]) {
    stream.setEncoding('utf8');
    stream.on('data', chunk => { output = (output + chunk).slice(-65536); });
  }
  try {
    const end = performance.now() + 60000;
    let base;
    while (performance.now() < end) {
      if (failure) throw failure;
      if (child.exitCode !== null) throw new Error(`Backend exited in ${engine} mode.\n${output}`);
      const match = output.match(/Tomcat started on port (\d+)/);
      if (match) {
        const candidate = `http://127.0.0.1:${match[1]}`;
        const ready = await fetch(candidate + '/ready', { signal: AbortSignal.timeout(1500) }).catch(() => null);
        if (ready?.ok) {
          base = candidate;
          break;
        }
      }
      await pause(250);
    }
    if (!base) throw new Error(`Backend did not become ready in ${engine} mode.\n${output}`);
    return await action(base);
  } finally {
    if (child.exitCode === null && child.pid) {
      const stopped = once(child, 'exit');
      child.kill();
      await stopped;
    }
  }
}

async function request(base, path, { token, body, code = 200, status } = {}) {
  const headers = { 'Content-Type': 'application/json' };
  if (token) headers.Token = token;
  const response = await fetch(base + path, {
    headers, method: body ? 'POST' : 'GET', body: body && JSON.stringify(body), signal: AbortSignal.timeout(18000),
  });
  if (status) assert.equal(response.status, status, path);
  if (token || path === '/user/login') expectPrivateResponse(response, path);
  const envelope = await response.json();
  assert.equal(envelope.code, code, `${path}: ${envelope.message}`);
  return envelope.data;
}

function expectPrivateResponse(response, path) {
  const directives = (response.headers.get('cache-control') || '').split(',').map(value => value.trim());
  assert.ok(directives.includes('private') && directives.includes('no-store'), `Missing private no-store: ${path}`);
  return directives;
}

async function registerUser(base, mobile, password) {
  await request(base, '/user/register', { body: { mobile, password, confirmPassword: password } });
  return (await request(base, '/user/login', { body: { mobile, password } })).token;
}

function planningDeadline() {
  const deadline = new Date(Date.now() + 4 * 86400000);
  return new Intl.DateTimeFormat('en-CA', { timeZone: 'Asia/Shanghai' }).format(deadline);
}

async function waitForDraft(base, token, runId) {
  for (let attempt = 0; attempt < 40; attempt++) {
    const run = await request(base, `/agent/runs/${runId}`, { token });
    if (run.status === 'WAITING_CONFIRMATION') return run.result.draft;
    assert.ok(['QUEUED', 'RUNNING'].includes(run.status), `Unexpected native status: ${run.status} ${run.error}`);
    await pause(250);
  }
  throw new Error('No native draft after switching to legacy');
}

try {
  const bootOrder = [];
  const nativeBody = { clientRequestId: randomUUID(), mode: 'profile', message: '建立学习档案' };
  const first = await withBackend('native', async base => {
    const mobile = String(13910000000 + Math.floor(Math.random() * 80000000));
    const password = randomUUID();
    const token = await registerUser(base, mobile, password);
    const otherToken = await registerUser(base, String(Number(mobile) + 100000000), randomUUID());
    const capabilities = await request(base, '/agent/capabilities', { token });
    assert.equal(capabilities.engine, 'native');
    assert.ok(capabilities.modes.includes('profile'));
    bootOrder.push(capabilities.engine);
    const courses = await request(base, '/chat/courses', { token });
    await request(base, '/profile/build', { token, body: { inputText: '建立学习档案' }, code: 40910 });
    assert.deepEqual(await request(base, '/chat/sessions', { token }), []);
    const nativeChat = await request(base, '/chat/send', { token, body: { content: '建立学习档案', mode: 'auto' } });
    assert.equal(nativeChat.needReply, true);
    assert.equal(nativeChat.mode, 'profile_build');
    const run = await request(base, '/agent/runs', { token, body: nativeBody, status: 202 });
    assert.equal(run.status, 'WAITING_INPUT');
    const timeline = `/agent/runs/${run.runId}/timeline`;
    assert.ok((await request(base, timeline, { token })).events.some(event => event.type === 'input.required'));
    await request(base, timeline, { token: otherToken, code: 404 });
    const denied = await fetch(base + timeline, { signal: AbortSignal.timeout(5000) });
    assert.equal(denied.status, 401);
    expectPrivateResponse(denied, timeline);
    const events = `/agent/runs/${run.runId}/events`;
    const stream = await fetch(base + events, {
      headers: { Token: token, Accept: 'text/event-stream', 'Last-Event-ID': '1' },
      signal: AbortSignal.timeout(10000),
    });
    assert.equal(stream.status, 200);
    assert.ok(expectPrivateResponse(stream, events).includes('no-transform'));
    assert.match(await stream.text(), /event:input\.required/);
    assert.deepEqual(fixtureCalls, []);
    return { token, otherToken, run, courseId: courses.find(course => course.courseName === '计算机网络').id };
  });
  const { token, otherToken, run, courseId } = first;
  const runUrl = `/agent/runs/${run.runId}`;

  const legacy = await withBackend('legacy', async base => {
    const capabilities = await request(base, '/agent/capabilities', { token });
    assert.equal(capabilities.engine, 'legacy');
    assert.deepEqual(capabilities.modes, []);
    bootOrder.push(capabilities.engine);
    const auth = { token };
    await request(base, '/agent/runs', { ...auth, body: { ...nativeBody, clientRequestId: randomUUID() }, code: 40910 });
    assert.deepEqual(await request(base, '/agent/runs', { ...auth, body: nativeBody, status: 202 }), run);
    const second = await request(base, runUrl + '/input', { ...auth, body: {
      questionId: run.nextAction.questionId, expectedVersion: run.version, courseId,
      planning: { goal: '复习传输层', foundation: '了解分层' },
    } });
    const input = { questionId: second.nextAction.questionId, expectedVersion: second.version,
      planning: { deadline: planningDeadline(), dailyMinutes: 60 } };
    await request(base, runUrl + '/input', { ...auth, body: input });
    const draft = await waitForDraft(base, token, run.runId);
    assert.equal(draft.mode, 'profile');
    const confirm = { draftId: draft.draftId, draftVersion: draft.draftVersion, baseVersion: draft.baseVersion };
    const completed = await request(base, runUrl + '/confirm', { ...auth, body: confirm });
    assert.equal(completed.status, 'SUCCEEDED');
    assert.ok(completed.result.committed.taskId);
    assert.deepEqual(await request(base, runUrl + '/confirm', { ...auth, body: confirm }), completed);
    const trace = await request(base, runUrl + '/timeline', auth);
    assert.equal(trace.events.filter(event => event.type === 'run.completed').length, 1);
    assert.equal(trace.modelCalls ?? 0, 0);
    assert.deepEqual(fixtureCalls, []);

    const routed = await request(base, '/chat/send', { ...auth, body: { content: '你好', mode: 'auto' } });
    assert.equal(routed.assistantMessage.content, '旧版路由回执');
    const start = { content: '构建画像', mode: 'profile_build', startOperation: true };
    const waiting = await request(base, '/chat/send', { ...auth, body: start });
    assert.equal(waiting.eventId, legacyEvent);
    assert.equal(waiting.needReply, true);
    const continuation = {
      sessionId: waiting.sessionId, eventId: waiting.eventId, mode: 'profile_build', content: '复习传输层',
    };
    const proposed = await request(base, '/chat/send', { ...auth, body: continuation });
    assert.equal(proposed.needReply, false);
    assert.equal(proposed.artifact.status, 'draft');
    assert.equal(proposed.artifact.type, 'profile');
    const returnWaiting = await request(base, '/chat/send', { ...auth, body: start });
    return { completed, continuation: { ...continuation, sessionId: returnWaiting.sessionId } };
  });

  await withBackend('native', async base => {
    const auth = { token };
    const capabilities = await request(base, '/agent/capabilities', auth);
    assert.equal(capabilities.engine, 'native');
    bootOrder.push(capabilities.engine);
    assert.deepEqual(await request(base, runUrl, auth), legacy.completed);
    const chat = `/chat/messages?sessionId=${legacy.continuation.sessionId}`;
    const before = await request(base, chat, auth);
    await request(base, chat, { token: otherToken, code: 404 });
    const stale = await request(base, '/chat/send', { ...auth, body: legacy.continuation });
    assert.match(stale.assistantMessage.content, /旧会话流程/);
    assert.equal(stale.needReply, false);
    assert.equal(stale.artifact, null);
    const after = await request(base, chat, auth);
    assert.deepEqual(after.slice(0, before.length), before);
    const newRun = await request(base, '/agent/runs', { ...auth, body: { ...nativeBody, clientRequestId: randomUUID() }, status: 202 });
    assert.notEqual(newRun.runId, run.runId);
  });
  assert.deepEqual(fixtureErrors, []);
  assert.deepEqual(fixtureCalls, ['/router', '/profile', '/resume', '/profile']);
  console.log(JSON.stringify({
    bootOrder, nativeWorkflowFixtureRequests: 0, legacyWorkflowFixtureRequests: fixtureCalls.length,
    nativeRunContinuedInLegacy: true, repeatConfirmationReturnedSameReceipt: true,
    legacyEventAcceptedInLegacy: true, legacyEventRejectedInNative: true,
    protectedResponsesProhibitCaching: true, timelineAndChatRejectOtherAccounts: true,
    resumedStreamProhibitsCachingAndTransformation: true,
  }, null, 2));
} finally {
  fixture.close();
}
