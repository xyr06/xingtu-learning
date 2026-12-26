// F1b 联调：node scripts/check-profile-dialogue.mjs
// 按前端同样的请求约定，对真实后端跑会计样例（逐句输入、一句说齐），记录每轮追问、草稿字段、确认保存与回显。
// 需要：F1B_TOKEN（本地测试账号登录后返回的 token）。可选：F1B_BASE（默认 http://127.0.0.1:19280）。
// 只打印画像字段和提问，不输出 token。
const BASE = process.env.F1B_BASE || 'http://127.0.0.1:19280';
const TOKEN = process.env.F1B_TOKEN || '';
if (!TOKEN) { console.error('缺少 F1B_TOKEN'); process.exit(2); }

const DRAFT_FIELDS = ['courseName', 'learningGoal', 'foundationLevel', 'startDate', 'deadline', 'examDate', 'dailyMinutes',
	'weekendMinutes', 'weekdaysOnly', 'availableTime', 'firstLearningDate', 'lastLearningDate', 'learningDays', 'totalBudgetMinutes'];

const call = async (path, options = {}) => {
	const response = await fetch(`${BASE}${path}`, {
		...options,
		headers: { 'Content-Type': 'application/json', Token: TOKEN, ...(options.headers || {}) }
	});
	const text = await response.text();
	let body;
	try { body = JSON.parse(text); } catch { body = { raw: text.slice(0, 300) }; }
	return { status: response.status, body };
};

const pick = (object, keys) => Object.fromEntries(keys.filter(key => object && object[key] !== undefined && object[key] !== null).map(key => [key, object[key]]));

const run = async (name, opening, startOperation = true) => {
	console.log(`\n=== ${name} ===`);
	let sessionId = null;
	const answers = { courseId: '会计学', goal: '为了备战期末考试，并顺利通过', foundation: '我目前什么都没学，刚开始接触这门课' };
	const time = '期末12.30日考，接下来的每个工作日可以学习2小时';
	let sentTime = opening.includes('工作日');
	let artifact = null;
	let contextOfDraft = null;
	const turns = [];
	for (let step = 0; step < 12 && !artifact; step += 1) {
		let payload;
		if (step === 0) payload = startOperation
			? { content: opening, mode: 'profile_build', startOperation: true }
			: { content: opening, mode: 'auto', startOperation: false };
		else {
			const last = turns[turns.length - 1];
			const field = last.context?.field || '';
			const eventId = last.eventId;
			if (!eventId) { console.log('没有待答问题，也没有草稿，停止。'); break; }
			const picker = field === 'weekendMinutes' ? { content: '周末每天 0 分钟', planningInput: { weekendMinutes: 0 } }
				: field === 'dailyMinutes' ? { content: '每天 120 分钟', planningInput: { dailyMinutes: 120 } } : null;
			if (['deadline', 'dailyMinutes', 'weekendMinutes'].includes(field) && !sentTime) {
				payload = { sessionId, eventId, content: time };
				sentTime = true;
			} else if (picker) {
				// 与 ProfileAnswerPicker 确认时提交的内容一致。
				payload = { sessionId, eventId, ...picker };
			} else if (field === 'materials') {
				// 与 starchat.vue 的 submitProfileMaterials 在未选文件时提交的内容一致。
				payload = { sessionId, eventId, content: '暂时不关联资料，先根据我的描述继续。', profileMaterialIds: [] };
			} else {
				payload = { sessionId, eventId, content: answers[field] ?? '暂时不关联资料，先根据我的描述继续。' };
			}
		}
		const result = await call('/chat/send', { method: 'POST', body: JSON.stringify(payload) });
		const data = result.body?.data || {};
		sessionId = data.sessionId || sessionId;
		const context = data.pendingContext || null;
		const eventId = context?.eventId || (data.needReply ? data.eventId : null);
		turns.push({ sent: payload.content, planningInput: payload.planningInput || null, eventId, context });
		console.log(`[${step + 1}] 发送：${payload.content}${payload.planningInput ? ` ${JSON.stringify(payload.planningInput)}` : ''}`);
		console.log(`    HTTP ${result.status}，${result.body?.code ?? ''} ${result.body?.message || ''}`);
		if (data.needReply) console.log(`    追问（${context?.field || '无字段'}）：${String(data.question || '').slice(0, 90)}`);
		if (data.needReply && !data.question) console.log(`    注意：needReply 但 question 为空，消息正文：${String(data.assistantMessage?.content || '').slice(0, 120)}`);
		if (process.env.F1B_DEBUG === '1') console.log(`    返回：${JSON.stringify(data).slice(0, 1500)}`);
		if (data.assistantMessage?.artifact) { artifact = data.assistantMessage.artifact; contextOfDraft = context; }
		else if (!data.needReply) console.log(`    回复：${String(data.assistantMessage?.content || '').slice(0, 120)}`);
	}
	if (!artifact) { console.log('未得到画像草稿。'); return; }

	if (process.env.F1B_REVIEW === '1' && (contextOfDraft?.eventId || artifact?.artifactId)) {
		// 草稿出现后走与 starchat.vue「修改或补充（可选）」一致的契约，把周末改成明确不学习。
		const reviewPayload = contextOfDraft?.eventId
			? { sessionId, eventId: contextOfDraft.eventId, content: '周末不学习' }
			: { sessionId, mode: 'profile_update', sourceArtifactId: artifact.artifactId, content: '周末不学习' };
		const revised = await call('/chat/send', { method: 'POST', body: JSON.stringify(reviewPayload) });
		const next = revised.body?.data || {};
		console.log(`修改：发送「周末不学习」，HTTP ${revised.status}，${revised.body?.code} ${revised.body?.message || ''}`);
		if (next.assistantMessage?.artifact) { artifact = next.assistantMessage.artifact; contextOfDraft = next.pendingContext || null; }
		else console.log(`    未返回新草稿：${JSON.stringify(next).slice(0, 300)}`);
	}

	console.log('草稿字段：');
	console.log(JSON.stringify(pick(artifact.payload, DRAFT_FIELDS), null, 2));
	console.log(`前端回显：${describe(artifact.payload)}`);
	if (process.env.F1B_CONFIRM !== '1') { console.log('未确认草稿（设置 F1B_CONFIRM=1 可确认并回读）。'); return; }

	const imported = await call(`/chat/artifacts/${encodeURIComponent(artifact.artifactId)}/import`, { method: 'POST' });
	console.log(`确认：HTTP ${imported.status}，${imported.body?.code} ${imported.body?.message || ''}`);
	console.log(`返回：${JSON.stringify(pick(imported.body?.data, ['profileId', 'profileVersionId', 'pathId', 'taskId', 'bundleId']))}`);
	const profileId = imported.body?.data?.profileId || artifact.payload?.profileId;
	if (profileId) {
		const detail = await call(`/profile/detail?profileId=${encodeURIComponent(profileId)}`);
		const saved = pick(detail.body?.data, [...DRAFT_FIELDS, 'profileId']);
		console.log(`重新读取 /profile/detail：HTTP ${detail.status}`);
		console.log(JSON.stringify(saved, null, 2));
		console.log(`回显：${describe(saved)}`);
	}
};

const describe = profile => {
	const weekday = profile.dailyMinutes, weekend = profile.weekendMinutes;
	const time = weekend === 0 ? `工作日每天 ${weekday} 分钟，周末不学习`
		: weekend == null ? profile.weekdaysOnly === true ? `工作日每天 ${weekday} 分钟，周末未填（暂不安排）` : `每天 ${weekday} 分钟，周末待确认`
			: weekend === weekday ? `每天 ${weekday} 分钟` : `工作日每天 ${weekday} 分钟，周末每天 ${weekend} 分钟`;
	return `${time}；学习日 ${profile.learningDays ?? '未返回'}；总分钟 ${profile.totalBudgetMinutes ?? '未返回'}；考试日 ${profile.examDate ?? '未提供'}`;
};

// F1B_ONLY=A 或 B 时只跑其中一个场景；F1B_REVIEW=1 时在确认前先发「周末不学习」核对周末 0 的保存。
const only = process.env.F1B_ONLY || '';
if (!only || only === 'A') await run('逐句输入', '构建画像', true);
if (!only || only === 'B') await run('一句说齐', '构建画像：我想学会计学，目标是备战期末考试并顺利通过，目前零基础，刚开始接触这门课，期末12.30日考，接下来的每个工作日可以学习2小时。', false);
