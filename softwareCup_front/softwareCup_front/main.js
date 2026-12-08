import App from './App'
import uviewPlus from '@/uni_modules/uview-plus'
import AppDialogHost from '@/components/AppDialogHost.vue'

// 部分 Android 真机仍使用不支持 Array.prototype.at 的旧 WebView。
// uview-plus 的 Markdown 解析器依赖该方法，缺失时正文会解析失败并显示为空白。
if (!Array.prototype.at) {
  Object.defineProperty(Array.prototype, 'at', {
    configurable: true,
    writable: true,
    value(index) {
      const length = this.length >>> 0
      let position = Number(index) || 0
      position = position < 0 ? Math.ceil(position) : Math.floor(position)
      if (position < 0) position += length
      return position < 0 || position >= length ? undefined : this[position]
    }
  })
}

// #ifndef VUE3
import Vue from 'vue'
import './uni.promisify.adaptor'
Vue.config.productionTip = false
Vue.use(uviewPlus)
Vue.component('AppDialogHost', AppDialogHost)
App.mpType = 'app'
const app = new Vue({
  ...App
})
app.$mount()
// #endif

// #ifdef VUE3
import { createSSRApp } from 'vue'

export function createApp() {
  const app = createSSRApp(App)
  
  // 2. 注册 uview-plus
  app.use(uviewPlus)
  app.component('AppDialogHost', AppDialogHost)
  
  return {
    app
  }
}
// #endif
