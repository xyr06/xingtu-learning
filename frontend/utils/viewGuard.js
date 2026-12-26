// 视图请求分区守卫：按 user|projectId|dayId|unitId|revision 隔离并发响应，切页/换单元后自动丢弃过期返回

export function buildViewKey({ userId = '', projectId = '', dayId = '', unitId = '', revision = '' } = {}) {
	return [userId, projectId, dayId, unitId, revision].map(v => String(v ?? '').trim()).join('|');
}

export function createViewGuard() {
	let currentKey = '';
	let currentSeq = 0;

	return {
		begin(scope = {}) {
			currentKey = buildViewKey(scope);
			currentSeq += 1;
			const tokenKey = currentKey;
			const tokenSeq = currentSeq;
			return {
				key: tokenKey,
				seq: tokenSeq,
				isValid: () => tokenKey === currentKey && tokenSeq === currentSeq
			};
		},
		getKey() {
			return currentKey;
		},
		reset() {
			currentKey = '';
			currentSeq += 1;
		}
	};
}
