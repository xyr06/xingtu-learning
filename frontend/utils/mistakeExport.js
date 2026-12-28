// 错题导出纯函数与契约校验工具（H5 / App / Node 单测共用）

export const MISTAKE_NOTE_CREATE_LIMIT = 3000;
export const MISTAKE_NOTE_PATCH_LIMIT = 16000;

export function sanitizeExportFileName(title, fallback = 'mistake-book') {
	const cleaned = String(title || '')
		.replace(/[\\/:*?"<>|\r\n]/g, '_')
		.replace(/\s+/g, ' ')
		.trim()
		.slice(0, 48);
	return cleaned || fallback;
}

export function formatExportChineseDate(dateString) {
	if (!dateString) return '未记录日期';
	const parts = String(dateString).split('-');
	if (parts.length !== 3) return String(dateString);
	const [year, month, day] = parts;
	return `${year}年${Number(month)}月${Number(day)}日`;
}

export function groupMistakesByDate(mistakes = []) {
	const groups = [];
	const list = Array.isArray(mistakes) ? mistakes : [];
	list.forEach((item) => {
		const dateKey = String(item?.date || '').trim();
		let group = groups.find(g => g.date === dateKey);
		if (!group) {
			group = {
				date: dateKey,
				displayDate: formatExportChineseDate(dateKey),
				items: []
			};
			groups.push(group);
		}
		group.items.push(item);
	});
	return groups;
}

export function normalizeImageList(images) {
	if (!Array.isArray(images)) return [];
	return images
		.map((img) => {
			if (typeof img === 'string') return img.trim();
			if (img && typeof img === 'object') return String(img.url || img.src || img.path || '').trim();
			return '';
		})
		.filter(Boolean);
}

/**
 * 构建完整、无截断的错题 Markdown 文本，包含标题、筛选条件、全局题号、顺序、答案、解析、易错点、图片引用与总数核对。
 */
export function buildMistakesMarkdownDocument({
	mistakes = [],
	filterProjectId = '',
	filterProjectTitle = '',
	date = '',
	exportedAt = ''
} = {}) {
	const list = Array.isArray(mistakes) ? mistakes : [];
	const groups = groupMistakesByDate(list);
	const title = filterProjectTitle
		? `${filterProjectTitle} · 错题整理`
		: (filterProjectId ? `项目 ${filterProjectId} · 错题整理` : '学习错题整理');

	const scopeParts = [];
	if (filterProjectId) {
		scopeParts.push(`项目：${filterProjectTitle || filterProjectId}`);
	} else {
		scopeParts.push('项目：全部项目');
	}
	scopeParts.push(date ? `日期：${formatExportChineseDate(date)}` : '日期：全部历史');

	const lines = [
		`# ${title}`,
		'',
		`- 筛选范围：${scopeParts.join(' ｜ ')}`,
		`- 错题总数：共 ${list.length} 题`
	];
	if (exportedAt) {
		lines.push(`- 导出时间：${exportedAt}`);
	}
	lines.push('');

	let globalIndex = 0;
	let totalImages = 0;
	groups.forEach((group) => {
		lines.push(`## ${group.displayDate}（${group.items.length} 题）`, '');
		group.items.forEach((item) => {
			globalIndex += 1;
			const kp = String(item?.knowledgePoint || '错题记录').trim();
			const timePart = [item?.date || '', item?.time || ''].filter(Boolean).join(' ').trim() || '未记录时间';
			const reviewCount = Math.max(0, Number(item?.reviewCount) || 0);
			const images = normalizeImageList(item?.images);
			totalImages += images.length;

			lines.push(`### 第 ${globalIndex} 题 · ${kp}`);
			lines.push(`- 记录时间：${timePart} · 已复盘 ${reviewCount} 次`);
			lines.push(`- 题目：${item?.question ? String(item.question) : '无'}`);
			lines.push(`- 答案：${item?.answer ? String(item.answer) : '暂无答案'}`);
			lines.push(`- 解析：${item?.analysis ? String(item.analysis) : '暂无解析'}`);
			lines.push(`- 易错点：${item?.errorPoint ? String(item.errorPoint) : '暂无'}`);
			if (images.length > 0) {
				lines.push(`- 附图（共 ${images.length} 张）：`);
				images.forEach((url, imgIdx) => {
					lines.push(`  - ![错题附图 ${globalIndex}-${imgIdx + 1}](${url})`);
				});
			} else {
				lines.push('- 附图：无');
			}
			lines.push('');
		});
	});

	if (list.length > 0) {
		lines.push('---');
		lines.push(`导出核对：共 ${list.length} 题（第 1 题至第 ${list.length} 题），含附图 ${totalImages} 张。`);
	}

	const markdown = `${lines.join('\n').trim()}\n`;
	return {
		title,
		markdown,
		totalCount: list.length,
		totalImages,
		charLength: markdown.length,
		groups
	};
}

/**
 * 校验二进制缓冲区是否为有效 PDF（非空且以 %PDF- 开头）
 */
export function isValidPdfBuffer(buf) {
	if (!buf) return false;
	let bytes = null;
	if (buf instanceof Uint8Array) {
		bytes = buf;
	} else if (buf instanceof ArrayBuffer) {
		bytes = new Uint8Array(buf);
	} else if (typeof Buffer !== 'undefined' && Buffer.isBuffer(buf)) {
		bytes = new Uint8Array(buf.buffer, buf.byteOffset, buf.byteLength);
	} else if (ArrayBuffer.isView(buf)) {
		bytes = new Uint8Array(buf.buffer, buf.byteOffset, buf.byteLength);
	}
	if (!bytes || bytes.length < 8) return false;
	return (
		bytes[0] === 0x25 // %
		&& bytes[1] === 0x50 // P
		&& bytes[2] === 0x44 // D
		&& bytes[3] === 0x46 // F
		&& bytes[4] === 0x2D // -
	);
}

/**
 * 判定在专用错题导出接口未就绪时，当前内容是否允许走临时笔记降级路径。
 * - <= 3000 字符：允许单步创建临时笔记（禁止 slice 截断）
 * - 3001..16000 字符：需先创建再严格 PATCH 全量内容，PATCH 任何失败都必须中止并清理临时笔记
 * - > 16000 字符：禁止创建临时笔记，直接提示超限并提供完整 Markdown 导出选项
 */
export function planLegacyNotePdfFallback(charLength) {
	const len = Number(charLength) || 0;
	if (len <= 0) {
		return { allowed: false, mode: 'empty', needsPatch: false, limit: MISTAKE_NOTE_PATCH_LIMIT };
	}
	if (len <= MISTAKE_NOTE_CREATE_LIMIT) {
		return { allowed: true, mode: 'direct_create', needsPatch: false, limit: MISTAKE_NOTE_CREATE_LIMIT };
	}
	if (len <= MISTAKE_NOTE_PATCH_LIMIT) {
		return { allowed: true, mode: 'create_and_patch', needsPatch: true, limit: MISTAKE_NOTE_PATCH_LIMIT };
	}
	return { allowed: false, mode: 'over_limit', needsPatch: false, limit: MISTAKE_NOTE_PATCH_LIMIT };
}
