const pending = new Map();

export const getChatHandoffSession = () => uni.getStorageSync('token') || '';

export function putChatHandoff(kind, data, session = getChatHandoffSession()) {
	if (!session || session !== getChatHandoffSession()) return false;
	pending.set(kind, { data, session });
	return true;
}

export const hasChatHandoff = () => pending.size > 0;
export function takeChatHandoff(kind) {
	const handoff = pending.get(kind);
	pending.delete(kind);
	return handoff?.session === getChatHandoffSession() ? handoff.data : null;
}

export function clearChatHandoffs() {
	pending.clear();
}

export function clearLegacyChatHandoffs() {
	uni.removeStorageSync('pendingChatContext');
	uni.removeStorageSync('pendingPhotoQaSubmission');
	uni.removeStorageSync('pendingPhotoQaResult');
}
