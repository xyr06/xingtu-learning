// 散点回归与残差平方和（SSE）确定性计算（无 uni 依赖，纯 ESM，可供 node --test 验证 demoCase 向量）

export function clampParam(val, min, max, fallback = 0) {
	const n = Number(String(val ?? '').replace(/\u2212/g, '-').trim());
	if (!Number.isFinite(n)) return fallback;
	return Math.min(max, Math.max(min, n));
}

/**
 * 给定样本点 x[], y[] 与拟合直线 y_hat = a + b * x，计算预测值、残差及 SSE
 */
export function computeRegressionSSE(x = [], y = [], a = 0, b = 1) {
	const len = Math.min(Array.isArray(x) ? x.length : 0, Array.isArray(y) ? y.length : 0);
	const points = [];
	let sse = 0;
	let sumResidual = 0;
	for (let i = 0; i < len; i += 1) {
		const xi = Number(x[i]);
		const yi = Number(y[i]);
		const yHat = a + b * xi;
		const residual = yi - yHat;
		const sq = residual * residual;
		sse += sq;
		sumResidual += residual;
		points.push({ x: xi, y: yi, yHat, residual, sq });
	}
	return { a, b, points, sse, sumResidual };
}

/**
 * 解析计算最优 OLS 参数 (a*, b*) 与最小 SSE
 */
export function solveOptimalOLS(x = [], y = []) {
	const len = Math.min(x.length, y.length);
	if (len === 0) return { a: 0, b: 0, sse: 0 };
	const meanX = x.slice(0, len).reduce((s, v) => s + Number(v), 0) / len;
	const meanY = y.slice(0, len).reduce((s, v) => s + Number(v), 0) / len;
	let num = 0;
	let den = 0;
	for (let i = 0; i < len; i += 1) {
		const dx = Number(x[i]) - meanX;
		num += dx * (Number(y[i]) - meanY);
		den += dx * dx;
	}
	const b = den === 0 ? 0 : num / den;
	const a = meanY - b * meanX;
	const { sse } = computeRegressionSSE(x, y, a, b);
	return { a, b, sse };
}
