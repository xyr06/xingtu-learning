// 统一导航与跨 Tab 内存交接工具（复用 utils/studyDayNav.js 参数清洗，深链只携带不敏感 ID）

import { buildStudyDayUrl } from '@/utils/studyDayNav.js';
import { getQueryFlags, isDevPreviewEnabled } from '@/utils/dataSource.js';
import { onAccountScopeReset } from '@/utils/accountScope.js';

const clean = (v) => {
	if (v === null || v === undefined) return '';
	const s = String(v).trim();
	return s === 'undefined' || s === 'null' ? '' : s;
};

const currentUserId = () => {
	try {
		return clean(uni.getStorageSync('userId'));
	} catch (e) {
		return '';
	}
};

// 短时内存交接对象：绑定登录账号 + 一次性 nonce，避免跨账号串话
let memoryChatHandoff = null;
const usedNonces = new Set();

function makeNonce() {
	return `${Date.now().toString(36)}-${Math.random().toString(36).slice(2, 8)}`;
}

function buildQuery(params = {}) {
	const merged = { ...params };
	if (isDevPreviewEnabled()) {
		const flags = getQueryFlags();
		if (flags.ds && !merged.ds) merged.ds = flags.ds;
	} else {
		delete merged.ds;
	}
	const pairs = Object.entries(merged)
		.map(([k, v]) => [k, clean(v)])
		.filter(([, v]) => Boolean(v));
	return pairs.length ? `?${pairs.map(([k, v]) => `${k}=${encodeURIComponent(v)}`).join('&')}` : '';
}

export function openProject({ projectId, ds } = {}) {
	const url = `/pages/learn/project${buildQuery({ projectId, ds })}`;
	uni.navigateTo({ url });
}

export function openDay({ projectId, dayId, profileId, dailyPlanId, date, itemId, ds } = {}) {
	if (profileId || dailyPlanId) {
		const base = buildStudyDayUrl({ profileId, dailyPlanId, date, itemId });
		let url = base;
		if (isDevPreviewEnabled()) {
			const flags = getQueryFlags();
			const extraDs = ds || flags.ds;
			const sep = base.includes('?') ? '&' : '?';
			if (extraDs) url = `${base}${sep}ds=${encodeURIComponent(extraDs)}`;
		}
		uni.navigateTo({ url });
		return;
	}
	const url = `/pages/profile/study-day${buildQuery({ projectId, dayId, date, itemId, ds })}`;
	uni.navigateTo({ url });
}

export function openUnit({ projectId, dayId, unitId, blockId, ds } = {}) {
	const url = `/pages/learn/unit${buildQuery({ projectId, dayId, unitId, blockId, ds })}`;
	uni.navigateTo({ url });
}

export function openSource({ materialId, fileRev, page = 1, evidenceId, projectId, unitId, blockId, label, region, quote, version, ds } = {}) {
	const url = `/pages/learn/source${buildQuery({ materialId, fileRev, page, evidenceId, projectId, unitId, blockId, label, region, quote, version, ds })}`;
	uni.navigateTo({ url });
}

export function openReview({ projectId, draftId, kind = 'profile', ds } = {}) {
	const url = `/pages/learn/review${buildQuery({ projectId, draftId, kind, ds })}`;
	uni.navigateTo({ url });
}

export function openPath({ projectId, ds } = {}) {
	const url = `/pages/learn/path${buildQuery({ projectId, ds })}`;
	uni.navigateTo({ url });
}

export function openCalendar({ projectId, phaseId, date, ds } = {}) {
	const url = `/pages/learn/calendar${buildQuery({ projectId, phaseId, date, ds })}`;
	uni.navigateTo({ url });
}

export function openKnowledge({ projectId, filter, ds } = {}) {
	const url = `/pages/learn/knowledge${buildQuery({ projectId, filter, ds })}`;
	uni.navigateTo({ url });
}

export function openReport({ projectId, dayId, scope = 'day', ds } = {}) {
	const url = `/pages/learn/report${buildQuery({ projectId, dayId, scope, ds })}`;
	uni.navigateTo({ url });
}

/**
 * 切到星图 Tab 并传递一次性内存交接上下文（不写入敏感数据到 URL 或跨账号持久缓存）
 */
export function openChat(handoff = {}) {
	const nonce = makeNonce();
	memoryChatHandoff = {
		...handoff,
		nonce,
		ownerId: currentUserId(),
		createdAt: Date.now()
	};
	uni.switchTab({ url: '/pages/starchat/starchat' });
	return nonce;
}

/**
 * 消费一次性星图交接对象（校验账号归属与 5 分钟有效期）
 */
export function consumeChatHandoff() {
	const item = memoryChatHandoff;
	memoryChatHandoff = null;
	if (!item) return null;
	if (usedNonces.has(item.nonce)) return null;
	if (Date.now() - item.createdAt > 5 * 60 * 1000) return null;
	const uid = currentUserId();
	if (item.ownerId && uid && item.ownerId !== uid) return null;
	usedNonces.add(item.nonce);
	return item;
}

export function clearMemoryNavHandoffs() {
	memoryChatHandoff = null;
}

onAccountScopeReset(clearMemoryNavHandoffs);

/**
 * 统一返回：历史返回栈存在时返回上一页，否则回退到所属日 / 项目 / 学习中心
 */
export function goBackOr(fallback) {
	const pages = typeof getCurrentPages === 'function' ? getCurrentPages() : [];
	if (pages.length > 1) {
		uni.navigateBack({ fail: () => runFallback(fallback) });
		return;
	}
	runFallback(fallback);
}

function runFallback(fallback) {
	if (typeof fallback === 'function') {
		fallback();
		return;
	}
	uni.switchTab({
		url: '/pages/home/home',
		fail: () => uni.reLaunch({ url: '/pages/home/home' })
	});
}
