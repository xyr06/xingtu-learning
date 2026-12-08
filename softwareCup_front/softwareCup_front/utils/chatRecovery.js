// 星图会话恢复状态。恢复记录绑定在明确的边界上：
//   账号（userId）+ 后端地址（BASE_URL）+ 本次登录（loginSessionId，登录时生成的随机标识）。
// 退出、换账号、重新登录或换后端后，边界变化，旧记录读取时即被丢弃。
//
// 这里不保存 token，也不保存由 token 推导出的任何值。loginSessionId 不是凭据，
// 仅用于区分“同一账号的同一次登录”。
import { BASE_URL } from '@/config/runtime.js';

export const LOGIN_SESSION_KEY = 'loginSessionId';
export const CHAT_RECOVERY_KEY = 'starchatRecovery';
export const RECOVERY_POLL_INTERVAL_MS = 3000;
// 页面重载后等待上次任务结果的上限。超过后不再等待，并明确提示“结果未确认”。
export const RECOVERY_WAIT_WINDOW_MS = 60000;
// 首条消息尚无 sessionId 时，最多核对最近多少个会话。
export const RECOVERY_CANDIDATE_LIMIT = 5;
const RECOVERY_CONTENT_LIMIT = 200;

const safeRead = (key) => {
	try {
		return uni.getStorageSync(key);
	} catch (error) {
		return '';
	}
};
const safeWrite = (key, value) => {
	try {
		uni.setStorageSync(key, value);
		return true;
	} catch (error) {
		return false;
	}
};
const safeRemove = (key) => {
	try {
		uni.removeStorageSync(key);
	} catch (error) {
		// 本地存储不可用时只是失去恢复能力，不影响对话本身。
	}
};

const normalizeBackend = (value) => String(value || '').trim().replace(/\/+$/, '');
const normalizeText = (value) => String(value ?? '').trim().slice(0, RECOVERY_CONTENT_LIMIT);

/** 当前登录账号 + 当前后端；未登录返回 null。 */
export function getAccountScope() {
	const token = safeRead('token');
	const owner = safeRead('userId');
	if (!token || !owner) return null;
	return { owner: String(owner), backend: normalizeBackend(BASE_URL) };
}

/** 账号 + 后端 + 本次登录。 */
export function getSessionScope() {
	const account = getAccountScope();
	if (!account) return null;
	return { ...account, login: String(safeRead(LOGIN_SESSION_KEY) || '') };
}

export function sameScope(left, right) {
	if (!left || !right) return false;
	return left.owner === right.owner && left.backend === right.backend && left.login === right.login;
}

const createLoginSessionId = () => {
	const random = typeof globalThis.crypto?.getRandomValues === 'function'
		? Array.from(globalThis.crypto.getRandomValues(new Uint32Array(2))).map(part => part.toString(16)).join('')
		: Math.random().toString(36).slice(2, 12);
	return `${Date.now().toString(36)}-${random}`;
};

/** 登录成功后调用：开始一次新的登录会话，此前保留的恢复状态随之失效。 */
export function startLoginSession() {
	const id = createLoginSessionId();
	safeWrite(LOGIN_SESSION_KEY, id);
	return id;
}

export function clearLoginSession() {
	safeRemove(LOGIN_SESSION_KEY);
}

// --- 会话恢复记录 ---

/**
 * 读取恢复记录。不属于当前边界的记录会被立即删除并返回 null。
 * 记录字段：sessionId、pending（是否有任务在处理）、sentContent（处理中那条用户消息，最多 200 字）、sentAt。
 */
export function readChatRecovery() {
	let record = null;
	try {
		record = uni.getStorageSync(CHAT_RECOVERY_KEY);
	} catch (error) {
		return null;
	}
	if (!record || typeof record !== 'object') return null;
	if (!sameScope(record.scope, getSessionScope())) {
		safeRemove(CHAT_RECOVERY_KEY);
		return null;
	}
	return record;
}

/** 写入恢复记录；没有会话也没有处理中任务时删除记录。未登录时不保存。 */
export function writeChatRecovery({ sessionId = null, pending = false, sentContent = '', sentAt = 0, runId = '', returnSessionId = '' } = {}) {
	const scope = getSessionScope();
	if (!scope || (!sessionId && !pending && !returnSessionId)) {
		safeRemove(CHAT_RECOVERY_KEY);
		return null;
	}
	const record = {
		version: 2,
		scope,
		savedAt: Date.now(),
		sessionId: sessionId ? String(sessionId) : null,
		pending: pending === true,
		sentContent: pending ? normalizeText(sentContent) : '',
		sentAt: pending ? (Number(sentAt) || Date.now()) : 0,
		...(pending && runId ? { runId } : {}),
		...(returnSessionId ? { returnSessionId } : {})
	};
	if (!safeWrite(CHAT_RECOVERY_KEY, record)) return null;
	return record;
}

export function clearChatRecovery() {
	safeRemove(CHAT_RECOVERY_KEY);
}

// --- 纯判断逻辑（可在 Node 中直接回归） ---

export const lastMessageOf = (messages) => (Array.isArray(messages) && messages.length ? messages[messages.length - 1] : null);

const sameText = (left, right) => Boolean(right) && normalizeText(left) === normalizeText(right);

/**
 * 会话的最后一步是否就是那条“已发出”的用户消息。
 * @returns {'waiting'|'replied'|null} waiting：还没有回复；replied：回复已写入；null：不是这个会话
 */
export function matchPendingTurn(messages, sentContent) {
	if (!normalizeText(sentContent) || !Array.isArray(messages)) return null;
	const last = lastMessageOf(messages);
	if (last?.role === 'user') return sameText(last.content, sentContent) ? 'waiting' : null;
	if (last?.role === 'assistant' && messages.length >= 2) {
		const question = messages[messages.length - 2];
		return question?.role === 'user' && sameText(question.content, sentContent) ? 'replied' : null;
	}
	return null;
}

/** 消息是否就是那条“已发出、尚未得到回复”的用户消息。 */
export const isAwaitedUserMessage = (message, sentContent) => Boolean(sentContent)
	&& message?.role === 'user'
	&& normalizeText(message.content) === normalizeText(sentContent);

/**
 * 首条消息发出时还没有 sessionId。重载后不能直接采用“最近一条会话”，
 * 而是逐个核对最近几个会话的最后一步：必须是内容完全一致的那条用户消息。
 * @returns {Promise<{session: object, messages: Array, state: 'waiting'|'replied'}|null>}
 */
export async function locatePendingSession({ sessions, sentContent, loadMessages, isCurrent = () => true, limit = RECOVERY_CANDIDATE_LIMIT }) {
	if (!normalizeText(sentContent)) return null;
	for (const session of (Array.isArray(sessions) ? sessions : []).slice(0, limit)) {
		if (!isCurrent()) return null;
		let messages = [];
		try {
			messages = await loadMessages(session.id);
		} catch (error) {
			// 单个会话读取失败就跳过，不猜测。
			continue;
		}
		const state = matchPendingTurn(messages, sentContent);
		if (state) return { session, messages, state };
	}
	return null;
}

const defaultSleep = (ms) => new Promise(resolve => setTimeout(resolve, ms));

/**
 * 轮询等待上次任务的回复落库。
 * @returns {Promise<{status: 'replied'|'unconfirmed'|'aborted', messages?: Array, last?: object, elapsed?: number}>}
 * 读取失败时抛出，由调用方按“恢复失败”处理，不能当作已完成。
 */
export async function waitForRecoveredReply({
	sessionId, loadMessages, isCurrent = () => true,
	intervalMs = RECOVERY_POLL_INTERVAL_MS, windowMs = RECOVERY_WAIT_WINDOW_MS,
	sleep = defaultSleep, now = Date.now
}) {
	const startedAt = now();
	let messages = [];
	for (;;) {
		if (!isCurrent()) return { status: 'aborted', messages };
		messages = await loadMessages(sessionId);
		if (!isCurrent()) return { status: 'aborted', messages };
		const last = lastMessageOf(messages);
		// 只有后端确实写入了回复消息才算“已有结果”。
		if (last?.role === 'assistant') return { status: 'replied', messages, last };
		const elapsed = now() - startedAt;
		if (elapsed >= windowMs) return { status: 'unconfirmed', messages, elapsed };
		await sleep(Math.min(intervalMs, windowMs - elapsed));
	}
}

// --- 与账号绑定的待办列表（如规划动作重试队列） ---
// 按账号 + 后端隔离；同一账号重新登录后仍保留，换账号或换后端即丢弃。

const accountScopeId = (scope) => JSON.stringify([scope.owner, scope.backend]);

export function readAccountList(key) {
	const scope = getAccountScope();
	let stored = null;
	try {
		stored = uni.getStorageSync(key);
	} catch (error) {
		return [];
	}
	if (!scope || !stored || stored.scope !== accountScopeId(scope) || !Array.isArray(stored.items)) return [];
	return stored.items;
}

export function writeAccountList(key, items) {
	const scope = getAccountScope();
	if (!scope) return false;
	return safeWrite(key, { scope: accountScopeId(scope), items: Array.isArray(items) ? items : [] });
}
