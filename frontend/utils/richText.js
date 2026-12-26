// 受限 Markdown 与数学公式安全渲染器（无 uni 依赖，纯 ESM，可供 node --test 测试）
// 严格先执行 HTML 实体转义以彻底阻断 XSS，绝不透传任意原始 HTML 标签或事件属性。

export function escapeHtml(str) {
	return String(str ?? '')
		.replace(/&/g, '&amp;')
		.replace(/</g, '&lt;')
		.replace(/>/g, '&gt;')
		.replace(/"/g, '&quot;')
		.replace(/'/g, '&#39;');
}

function defaultMathRenderer(tex, displayMode) {
	const safe = escapeHtml(tex);
	return displayMode
		? `<div class="xt-math-fallback xt-math-fallback--block">${safe}</div>`
		: `<span class="xt-math-fallback">${safe}</span>`;
}

function renderInline(rawLine, renderMath) {
	// 1. 提取行内公式 \(...\) 或 $...$（用占位符保护，避免被 HTML 转义或粗体误伤）
	const mathTokens = [];
	let masked = String(rawLine ?? '');

	masked = masked.replace(/\\\((.+?)\\\)/g, (_, tex) => {
		const idx = mathTokens.length;
		mathTokens.push({ tex: tex.trim(), display: false });
		return `@@XTMATH_${idx}@@`;
	});
	masked = masked.replace(/(?<!\$)\$(?!\$)([^$\n]+?)(?<!\$)\$(?!\$)/g, (_, tex) => {
		const idx = mathTokens.length;
		mathTokens.push({ tex: tex.trim(), display: false });
		return `@@XTMATH_${idx}@@`;
	});

	// 2. HTML 实体转义
	let html = escapeHtml(masked);

	// 3. 受限行内语法：**粗体** 与 `行内代码`
	html = html.replace(/\*\*([^*]+?)\*\*/g, '<strong>$1</strong>');
	html = html.replace(/`([^`]+?)`/g, '<code class="xt-inline-code">$1</code>');

	// 4. 回填安全渲染后的公式
	html = html.replace(/@@XTMATH_(\d+)@@/g, (_, idxStr) => {
		const item = mathTokens[Number(idxStr)];
		if (!item) return '';
		return renderMath(item.tex, item.display);
	});

	return html;
}

/**
 * 将受限 Markdown（段落、**粗体**、有序/无序列表、引用、行内与块级 LaTeX）转为安全 HTML
 */
export function renderRestrictedMarkdown(text, renderMath = defaultMathRenderer) {
	const src = String(text ?? '').replace(/\r\n/g, '\n').trim();
	if (!src) return '';

	// 先保护围栏代码（``` / ~~~）、行内代码与块级/行内/环境公式，再把正文中的字面量 "\n" 还原为真实换行（不伤及 \neq/\nu 等 LaTeX 指令）
	const blockMathTokens = [];
	const codeTokens = [];
	const maskedCode = src
		.replace(/```[\s\S]*?```/g, (m) => {
			const idx = codeTokens.length;
			codeTokens.push(m);
			return `@@XTCODE_${idx}@@`;
		})
		.replace(/~~~[\s\S]*?~~~/g, (m) => {
			const idx = codeTokens.length;
			codeTokens.push(m);
			return `@@XTCODE_${idx}@@`;
		})
		.replace(/`[^`\n]+?`/g, (m) => {
			const idx = codeTokens.length;
			codeTokens.push(m);
			return `@@XTCODE_${idx}@@`;
		});

	const withBlockTokens = maskedCode
		.replace(/\\begin\{([a-zA-Z*]+)\}[\s\S]+?\\end\{\1\}/g, (m) => {
			const idx = codeTokens.length;
			codeTokens.push(m);
			return `@@XTCODE_${idx}@@`;
		})
		.replace(/\\\[([\s\S]+?)\\\]/g, (_, tex) => {
			const idx = blockMathTokens.length;
			blockMathTokens.push(tex.trim());
			return `\n\n@@XTBLOCKMATH_${idx}@@\n\n`;
		})
		.replace(/\$\$([\s\S]+?)\$\$/g, (_, tex) => {
			const idx = blockMathTokens.length;
			blockMathTokens.push(tex.trim());
			return `\n\n@@XTBLOCKMATH_${idx}@@\n\n`;
		});

	const inlineMathTokens = [];
	const withAllMathProtected = withBlockTokens
		.replace(/\\\((.+?)\\\)/g, (m) => {
			const idx = inlineMathTokens.length;
			inlineMathTokens.push(m);
			return `@@XTINLINEMATH_${idx}@@`;
		})
		.replace(/(?<!\$)\$(?!\$)([^$\n]+?)(?<!\$)\$(?!\$)/g, (m) => {
			const idx = inlineMathTokens.length;
			inlineMathTokens.push(m);
			return `@@XTINLINEMATH_${idx}@@`;
		});

	const unescapedProse = withAllMathProtected
		.replace(/\\n(?![a-zA-Z])/g, '\n')
		.replace(/@@XTINLINEMATH_(\d+)@@/g, (_, idx) => inlineMathTokens[Number(idx)] || '')
		.replace(/@@XTCODE_(\d+)@@/g, (_, idx) => codeTokens[Number(idx)] || '');

	const chunks = unescapedProse.split(/\n{2,}/).map(c => c.trim()).filter(Boolean);
	const out = [];

	for (const chunk of chunks) {
		const blockMatch = chunk.match(/^@@XTBLOCKMATH_(\d+)@@$/);
		if (blockMatch) {
			const tex = blockMathTokens[Number(blockMatch[1])] || '';
			out.push(`<div class="xt-math-block">${renderMath(tex, true)}</div>`);
			continue;
		}

		const lines = chunk.split('\n').map(l => l.trim()).filter(Boolean);

		// 引用块 > ...
		if (lines.every(l => l.startsWith('>'))) {
			const inner = lines.map(l => renderInline(l.replace(/^>\s?/, ''), renderMath)).join('<br/>');
			out.push(`<blockquote>${inner}</blockquote>`);
			continue;
		}

		// 无序列表 - / * / ·
		if (lines.every(l => /^[-*•·]\s+/.test(l))) {
			const items = lines.map(l => `<li>${renderInline(l.replace(/^[-*•·]\s+/, ''), renderMath)}</li>`).join('');
			out.push(`<ul>${items}</ul>`);
			continue;
		}

		// 有序列表 1. / 2.
		if (lines.every(l => /^\d+[.)]\s+/.test(l))) {
			const items = lines.map(l => `<li>${renderInline(l.replace(/^\d+[.)]\s+/, ''), renderMath)}</li>`).join('');
			out.push(`<ol>${items}</ol>`);
			continue;
		}

		// 普通段落
		const joined = lines.map(l => renderInline(l, renderMath)).join('<br/>');
		out.push(`<p>${joined}</p>`);
	}

	return out.join('');
}
