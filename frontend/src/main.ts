import { createApp } from 'vue'
import './style.css'
import './good-vibes.css'
import App from './App.vue'
import { installFormValidation } from './lib/formValidation'
import { i18n, startLocale } from './i18n'
import { router } from './router'
import { reloadOnce } from './lib/reloadOnce'

// After a new release the old files are gone; a page that still asks for them is loaded anew.
window.addEventListener('vite:preloadError', event => {
  event.preventDefault()
  reloadOnce()
})

// Only the language in use is loaded up front; the others when they are chosen.
startLocale().finally(() => {
  createApp(App)
    .use(i18n)
    .use(router)
    .mount('#app')
})

installFormValidation()

// The service worker makes the app installable; it only exists in the production build.
if (import.meta.env.PROD && 'serviceWorker' in navigator) {
  window.addEventListener('load', () => navigator.serviceWorker.register('/sw.js'))
}
