import assert from 'node:assert/strict';
import {
	MISTAKE_NOTE_CREATE_LIMIT,
	MISTAKE_NOTE_PATCH_LIMIT,
	buildMistakesMarkdownDocument,
	isValidPdfBuffer,
	planLegacyNotePdfFallback,
	sanitizeExportFileName
} from '../utils/mistakeExport.js';

function makeRows(count, analysisRepeat = 10) {
	return Array.from({ length: count }, (_, i) => ({
		id: `m-${i + 1}`,
		date: i % 2 === 0 ? '2026-12-27' : '2026-12-28',
		time: `10:${String(i % 60).padStart(2, '0')}`,
		knowledgePoint: `残差方向-${i + 1}`,
		question: `EX${String(i + 1).padStart(3, '0')} 先算实际值减预测值，再判断正负号。`,
		answer: `答案-${i + 1}：正值低估，负值高估。`,
		analysis: `解析-${i + 1}：` + '实际数值为二十，预测数值为十五。二十减十五等于五，所以判断为低估。'.repeat(analysisRepeat),
		errorPoint: `易错点-${i + 1}：不要颠倒减法顺序。`,
		reviewCount: i % 4,
		images: i % 5 === 0 ? [`https://example.local/img/${i + 1}-a.png`, { url: `https://example.local/img/${i + 1}-b.png` }] : []
	}));
}

let passed = 0;
function test(name, fn) {
	fn();
	passed += 1;
	console.log(`PASS: ${name}`);
}

test('0 items produces empty count with no question headings', () => {
	const doc = buildMistakesMarkdownDocument({
		mistakes: [],
		filterProjectId: 'proj-1',
		filterProjectTitle: '计量经济学',
		date: '2026-12-28'
	});
	assert.equal(doc.totalCount, 0);
	assert.equal(doc.totalImages, 0);
	assert.match(doc.markdown, /# 计量经济学 · 错题整理/);
	assert.match(doc.markdown, /错题总数：共 0 题/);
	assert.doesNotMatch(doc.markdown, /### 第 1 题/);
});

test('1 item includes title, filter, numbering, answer, analysis, errorPoint, images, and total', () => {
	const rows = makeRows(1, 1);
	const doc = buildMistakesMarkdownDocument({
		mistakes: rows,
		filterProjectId: 'proj-1',
		filterProjectTitle: '计量经济学',
		date: '2026-12-27',
		exportedAt: '2026-12-28 14:00'
	});
	assert.equal(doc.totalCount, 1);
	assert.equal(doc.totalImages, 2);
	assert.match(doc.markdown, /# 计量经济学 · 错题整理/);
	assert.match(doc.markdown, /项目：计量经济学 ｜ 日期：2026年12月27日/);
	assert.match(doc.markdown, /### 第 1 题 · 残差方向-1/);
	assert.match(doc.markdown, /EX001/);
	assert.match(doc.markdown, /答案-1/);
	assert.match(doc.markdown, /解析-1/);
	assert.match(doc.markdown, /易错点-1/);
	assert.match(doc.markdown, /附图（共 2 张）/);
	assert.match(doc.markdown, /!\[错题附图 1-1\]\(https:\/\/example\.local\/img\/1-a\.png\)/);
	assert.match(doc.markdown, /!\[错题附图 1-2\]\(https:\/\/example\.local\/img\/1-b\.png\)/);
	assert.match(doc.markdown, /导出核对：共 1 题（第 1 题至第 1 题），含附图 2 张。/);
});

for (const count of [42, 100]) {
	test(`${count} items preserve every question, sequential order, and total count without truncation`, () => {
		const rows = makeRows(count, 10);
		const doc = buildMistakesMarkdownDocument({ mistakes: rows });
		assert.equal(doc.totalCount, count);
		const headings = [...doc.markdown.matchAll(/^### 第 (\d+) 题/gm)].map(m => Number(m[1]));
		assert.equal(headings.length, count);
		assert.equal(headings[0], 1);
		assert.equal(headings[headings.length - 1], count);
		for (let i = 1; i <= count; i++) {
			assert.equal(headings[i - 1], i);
			assert.ok(doc.markdown.includes(`EX${String(i).padStart(3, '0')}`), `missing EX${i}`);
		}
		assert.match(doc.markdown, new RegExp(`导出核对：共 ${count} 题（第 1 题至第 ${count} 题）`));
		assert.ok(doc.charLength > MISTAKE_NOTE_PATCH_LIMIT);
	});
}

test('character boundary checks: 2900, 3000, 3001, 15800, 16000, 16001', () => {
	assert.equal(MISTAKE_NOTE_CREATE_LIMIT, 3000);
	assert.equal(MISTAKE_NOTE_PATCH_LIMIT, 16000);

	assert.deepEqual(planLegacyNotePdfFallback(0), { allowed: false, mode: 'empty', needsPatch: false, limit: 16000 });
	assert.deepEqual(planLegacyNotePdfFallback(2900), { allowed: true, mode: 'direct_create', needsPatch: false, limit: 3000 });
	assert.deepEqual(planLegacyNotePdfFallback(3000), { allowed: true, mode: 'direct_create', needsPatch: false, limit: 3000 });
	assert.deepEqual(planLegacyNotePdfFallback(3001), { allowed: true, mode: 'create_and_patch', needsPatch: true, limit: 16000 });
	assert.deepEqual(planLegacyNotePdfFallback(15800), { allowed: true, mode: 'create_and_patch', needsPatch: true, limit: 16000 });
	assert.deepEqual(planLegacyNotePdfFallback(16000), { allowed: true, mode: 'create_and_patch', needsPatch: true, limit: 16000 });
	assert.deepEqual(planLegacyNotePdfFallback(16001), { allowed: false, mode: 'over_limit', needsPatch: false, limit: 16000 });
});

test('PDF binary magic header validation rejects non-PDF or empty payloads', () => {
	const validPdf = new TextEncoder().encode('%PDF-1.4\n1 0 obj\n<<>>\nendobj\n');
	assert.equal(isValidPdfBuffer(validPdf), true);
	assert.equal(isValidPdfBuffer(validPdf.buffer), true);
	assert.equal(isValidPdfBuffer(new Uint8Array(0)), false);
	assert.equal(isValidPdfBuffer(new TextEncoder().encode('{"code":500,"message":"err"}')), false);
	assert.equal(isValidPdfBuffer(new TextEncoder().encode('<html>502 Bad Gateway</html>')), false);
	assert.equal(isValidPdfBuffer(new TextEncoder().encode('%PDF')), false);
});

test('sanitizeExportFileName strips illegal characters', () => {
	assert.equal(sanitizeExportFileName('计量/回归:错题*整理?'), '计量_回归_错题_整理_');
	assert.equal(sanitizeExportFileName('   ', 'fallback'), 'fallback');
});

console.log(`ALL ${passed} MISTAKE EXPORT CHECKS PASSED`);
