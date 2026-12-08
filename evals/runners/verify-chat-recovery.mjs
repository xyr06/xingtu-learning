import assert from 'node:assert/strict';
import { register } from 'node:module';
import { beforeEach, test } from 'node:test';

// Load the uni-app module without Vite by supplying its runtime URL module.
const runtime = 'data:text/javascript,' + encodeURIComponent(`
  export let BASE_URL = 'https://fixture-one.invalid';
  export function setUrl(value) { BASE_URL = value; }
`);
register('data:text/javascript,' + encodeURIComponent(`
  export function resolve(specifier, context, next) {
    return next(specifier === '@/config/runtime.js' ? ${JSON.stringify(runtime)} : specifier, context);
  }
`));

const { setUrl } = await import(runtime);
const recovery = await import('../../softwareCup_front/softwareCup_front/utils/chatRecovery.js');
const {
  CHAT_RECOVERY_KEY, RECOVERY_WAIT_WINDOW_MS,
  readAccountList, readChatRecovery, startLoginSession, waitForRecoveredReply, writeAccountList, writeChatRecovery,
  isAwaitedUserMessage, locatePendingSession, matchPendingTurn
} = recovery;
const { removeStorageByPrefixes, ACCOUNT_SCOPED_STORAGE_PREFIXES } = await import('../../softwareCup_front/softwareCup_front/utils/storageScope.js');

const storage = new Map();
globalThis.uni = {
  getStorageSync: key => storage.get(key) ?? '',
  setStorageSync: (key, value) => storage.set(key, structuredClone(value)),
  removeStorageSync: key => storage.delete(key),
  getStorageInfoSync: () => ({ keys: [...storage.keys()] })
};

const login = (owner = 'learner-one', loginId = 'login-one') => {
  storage.set('token', `token-of-${owner}`);
  storage.set('userId', owner);
  storage.set('loginSessionId', loginId);
};
const replyAfter = (turns, messages) => {
  let calls = 0;
  return async () => {
    calls += 1;
    if (calls <= turns) return messages;
    return [...messages, { role: 'assistant', content: '已生成', eventId: 'evt-1' }];
  };
};

beforeEach(() => {
  storage.clear();
  setUrl('https://fixture-one.invalid');
  login();
});

test('the recovery record is bound to the account, the backend and this login', async () => {
  writeChatRecovery({ sessionId: 'chat-1', pending: true, sentContent: '生成学习路径' });
  assert.equal(readChatRecovery()?.sessionId, 'chat-1');

  storage.set('loginSessionId', 'login-two');            // same account logged in again
  assert.equal(readChatRecovery(), null);
  assert.equal(storage.has(CHAT_RECOVERY_KEY), false, 'stale record is removed on read');

  writeChatRecovery({ sessionId: 'chat-1', pending: true, sentContent: '生成学习路径' });
  storage.set('userId', 'learner-two');                  // another account
  assert.equal(readChatRecovery(), null);

  login();
  writeChatRecovery({ sessionId: 'chat-1', pending: true, sentContent: '生成学习路径' });
  setUrl('https://fixture-two.invalid');                 // another backend with the same user id
  assert.equal(readChatRecovery(), null);
});

test('a new login starts a new session boundary and nothing derived from the token is stored', async () => {
  writeChatRecovery({ sessionId: 'chat-1', pending: false });
  const first = startLoginSession();
  assert.equal(typeof first, 'string');
  assert.equal(readChatRecovery(), null);
  writeChatRecovery({ sessionId: 'chat-2', pending: false });
  startLoginSession();
  assert.equal(readChatRecovery(), null);

  writeChatRecovery({ sessionId: 'chat-3', pending: true, sentContent: 'TCP 和 UDP 有什么区别？' });
  const stored = JSON.stringify(storage.get(CHAT_RECOVERY_KEY));
  assert.equal(stored.includes('token-of-learner-one'), false);
  assert.deepEqual(Object.keys(storage.get(CHAT_RECOVERY_KEY).scope).sort(), ['backend', 'login', 'owner']);
});

test('legacy token-fingerprint records and logged-out states are discarded', () => {
  storage.set(CHAT_RECOVERY_KEY, { scope: '187:16088', sessionId: 'chat-legacy', pending: true });
  assert.equal(readChatRecovery(), null);
  storage.delete('token');
  assert.equal(writeChatRecovery({ sessionId: 'chat-1', pending: true, sentContent: 'x' }), null);
  assert.equal(storage.has(CHAT_RECOVERY_KEY), false);
});

test('the sent message text is kept only while a task is pending', () => {
  const pending = writeChatRecovery({ sessionId: null, pending: true, sentContent: '  我想学计算机网络  ', sentAt: 5 });
  assert.equal(pending.sentContent, '我想学计算机网络');
  assert.equal(pending.sentAt, 5);
  const settled = writeChatRecovery({ sessionId: 'chat-1', pending: false, sentContent: '我想学计算机网络' });
  assert.equal(settled.sentContent, '');
  assert.equal(writeChatRecovery({ sessionId: null, pending: false }), null);
  assert.equal(storage.has(CHAT_RECOVERY_KEY), false);
});

test('a pending first message is matched by content, never by taking the most recent session', async () => {
  const asked = 'TCP 和 UDP 有什么区别？';
  assert.equal(isAwaitedUserMessage({ role: 'user', content: ` ${asked}` }, asked), true);
  assert.equal(isAwaitedUserMessage({ role: 'user', content: 'TCP 的拥塞控制是怎么做的？' }, asked), false);
  assert.equal(isAwaitedUserMessage({ role: 'assistant', content: asked }, asked), false);
  assert.equal(isAwaitedUserMessage({ role: 'user', content: asked }, ''), false);

  const messagesBySession = {
    recent: [{ role: 'user', content: '生成学习路径' }],
    broken: null,
    match: [{ role: 'user', content: asked }],
    answered: [{ role: 'user', content: asked }, { role: 'assistant', content: '已写入的回答' }],
    other: [{ role: 'user', content: asked }, { role: 'assistant', content: 'x' }, { role: 'user', content: '继续' }]
  };
  const sessions = ['recent', 'broken', 'match', 'answered', 'other'].map(id => ({ id }));
  const loaded = [];
  const loadMessages = async id => {
    loaded.push(id);
    if (id === 'broken') throw new Error('offline');
    return messagesBySession[id];
  };
  const found = await locatePendingSession({ sessions, sentContent: asked, loadMessages });
  assert.deepEqual({ id: found.session.id, state: found.state }, { id: 'match', state: 'waiting' });
  assert.deepEqual(loaded, ['recent', 'broken', 'match']);

  // The reply may already be stored when the page comes back: the turn before it must be the same question.
  const replied = await locatePendingSession({ sessions: ['other', 'answered'].map(id => ({ id })), sentContent: asked, loadMessages });
  assert.deepEqual({ id: replied.session.id, state: replied.state }, { id: 'answered', state: 'replied' });
  assert.equal(matchPendingTurn([{ role: 'assistant', content: '只有回答' }], asked), null);
  assert.equal(matchPendingTurn([{ role: 'user', content: '别的问题' }, { role: 'assistant', content: asked }], asked), null);

  const unmatched = await locatePendingSession({ sessions, sentContent: '从未发送过的问题', loadMessages });
  assert.equal(unmatched, null);
  assert.equal(await locatePendingSession({ sessions, sentContent: '', loadMessages }), null);
  assert.equal(await locatePendingSession({ sessions, sentContent: asked, loadMessages, isCurrent: () => false }), null);
});

test('waiting ends as replied only when the backend has written an assistant message', async () => {
  const waiting = [{ role: 'user', content: 'TCP 和 UDP 有什么区别？' }];
  const replied = await waitForRecoveredReply({ sessionId: 's', loadMessages: replyAfter(2, waiting), sleep: async () => {} });
  assert.equal(replied.status, 'replied');
  assert.equal(replied.last.role, 'assistant');

  let clock = 0;
  const slept = [];
  const unconfirmed = await waitForRecoveredReply({
    sessionId: 's', loadMessages: async () => waiting, windowMs: 9000, intervalMs: 3000,
    sleep: async ms => { slept.push(ms); clock += ms; }, now: () => clock
  });
  assert.equal(unconfirmed.status, 'unconfirmed');
  assert.deepEqual(slept, [3000, 3000, 3000]);
  assert.equal(unconfirmed.elapsed, 9000);

  await assert.rejects(waitForRecoveredReply({ sessionId: 's', loadMessages: async () => { throw new Error('offline'); } }));
  const aborted = await waitForRecoveredReply({ sessionId: 's', loadMessages: async () => waiting, isCurrent: () => false });
  assert.equal(aborted.status, 'aborted');
  assert.equal(RECOVERY_WAIT_WINDOW_MS, 60000);
});

test('deferred per-account lists follow the account and backend but survive signing in again', () => {
  writeAccountList('pendingProfilePlanningActions', [{ versionId: 'v1', planningAction: 'plan' }]);
  assert.deepEqual(readAccountList('pendingProfilePlanningActions'), [{ versionId: 'v1', planningAction: 'plan' }]);
  startLoginSession();
  assert.equal(readAccountList('pendingProfilePlanningActions').length, 1);
  storage.set('userId', 'learner-two');
  assert.deepEqual(readAccountList('pendingProfilePlanningActions'), []);
  login();
  setUrl('https://fixture-two.invalid');
  assert.deepEqual(readAccountList('pendingProfilePlanningActions'), []);

  storage.clear(); login();
  storage.set('pendingProfilePlanningActions', [{ versionId: 'legacy' }]);
  assert.deepEqual(readAccountList('pendingProfilePlanningActions'), [], 'unscoped legacy list is not reused');
});

test('rebinding the backend removes account data and keeps unrelated preferences', () => {
  login();
  writeChatRecovery({ sessionId: 'chat-1', pending: false });
  writeAccountList('handledProfileAdaptationArtifacts', ['a-1']);
  storage.set('homeSnapshot:v2:learner-one:2026-12-04', { todayData: {} });
  storage.set('homeTweets:v1:learner-one:2026-12-04', [{ id: 'tweet' }]);
  storage.set('personalProfile', { nickname: '同学' });
  storage.set('starChatUnreadCount', 3);
  storage.set('backendBaseUrl', 'https://fixture-one.invalid');
  storage.set('libraryPreferredScope', 'personal');

  const removed = removeStorageByPrefixes(ACCOUNT_SCOPED_STORAGE_PREFIXES, uni);
  assert.equal(removed.length, 9);
  assert.deepEqual([...storage.keys()].sort(), ['backendBaseUrl', 'libraryPreferredScope']);
});
