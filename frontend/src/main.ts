import ui from '@nuxt/ui/vue-plugin'
import { createApp } from 'vue'
import App from './app/App.vue'
import { browserLanguage, i18n, setLanguage } from './i18n'
import { registerOfflineStores } from './app/offlineStores'
import { router } from './router'
import './style.css'

registerOfflineStores()

// Before login the language of the browser applies (design D6 of us-140-dynamic-labels)
setLanguage(browserLanguage())

createApp(App).use(router).use(ui).use(i18n).mount('#app')
