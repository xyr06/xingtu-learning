<template>
	<view class="camera-page">
		<view class="camera-top">
			<view class="top-icon" @click="goBack">
				<up-icon name="close" size="30" color="#ffffff"></up-icon>
			</view>
			<text class="camera-title">拍照答疑</text>
			<view class="top-icon" @click="handleTopAction">
				<up-icon :name="previewPath ? 'reload' : 'camera-fill'" size="28" color="#ffffff"></up-icon>
			</view>
		</view>

		<view class="camera-stage">
			<!-- #ifdef MP -->
			<camera v-if="!previewPath && !cameraUnavailable" class="camera-view"
				:device-position="devicePosition" flash="off" @error="handleCameraError"></camera>
			<image v-else-if="previewPath" class="preview-image" :src="previewPath" mode="aspectFit"></image>
			<view v-else class="camera-fallback" @click="chooseFromCamera">
				<up-icon name="camera" size="52" color="#ffffff"></up-icon>
				<text>点击打开系统相机</text>
			</view>
			<!-- #endif -->

			<!-- App 与 H5 不支持内嵌 camera，直接使用系统相机并在本页预览。 -->
			<!-- #ifndef MP -->
			<image v-if="previewPath" class="preview-image" :src="previewPath" mode="aspectFit"></image>
			<view v-else class="camera-fallback" @click="chooseFromCamera">
				<view class="fallback-icon-ring">
					<up-icon name="camera" size="48" color="#ffffff"></up-icon>
				</view>
				<text class="fallback-title">打开系统相机</text>
				<text class="fallback-desc">对准题目并保持画面清晰</text>
			</view>
			<!-- #endif -->

			<view v-if="!previewPath" class="scan-frame">
				<view class="corner left-top"></view>
				<view class="corner right-top"></view>
				<view class="corner left-bottom"></view>
				<view class="corner right-bottom"></view>
			</view>

			<view v-if="previewPath && cropReady" class="crop-layer" @touchmove.stop.prevent="handleCropMove"
				@touchend.stop="finishCropMove" @touchcancel.stop="finishCropMove">
				<view class="crop-mask crop-mask-top" :style="cropMaskTopStyle"></view>
				<view class="crop-mask crop-mask-left" :style="cropMaskLeftStyle"></view>
				<view class="crop-mask crop-mask-right" :style="cropMaskRightStyle"></view>
				<view class="crop-mask crop-mask-bottom" :style="cropMaskBottomStyle"></view>
				<view class="crop-box" :style="cropBoxStyle" @touchstart.stop="startMovingCrop">
					<view class="crop-grid-line vertical first"></view>
					<view class="crop-grid-line vertical second"></view>
					<view class="crop-grid-line horizontal first"></view>
					<view class="crop-grid-line horizontal second"></view>
					<view v-for="handle in cropHandles" :key="handle" class="crop-handle" :class="handle"
						@touchstart.stop="startResizingCrop(handle, $event)"></view>
				</view>
			</view>

		</view>

		<view class="camera-bottom">
			<text class="camera-hint">{{ previewPath ? '拖动边框，只保留需要解答的题目' : '拍题目识别并答疑' }}</text>
			<view v-if="!previewPath" class="camera-actions">
				<view class="side-action" @click="chooseFromAlbum">
					<up-icon name="photo" size="26" color="#ffffff"></up-icon>
				</view>
				<view class="shutter-wrap" @click="takePhoto">
					<view class="shutter"></view>
				</view>
				<view class="side-action" @click="handleTopAction">
					<up-icon name="camera-fill" size="26" color="#ffffff"></up-icon>
				</view>
			</view>
			<view v-else class="crop-confirm-actions">
				<view class="crop-action-text" @click="goBack">取消</view>
				<view class="crop-confirm-button" :class="{ disabled: submitting || !cropReady }" @click="submitPhoto">
					{{ submitting ? '处理中' : '确定' }}
				</view>
				<view class="crop-action-text retake" @click="retake">重新拍摄</view>
			</view>
		</view>
		<!-- #ifndef APP-PLUS -->
		<canvas canvas-id="photoCropCanvas" class="crop-canvas"
			:style="{ width: `${cropCanvasWidth}px`, height: `${cropCanvasHeight}px` }"></canvas>
		<!-- #endif -->
	</view>
</template>

<script setup>
	import {
		computed,
		nextTick,
		ref
	} from 'vue';
	import {
		onLoad
	} from '@dcloudio/uni-app';
	import { getChatHandoffSession, putChatHandoff } from '@/utils/chatHandoff.js';
	const devicePosition = ref('back');
	const previewPath = ref('');
	const submitting = ref(false);
	const sessionId = ref('');
	const cameraUnavailable = ref(false);
	const cropReady = ref(false);
	const cropRect = ref({ left: 0, top: 0, width: 0, height: 0 });
	const imageDisplayRect = ref({ left: 0, top: 0, width: 0, height: 0 });
	const sourceImage = ref({ width: 0, height: 0 });
	const cropCanvasWidth = ref(1);
	const cropCanvasHeight = ref(1);
	const cropHandles = ['top-left', 'top-right', 'bottom-left', 'bottom-right'];
	const systemInfo = uni.getSystemInfoSync();
	const screenWidth = Number(systemInfo.windowWidth || systemInfo.screenWidth || 375);
	const statusBarHeight = Number(systemInfo.statusBarHeight || 0);
	const stageTop = statusBarHeight + (122 * screenWidth / 750);
	const stageHeight = Math.max(200, Number(systemInfo.windowHeight || systemInfo.screenHeight || 667)
		- stageTop - (310 * screenWidth / 750));
	const stageBounds = ref({ left: 0, top: stageTop, width: screenWidth, height: stageHeight });
	const minimumCropSize = Math.max(64, 128 * screenWidth / 750);
	let activeCropGesture = null;
	let loginSession = '';

	const pxStyle = (value) => `${Math.max(0, value)}px`;
	const cropBoxStyle = computed(() => ({
		left: pxStyle(cropRect.value.left),
		top: pxStyle(cropRect.value.top),
		width: pxStyle(cropRect.value.width),
		height: pxStyle(cropRect.value.height)
	}));
	const cropMaskTopStyle = computed(() => ({ height: pxStyle(cropRect.value.top) }));
	const cropMaskBottomStyle = computed(() => ({ top: pxStyle(cropRect.value.top + cropRect.value.height) }));
	const cropMaskLeftStyle = computed(() => ({
		top: pxStyle(cropRect.value.top),
		width: pxStyle(cropRect.value.left),
		height: pxStyle(cropRect.value.height)
	}));
	const cropMaskRightStyle = computed(() => ({
		top: pxStyle(cropRect.value.top),
		left: pxStyle(cropRect.value.left + cropRect.value.width),
		height: pxStyle(cropRect.value.height)
	}));

	onLoad((options) => {
		loginSession = getChatHandoffSession();
		sessionId.value = decodeURIComponent(options?.sessionId || '');
		const initialImagePath = decodeURIComponent(options?.imagePath || '');
		if (initialImagePath) prepareCrop(initialImagePath);
	});

	const goBack = () => {
		if (submitting.value) return;
		uni.navigateBack();
	};

	const handleCameraError = () => {
		cameraUnavailable.value = true;
		uni.showToast({
			title: '相机不可用，请使用系统相机',
			icon: 'none'
		});
	};

	const switchCamera = () => {
		if (previewPath.value || submitting.value) return;
		devicePosition.value = devicePosition.value === 'back' ? 'front' : 'back';
	};

	const handleTopAction = () => {
		if (submitting.value) return;
		if (previewPath.value) {
			retake();
			return;
		}
		// #ifdef MP
		switchCamera();
		// #endif
		// #ifndef MP
		chooseFromCamera();
		// #endif
	};

	const takePhoto = () => {
		if (submitting.value) return;
		// #ifdef MP
		try {
			const cameraContext = uni.createCameraContext();
			cameraContext.takePhoto({
				quality: 'high',
				success: (res) => {
					prepareCrop(res.tempImagePath);
				},
				fail: () => {
					chooseFromCamera();
				}
			});
		} catch (error) {
			chooseFromCamera();
		}
		// #endif
		// #ifndef MP
		chooseFromCamera();
		// #endif
	};

	const chooseFromCamera = () => {
		if (submitting.value) return;
		uni.chooseImage({
			count: 1,
			sizeType: ['compressed'],
			sourceType: ['camera'],
			success: (res) => {
				prepareCrop(res.tempFilePaths?.[0] || '');
			}
		});
	};

	const chooseFromAlbum = () => {
		if (submitting.value) return;
		uni.chooseImage({
			count: 1,
			sizeType: ['compressed'],
			sourceType: ['album'],
			success: (res) => {
				prepareCrop(res.tempFilePaths?.[0] || '');
			}
		});
	};

	const prepareCrop = (path) => {
		if (!path) return;
		previewPath.value = path;
		cropReady.value = false;
		uni.getImageInfo({
			src: path,
			success: async (info) => {
				const width = Number(info.width || 0);
				const height = Number(info.height || 0);
				if (!width || !height) {
					uni.showToast({ title: '无法读取照片，请重新拍摄', icon: 'none' });
					return;
				}
				await new Promise((resolve) => {
					nextTick(() => {
						uni.createSelectorQuery().select('.camera-stage').boundingClientRect((rect) => {
							if (rect?.width && rect?.height) {
								stageBounds.value = {
									left: Number(rect.left || 0),
									top: Number(rect.top || stageTop),
									width: Number(rect.width),
									height: Number(rect.height)
								};
							}
							resolve();
						}).exec();
					});
				});
				sourceImage.value = { width, height };
				const measuredStage = stageBounds.value;
				const measuredWidth = measuredStage.width;
				const measuredHeight = measuredStage.height;
				const sourceRatio = width / height;
				const stageRatio = measuredWidth / measuredHeight;
				let displayWidth = measuredWidth;
				let displayHeight = measuredHeight;
				let left = 0;
				let top = 0;
				if (sourceRatio > stageRatio) {
					displayHeight = measuredWidth / sourceRatio;
					top = (measuredHeight - displayHeight) / 2;
				} else {
					displayWidth = measuredHeight * sourceRatio;
					left = (measuredWidth - displayWidth) / 2;
				}
				imageDisplayRect.value = { left, top, width: displayWidth, height: displayHeight };
				const horizontalInset = Math.min(displayWidth * 0.07, 24);
				const verticalInset = Math.min(displayHeight * 0.1, 36);
				cropRect.value = {
					left: left + horizontalInset,
					top: top + verticalInset,
					width: Math.max(minimumCropSize, displayWidth - horizontalInset * 2),
					height: Math.max(minimumCropSize, displayHeight - verticalInset * 2)
				};
				cropReady.value = true;
			},
			fail: () => uni.showToast({ title: '无法读取照片，请重新拍摄', icon: 'none' })
		});
	};

	const touchPoint = (event) => {
		const touch = event?.touches?.[0] || event?.changedTouches?.[0] || {};
		return {
			x: Number(touch.clientX ?? touch.x ?? touch.pageX ?? 0) - stageBounds.value.left,
			y: Number(touch.clientY ?? touch.y ?? touch.pageY ?? 0) - stageBounds.value.top
		};
	};

	const beginCropGesture = (type, handle, event) => {
		const point = touchPoint(event);
		activeCropGesture = {
			type,
			handle,
			startX: point.x,
			startY: point.y,
			startRect: { ...cropRect.value }
		};
	};

	const startMovingCrop = (event) => beginCropGesture('move', '', event);
	const startResizingCrop = (handle, event) => beginCropGesture('resize', handle, event);

	const handleCropMove = (event) => {
		if (!activeCropGesture) return;
		const point = touchPoint(event);
		const dx = point.x - activeCropGesture.startX;
		const dy = point.y - activeCropGesture.startY;
		const start = activeCropGesture.startRect;
		const bounds = imageDisplayRect.value;
		if (activeCropGesture.type === 'move') {
			cropRect.value = {
				...start,
				left: Math.min(bounds.left + bounds.width - start.width, Math.max(bounds.left, start.left + dx)),
				top: Math.min(bounds.top + bounds.height - start.height, Math.max(bounds.top, start.top + dy))
			};
			return;
		}

		let left = start.left;
		let top = start.top;
		let right = start.left + start.width;
		let bottom = start.top + start.height;
		if (activeCropGesture.handle.includes('left')) {
			left = Math.min(right - minimumCropSize, Math.max(bounds.left, start.left + dx));
		} else {
			right = Math.max(left + minimumCropSize, Math.min(bounds.left + bounds.width, right + dx));
		}
		if (activeCropGesture.handle.includes('top')) {
			top = Math.min(bottom - minimumCropSize, Math.max(bounds.top, start.top + dy));
		} else {
			bottom = Math.max(top + minimumCropSize, Math.min(bounds.top + bounds.height, bottom + dy));
		}
		cropRect.value = { left, top, width: right - left, height: bottom - top };
	};

	const finishCropMove = () => {
		activeCropGesture = null;
	};

	const retake = () => {
		if (submitting.value) return;
		cropReady.value = false;
		previewPath.value = '';
		// #ifdef MP
		// #endif
		// #ifndef MP
		chooseFromCamera();
		// #endif
	};

	const cropSourceRect = () => {
		const display = imageDisplayRect.value;
		const rect = cropRect.value;
		const source = sourceImage.value;
		const scaleX = source.width / display.width;
		const scaleY = source.height / display.height;
		const sourceX = Math.max(0, (rect.left - display.left) * scaleX);
		const sourceY = Math.max(0, (rect.top - display.top) * scaleY);
		const sourceWidth = Math.min(source.width - sourceX, rect.width * scaleX);
		const sourceHeight = Math.min(source.height - sourceY, rect.height * scaleY);
		return { sourceX, sourceY, sourceWidth, sourceHeight };
	};

	const cropSourcePercent = () => {
		const display = imageDisplayRect.value;
		const rect = cropRect.value;
		const clampPercent = (value) => Math.max(0, Math.min(100, value));
		const left = clampPercent(((rect.left - display.left) / display.width) * 100);
		const top = clampPercent(((rect.top - display.top) / display.height) * 100);
		const width = Math.min(100 - left, clampPercent((rect.width / display.width) * 100));
		const height = Math.min(100 - top, clampPercent((rect.height / display.height) * 100));
		return { left, top, width, height };
	};

	// #ifdef APP-PLUS
	const createNativeCroppedImage = () => new Promise((resolve, reject) => {
		// App 端的离屏 canvas 在部分 Android Webview 上会导出全白图片，
		// 使用 HTML5+ 原生 Bitmap 裁剪可避免 Webview 是否绘制离屏节点的差异。
		const crop = cropSourcePercent();
		const outputPath = `_doc/photo-qa-crop-${Date.now()}.jpg`;
		const bitmap = new plus.nativeObj.Bitmap(`photo-qa-crop-${Date.now()}`);
		const releaseBitmap = () => {
			try { bitmap.clear(); } catch (error) {}
		};
		bitmap.load(previewPath.value, () => {
			bitmap.save(outputPath, {
				overwrite: true,
				format: 'jpg',
				quality: 92,
				clip: {
					left: `${crop.left.toFixed(5)}%`,
					top: `${crop.top.toFixed(5)}%`,
					width: `${crop.width.toFixed(5)}%`,
					height: `${crop.height.toFixed(5)}%`
				}
			}, (result) => {
				const croppedPath = result?.target || outputPath;
				releaseBitmap();
				resolve(croppedPath);
			}, (error) => {
				releaseBitmap();
				reject(error);
			});
		}, (error) => {
			releaseBitmap();
			reject(error);
		});
	});
	// #endif

	const createCanvasCroppedImage = () => new Promise((resolve, reject) => {
		const { sourceX, sourceY, sourceWidth, sourceHeight } = cropSourceRect();
		const outputScale = Math.min(1, 2048 / Math.max(sourceWidth, sourceHeight));
		cropCanvasWidth.value = Math.max(1, Math.round(sourceWidth * outputScale));
		cropCanvasHeight.value = Math.max(1, Math.round(sourceHeight * outputScale));
		nextTick(() => {
			const context = uni.createCanvasContext('photoCropCanvas');
			context.drawImage(
				previewPath.value,
				sourceX,
				sourceY,
				sourceWidth,
				sourceHeight,
				0,
				0,
				cropCanvasWidth.value,
				cropCanvasHeight.value
			);
			context.draw(false, () => {
				uni.canvasToTempFilePath({
					canvasId: 'photoCropCanvas',
					width: cropCanvasWidth.value,
					height: cropCanvasHeight.value,
					destWidth: cropCanvasWidth.value,
					destHeight: cropCanvasHeight.value,
					fileType: 'jpg',
					quality: 0.92,
					success: (result) => resolve(result.tempFilePath),
					fail: reject
				});
			});
		});
	});

	const createCroppedImage = () => {
		// #ifdef APP-PLUS
		return createNativeCroppedImage();
		// #endif
		// #ifndef APP-PLUS
		return createCanvasCroppedImage();
		// #endif
	};

	const submitPhoto = async () => {
		if (!previewPath.value || !cropReady.value || submitting.value) return;
		submitting.value = true;
		try {
			const croppedPath = await createCroppedImage();
			const submission = {
				filePath: croppedPath,
				sessionId: sessionId.value,
				createdAt: Date.now()
			};
			if (!putChatHandoff('photo', submission, loginSession)) {
				uni.showToast({ title: '登录状态已变更，请重新打开拍照答疑', icon: 'none' });
				return;
			}
			uni.navigateBack();
		} catch (error) {
			uni.showToast({
				title: '照片裁剪失败，请重试',
				icon: 'none'
			});
		} finally {
			submitting.value = false;
		}
	};
</script>

<style lang="scss" scoped>
	.camera-page {
		position: fixed;
		inset: 0;
		background: #000000;
		color: #ffffff;
		overflow: hidden;
	}

	.camera-top {
		position: absolute;
		top: 0;
		left: 0;
		right: 0;
		z-index: 5;
		height: calc(122rpx + var(--status-bar-height));
		padding: var(--status-bar-height) 36rpx 0;
		display: flex;
		align-items: center;
		justify-content: space-between;
		box-sizing: border-box;
		background: #000000;
	}

	.top-icon {
		width: 72rpx;
		height: 72rpx;
		display: flex;
		align-items: center;
		justify-content: center;
	}

	.camera-title {
		font-size: 40rpx;
		font-weight: 700;
		letter-spacing: 0;
	}

	.camera-stage {
		position: absolute;
		top: calc(122rpx + var(--status-bar-height));
		left: 0;
		right: 0;
		bottom: 310rpx;
		background: #1a1a1a;
		overflow: hidden;
	}

	.camera-view,
	.preview-image,
	.camera-fallback {
		width: 100%;
		height: 100%;
	}

	.camera-fallback {
		display: flex;
		flex-direction: column;
		align-items: center;
		justify-content: center;
		gap: 20rpx;
		font-size: 26rpx;
		color: rgba(255, 255, 255, 0.78);
		background: radial-gradient(circle at center, #242424 0%, #0c0c0c 70%);
	}

	.crop-layer {
		position: absolute;
		inset: 0;
		z-index: 4;
		touch-action: none;
	}

	.crop-mask {
		position: absolute;
		background: rgba(0, 0, 0, 0.58);
		pointer-events: none;
	}

	.crop-mask-top {
		left: 0;
		right: 0;
		top: 0;
	}

	.crop-mask-bottom {
		left: 0;
		right: 0;
		bottom: 0;
	}

	.crop-mask-left {
		left: 0;
	}

	.crop-mask-right {
		right: 0;
	}

	.crop-box {
		position: absolute;
		box-sizing: border-box;
		border: 3rpx solid #ffffff;
		box-shadow: 0 0 0 1rpx rgba(0, 0, 0, 0.2), inset 0 0 24rpx rgba(0, 0, 0, 0.08);
	}

	.crop-grid-line {
		position: absolute;
		background: rgba(255, 255, 255, 0.36);
		pointer-events: none;
	}

	.crop-grid-line.vertical {
		top: 0;
		bottom: 0;
		width: 1rpx;
	}

	.crop-grid-line.horizontal {
		left: 0;
		right: 0;
		height: 1rpx;
	}

	.crop-grid-line.first { left: 33.333%; }
	.crop-grid-line.second { left: 66.666%; }
	.crop-grid-line.horizontal.first { left: 0; top: 33.333%; }
	.crop-grid-line.horizontal.second { left: 0; top: 66.666%; }

	.crop-handle {
		position: absolute;
		width: 42rpx;
		height: 42rpx;
		box-sizing: border-box;
	}

	.crop-handle::before,
	.crop-handle::after {
		content: '';
		position: absolute;
		background: #ffffff;
		border-radius: 4rpx;
	}

	.crop-handle::before { width: 42rpx; height: 8rpx; }
	.crop-handle::after { width: 8rpx; height: 42rpx; }
	.crop-handle.top-left { left: -7rpx; top: -7rpx; }
	.crop-handle.top-right { right: -7rpx; top: -7rpx; transform: rotate(90deg); }
	.crop-handle.bottom-left { left: -7rpx; bottom: -7rpx; transform: rotate(-90deg); }
	.crop-handle.bottom-right { right: -7rpx; bottom: -7rpx; transform: rotate(180deg); }

	.crop-canvas {
		position: fixed;
		left: -10000px;
		top: -10000px;
		pointer-events: none;
	}

	.fallback-icon-ring {
		width: 124rpx;
		height: 124rpx;
		border: 2rpx solid rgba(255, 255, 255, 0.24);
		border-radius: 50%;
		display: flex;
		align-items: center;
		justify-content: center;
		background: rgba(255, 255, 255, 0.1);
		box-shadow: 0 0 0 16rpx rgba(255, 255, 255, 0.035);
	}

	.fallback-title,
	.fallback-desc {
		display: block;
	}

	.fallback-title {
		margin-top: 12rpx;
		font-size: 30rpx;
		font-weight: 700;
		color: #ffffff;
	}

	.fallback-desc {
		margin-top: -8rpx;
		font-size: 22rpx;
		color: rgba(255, 255, 255, 0.52);
	}

	.scan-frame {
		position: absolute;
		left: 86rpx;
		right: 86rpx;
		top: 24%;
		height: 45%;
		pointer-events: none;
	}

	.corner {
		position: absolute;
		width: 92rpx;
		height: 92rpx;
		border-color: #ffffff;
		border-style: solid;
	}

	.left-top {
		left: 0;
		top: 0;
		border-width: 6rpx 0 0 6rpx;
		border-radius: 28rpx 0 0 0;
	}

	.right-top {
		right: 0;
		top: 0;
		border-width: 6rpx 6rpx 0 0;
		border-radius: 0 28rpx 0 0;
	}

	.left-bottom {
		left: 0;
		bottom: 0;
		border-width: 0 0 6rpx 6rpx;
		border-radius: 0 0 0 28rpx;
	}

	.right-bottom {
		right: 0;
		bottom: 0;
		border-width: 0 6rpx 6rpx 0;
		border-radius: 0 0 28rpx 0;
	}

	.zoom-row {
		position: absolute;
		left: 0;
		right: 0;
		bottom: 34rpx;
		display: flex;
		justify-content: center;
		gap: 70rpx;
		font-size: 32rpx;
		font-weight: 700;
		color: rgba(255, 255, 255, 0.52);
	}

	.zoom-row .active {
		color: #ffd84a;
	}

	.camera-bottom {
		position: absolute;
		left: 0;
		right: 0;
		bottom: 0;
		height: 310rpx;
		padding: 28rpx 44rpx calc(30rpx + env(safe-area-inset-bottom));
		box-sizing: border-box;
		background: #000000;
	}

	.camera-hint {
		display: block;
		text-align: center;
	}

	.camera-hint {
		font-size: 30rpx;
		color: rgba(255, 255, 255, 0.88);
		margin-bottom: 34rpx;
	}

	.camera-actions {
		display: flex;
		align-items: center;
		justify-content: space-between;
	}

	.side-action {
		width: 86rpx;
		height: 86rpx;
		border-radius: 24rpx;
		background: rgba(255, 255, 255, 0.13);
		display: flex;
		align-items: center;
		justify-content: center;
	}

	.shutter-wrap {
		width: 126rpx;
		height: 126rpx;
		border-radius: 50%;
		border: 8rpx solid #ffffff;
		display: flex;
		align-items: center;
		justify-content: center;
	}

	.shutter {
		width: 96rpx;
		height: 96rpx;
		border-radius: 50%;
		background: #ffffff;
	}

	.submit-shot {
		width: 220rpx;
		height: 92rpx;
		border-radius: 36rpx;
		display: flex;
		align-items: center;
		justify-content: center;
		background: #ffffff;
		color: #101010;
		font-size: 28rpx;
		font-weight: 700;
	}

	.submit-shot.disabled {
		opacity: 0.6;
	}

	.crop-confirm-actions {
		display: grid;
		grid-template-columns: 1fr 1fr 1fr;
		align-items: center;
		min-height: 104rpx;
	}

	.crop-action-text,
	.crop-confirm-button {
		display: flex;
		align-items: center;
		justify-content: center;
		font-size: 28rpx;
		font-weight: 700;
	}

	.crop-action-text {
		justify-self: start;
		min-width: 116rpx;
		height: 84rpx;
		color: rgba(255, 255, 255, .78);
	}

	.crop-action-text.retake {
		justify-self: end;
		min-width: 150rpx;
		color: #ffffff;
	}

	.crop-confirm-button {
		justify-self: center;
		width: 150rpx;
		height: 96rpx;
		border-radius: 36rpx;
		background: #ffffff;
		color: #1a1a1a;
		box-shadow: 0 10rpx 28rpx rgba(255, 255, 255, .15);
	}

	.crop-confirm-button.disabled {
		opacity: .56;
	}
</style>
