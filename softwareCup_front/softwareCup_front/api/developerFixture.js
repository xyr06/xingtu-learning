// 仅供 H5 开发服务器的显式 ?fixture=1 场景使用；不上传文件、不写入本地存储。
const ok = (data) => Promise.resolve({ code: 200, message: 'ok', data: JSON.parse(JSON.stringify(data)) });
const clone = (value) => JSON.parse(JSON.stringify(value));
let uploadSequence = 4;
const materials = [
	{ id: 'MATFIXTURE00000000001', title: '计算机网络复习提纲', fileName: 'network-review.pdf', fileType: 'pdf', byteSize: 245760, status: 'READY', version: 1, courseName: '计算机网络', summary: '涵盖 OSI 分层、TCP 三次握手与可靠传输。', segmentCount: 12, pageCount: 8, charCount: 3560, createdTime: '2026-12-05T09:10:00', updatedTime: '2026-12-05T09:12:00', snippet: 'TCP 通过序号、确认、重传和校验机制提供可靠的字节流传输服务。', location: '第 3 页 · 传输层' },
	{ id: 'MATFIXTURE00000000002', title: '操作系统课堂笔记', fileName: 'os-notes.md', fileType: 'md', byteSize: 18320, status: 'PROCESSING', version: 1, courseName: '操作系统', summary: '', segmentCount: 0, pageCount: null, charCount: 0, createdTime: '2026-12-05T09:16:00', updatedTime: '2026-12-05T09:16:00', snippet: '', location: '' },
	{ id: 'MATFIXTURE00000000003', title: '扫描版讲义', fileName: 'scanned-handout.pdf', fileType: 'pdf', byteSize: 1024000, status: 'FAILED', version: 1, courseName: '数据结构', summary: '', segmentCount: 0, pageCount: 12, charCount: 0, createdTime: '2026-12-05T09:14:00', updatedTime: '2026-12-05T09:15:00', failureCode: 'OCR_REQUIRED', failureMessage: '未抽取到文本，扫描件需要 OCR；可重试，若仍失败请转换为文本型 PDF。', retryable: true, snippet: '', location: '' }
];
const find = (id) => materials.find(item => item.id === id);
export const fixtureCapabilities = () => ok({ extensions: ['pdf', 'docx', 'txt', 'md'], maxBytes: 10485760, maxMaterialsPerUser: 20, ocrSupported: false, deterministicExtraction: true });
export const fixtureMaterialList = () => ok({ list: materials.map(({ snippet, location, ...item }) => item), total: materials.length, page: 1, pageSize: 30 });
export const fixtureMaterialDetail = (id) => find(id) ? ok(find(id)) : Promise.reject({ code: 404, message: '资料不存在或已删除' });
export const fixtureMaterialUpload = ({ file }) => {
	const name = file?.name || '未命名资料.txt';
	const item = { id: `MATFIXTURE${String(uploadSequence++).padStart(13, '0')}`, title: name.replace(/\.[^.]+$/, ''), fileName: name, fileType: name.split('.').pop()?.toLowerCase() || 'txt', byteSize: file?.size || 0, status: 'PROCESSING', version: 1, courseName: '星图演示课程', summary: '', segmentCount: 0, pageCount: null, charCount: 0, createdTime: '2026-12-05T09:30:00', updatedTime: '2026-12-05T09:30:00', fixturePolls: 0, snippet: '', location: '' };
	materials.unshift(item);
	return ok(item);
};
export const fixtureMaterialRetry = (id) => {
	const item = find(id);
	if (!item || item.status !== 'FAILED') return Promise.reject({ code: 'MATERIAL_CONFLICT', message: '当前状态不可重试' });
	item.status = 'PROCESSING'; item.failureCode = null; item.fixturePolls = 0;
	return ok(item);
};
export const fixtureMaterialDelete = (id) => {
	const index = materials.findIndex(item => item.id === id);
	if (index < 0) return Promise.reject({ code: 404, message: '资料不存在或已删除' });
	materials.splice(index, 1); return ok(null);
};
export const fixtureAdvanceProcessing = () => {
	materials.filter(item => item.status === 'PROCESSING' && Object.prototype.hasOwnProperty.call(item, 'fixturePolls')).forEach(item => {
		item.fixturePolls = Number(item.fixturePolls || 0) + 1;
		if (item.fixturePolls < 1) return;
		item.status = 'READY'; item.summary = '开发态样例：文本抽取与索引已完成，可查看确定性片段。';
		item.segmentCount = 6; item.charCount = 860; item.snippet = '这是用于页面验收的确定性样例片段，不是实际上传资料的检索结果。'; item.location = '第 1 页 · 样例片段';
	});
};
export const fixtureUnavailable = () => Promise.reject(new Error('无法连接后端服务，请确认后端已启动'));
export const fixtureSnapshot = () => clone({ materials });
