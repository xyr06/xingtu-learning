// 沉浸书页阅读偏好（仅作用于 .xt-book-scope 书页/单元阅读页，绝不修改全站背景、主字体或白底 TabBar）
import { computed, ref } from 'vue';
import { onAccountScopeReset } from '@/utils/accountScope.js';

const READER_KEY = 'xingtu.reader';

const DEFAULT_READER = {
	size: 17,
	leading: 1.72,
	theme: 'default' // default(暖白) | paper(纸张) | eye(护眼绿) | dark(夜间墨绿)
};

const readStorage = (key, fallback) => {
	try {
		const raw = uni.getStorageSync(key);
		if (raw === '' || raw === null || raw === undefined) return fallback;
		if (typeof raw === 'string' && typeof fallback === 'object' && fallback !== null) {
			return { ...fallback, ...JSON.parse(raw) };
		}
		if (typeof raw === 'object' && fallback !== null) {
			return { ...fallback, ...raw };
		}
		return raw;
	} catch (e) {
		return fallback;
	}
};

const writeStorage = (key, value) => {
	try {
		uni.setStorageSync(key, value);
	} catch (e) {
		// 忽略受限存储错误
	}
};

const readerPrefs = ref({ ...DEFAULT_READER, ...readStorage(READER_KEY, DEFAULT_READER) });

export const readerContainerClass = computed(() => {
	const t = readerPrefs.value.theme;
	if (t === 'paper') return 'reader-paper';
	if (t === 'eye') return 'reader-eye';
	if (t === 'dark') return 'reader-dark';
	return '';
});

export const readerInlineStyle = computed(() => ({
	'--reader-size': `${Math.min(21, Math.max(15, Number(readerPrefs.value.size) || 17))}px`,
	'--reader-leading': String(readerPrefs.value.leading || 1.72)
}));

export function updateReaderPrefs(patch = {}) {
	const next = {
		...readerPrefs.value,
		...patch
	};
	if (next.size !== undefined) {
		next.size = Math.min(21, Math.max(15, Math.round(Number(next.size) || 17)));
	}
	if (next.leading !== undefined) {
		const lv = Number(next.leading);
		next.leading = [1.6, 1.72, 1.9].includes(lv) ? lv : 1.72;
	}
	if (!['default', 'paper', 'eye', 'dark'].includes(next.theme)) {
		next.theme = 'default';
	}
	readerPrefs.value = next;
	writeStorage(READER_KEY, next);
}

export function resetReaderPrefs() {
	readerPrefs.value = { ...DEFAULT_READER };
	writeStorage(READER_KEY, { ...DEFAULT_READER });
}

export function reloadReaderPrefsFromStorage() {
	readerPrefs.value = { ...DEFAULT_READER, ...readStorage(READER_KEY, DEFAULT_READER) };
}

onAccountScopeReset(reloadReaderPrefsFromStorage);

export function useReaderPrefs() {
	return {
		readerPrefs,
		readerContainerClass,
		readerInlineStyle,
		updateReaderPrefs,
		resetReaderPrefs
	};
}

// 兼容别名
export const useTheme = useReaderPrefs;
