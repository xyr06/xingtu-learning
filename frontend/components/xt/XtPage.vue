<template>
	<view
		class="xt-book-scope"
		:class="[reader ? readerContainerClass : '', containerThemeClass]"
		:style="reader ? readerInlineStyle : undefined"
	>
		<view class="xt-page-column" :class="{ 'xt-page-column--reader': reader }">
			<slot />
		</view>
	</view>
</template>

<script setup>
import { useReaderPrefs } from '@/utils/theme.js';

defineProps({
	reader: { type: Boolean, default: false },
	containerThemeClass: { type: String, default: '' }
});

const { readerContainerClass, readerInlineStyle } = useReaderPrefs();
</script>
