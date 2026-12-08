// Android's system document picker returns content:// URIs. Copy through ContentResolver
// into the app's private directory before passing a file path to uni.uploadFile.
export const chooseAndroidQuestionDocument = () => new Promise((resolve, reject) => {
	// #ifdef APP-PLUS
	if (plus.os.name !== 'Android') { reject(new Error('当前原生文件选择入口支持 Android，请使用 H5 选择文件')); return; }
	const main = plus.android.runtimeMainActivity();
	const Intent = plus.android.importClass('android.content.Intent');
	const requestCode = 37201;
	const previous = main.onActivityResult;
	const reset = () => { if (main.onActivityResult === handler) main.onActivityResult = previous; };
	const handler = (code, result, data) => {
		if (code !== requestCode) { if (typeof previous === 'function') previous(code, result, data); return; }
		reset();
		if (result !== -1 || !data) { reject(Object.assign(new Error('已取消选择'), { cancelled: true })); return; }
		let input = null;
		let output = null;
		let channel = null;
		let target = null;
		try {
			plus.android.importClass(data);
			const uri = data.getData();
			const resolver = main.getContentResolver();
			plus.android.importClass(resolver);
			let name = '';
			const cursor = resolver.query(uri, null, null, null, null);
			if (cursor) {
				try {
					plus.android.importClass(cursor);
					if (cursor.moveToFirst()) {
						const column = cursor.getColumnIndex('_display_name');
						if (column >= 0) name = String(cursor.getString(column));
					}
				} finally { cursor.close(); }
			}
			const match = name.match(/\.(pdf|docx?)$/i);
			if (!match) throw new Error('请选择 PDF、DOC 或 DOCX 文件');
			const extension = match[1].toLowerCase();
			plus.io.resolveLocalFileSystemURL('_doc/', (entry) => {
				entry.getDirectory('document-imports', { create: true }, (directory) => {
					try {
						const File = plus.android.importClass('java.io.File');
						const FileOutputStream = plus.android.importClass('java.io.FileOutputStream');
						const Channels = plus.android.importClass('java.nio.channels.Channels');
						const filePath = plus.io.convertLocalFileSystemURL(directory.fullPath) + '/' + Date.now() + '-' + Math.random().toString(16).slice(2) + '.' + extension;
						target = new File(filePath);
						input = resolver.openInputStream(uri);
						if (!input) throw new Error('无法读取所选文件');
						output = new FileOutputStream(target);
						plus.android.importClass(output);
						channel = Channels.newChannel(input);
						const destination = output.getChannel();
						plus.android.importClass(destination);
						let copied = 0;
						while (copied <= 10 * 1024 * 1024) {
							const count = Number(destination.transferFrom(channel, copied, 10 * 1024 * 1024 + 1 - copied));
							if (count <= 0) break;
							copied += count;
						}
						if (!copied || copied > 10 * 1024 * 1024) throw new Error('文件为空或超过 10MB');
						resolve({ filePath, name, extension, cleanup: () => { try { target.delete(); } catch { } } });
					} catch (error) {
						if (target) { try { target.delete(); } catch { } }
						reject(new Error(error.message || '文件读取失败'));
					} finally {
						for (const item of [channel, output, input]) if (item) { try { plus.android.invoke(item, 'close'); } catch { } }
					}
				}, () => reject(new Error('无法创建临时文件目录')));
			}, () => reject(new Error('无法访问应用文件目录')));
		} catch (error) { reject(new Error(error.message || '文件选择失败')); }
	};
	try {
		const intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
		intent.setType('*/*');
		intent.addCategory(Intent.CATEGORY_OPENABLE);
		intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
		main.onActivityResult = handler;
		main.startActivityForResult(intent, requestCode);
	} catch (error) { reset(); reject(new Error(error.message || '无法打开系统文件选择器')); }
	// #endif
	// #ifndef APP-PLUS
	reject(new Error('请使用网页文件选择入口'));
	// #endif
});
