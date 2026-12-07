// The service worker that makes MoneyLog an installable app. The build writes it to dist/sw.js and
// puts VERSION and PRECACHE, the files of that build, in front of it (see vite.config.ts).
const CACHE = `moneylog-${VERSION}`
// API answers are personal and change all the time; they are left to the network.
const API = /^\/(api|auth|public)\//

self.addEventListener('install', event => {
  event.waitUntil(caches.open(CACHE).then(cache => cache.addAll(PRECACHE)).then(() => self.skipWaiting()))
})

self.addEventListener('activate', event => {
  event.waitUntil(caches.keys()
    .then(keys => Promise.all(keys.filter(key => key.startsWith('moneylog-') && key !== CACHE).map(key => caches.delete(key))))
    .then(() => self.clients.claim()))
})

self.addEventListener('fetch', event => {
  const request = event.request
  const url = new URL(request.url)
  if (request.method !== 'GET' || url.origin !== self.location.origin || API.test(url.pathname)) return
  if (request.mode === 'navigate') {
    // With a connection the page always comes fresh, so a new release shows at once; without one
    // the app still opens.
    event.respondWith(fetch(request)
      .then(response => {
        if (response.ok) {
          const copy = response.clone()
          caches.open(CACHE).then(cache => cache.put('/', copy))
        }
        return response
      })
      .catch(() => caches.match('/').then(page => page ?? Response.error())))
    return
  }
  // Built files carry their hash in the name, so a cached copy never goes stale.
  event.respondWith(caches.match(request).then(cached => cached ?? fetch(request)))
})
