import { createApp } from 'vue'
import { createPinia } from 'pinia'
import { addCollection } from '@iconify/vue'
import { icons } from '@iconify-json/lucide'
import 'katex/dist/katex.min.css'
import './styles/theme.css'
import './styles/app.css'
import './styles/main.css'
import App from './App.vue'
import router from './router'

// 原型使用 Iconify + Lucide，这里离线注册同一套图标数据
addCollection(icons as any)

const app = createApp(App)
app.use(createPinia())
app.use(router)
app.mount('#app')
