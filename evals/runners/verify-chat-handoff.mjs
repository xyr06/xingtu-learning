import assert from 'node:assert/strict';
import { beforeEach, test } from 'node:test';
import {
  clearChatHandoffs, clearLegacyChatHandoffs, getChatHandoffSession, putChatHandoff, takeChatHandoff
} from '../../softwareCup_front/softwareCup_front/utils/chatHandoff.js';

const storage = new Map();
globalThis.uni = {
  getStorageSync: key => storage.get(key),
  removeStorageSync: key => storage.delete(key)
};

beforeEach(() => {
  storage.clear();
  clearChatHandoffs();
  storage.set('token', 'learner-one');
});

test('each page handoff stays in memory and is delivered once to the originating login', () => {
  const task = { mode: 'path_build', taskId: 'example-task' };
  const photo = { filePath: '/fixtures/example.jpg', sessionId: 'example-chat' };
  assert.equal(putChatHandoff('task', task), true);
  assert.equal(putChatHandoff('photo', photo), true);
  assert.deepEqual([...storage.keys()], ['token']);
  assert.deepEqual(takeChatHandoff('task'), task);
  assert.deepEqual(takeChatHandoff('photo'), photo);
  assert.equal(takeChatHandoff('task'), null);
  assert.equal(takeChatHandoff('photo'), null);
});

test('switching accounts invalidates pending handoffs and a crop that returns late', () => {
  const originalSession = getChatHandoffSession();
  assert.equal(putChatHandoff('task', { taskId: 'first-task' }), true);
  assert.equal(putChatHandoff('photo', { filePath: '/fixtures/first.jpg' }), true);
  storage.set('token', 'learner-two');

  assert.equal(takeChatHandoff('task'), null);
  assert.equal(takeChatHandoff('photo'), null);
  assert.equal(putChatHandoff('photo', { filePath: '/fixtures/late.jpg' }, originalSession), false);
  assert.equal(putChatHandoff('photo', { filePath: '/fixtures/second.jpg' }), true);
  assert.deepEqual(takeChatHandoff('photo'), { filePath: '/fixtures/second.jpg' });
});

test('handoffs require a login and can be discarded on rebinding the app session', () => {
  const originalSession = getChatHandoffSession();
  assert.equal(putChatHandoff('task', { taskId: 'before-login' }), true);
  clearChatHandoffs();
  assert.equal(takeChatHandoff('task'), null);
  storage.delete('token');
  assert.equal(putChatHandoff('task', { taskId: 'logged-out' }), false);
  assert.equal(putChatHandoff('photo', { filePath: '/fixtures/late.jpg' }, originalSession), false);
});

test('launch cleanup discards old shared-storage keys while preserving the login', () => {
  storage.set('pendingChatContext', { taskId: 'old-task' });
  storage.set('pendingPhotoQaResult', { answer: 'old-answer' });
  storage.set('pendingPhotoQaSubmission', { filePath: 'old-photo' });
  clearLegacyChatHandoffs();
  assert.deepEqual([...storage], [['token', 'learner-one']]);
});
