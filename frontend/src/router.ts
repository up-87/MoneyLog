import { createRouter, createWebHistory } from 'vue-router'
import { scrollMotion } from './lib/scrollMotion'
import { reloadOnce } from './lib/reloadOnce'
import { routePages } from './pages'

const RouteTarget = { template: '<span />' }

export const router = createRouter({
  history: createWebHistory(),
  // Back and forward return to where the page was left. A link to another page opens it at once:
  // at the section it names, e.g. the privacy policy, or else at its top. Within a page, a link to
  // a section, or back to the top, glides there unless the reader asked for less motion; other
  // changes of the address, e.g. a filter, leave the page where it is. A section comes to rest
  // below the sticky header rather than behind it. One that only appears once the page has
  // loaded is scrolled to by its page.
  scrollBehavior: (to, from, savedPosition) => {
    if (savedPosition) return savedPosition
    const samePage = to.path === from.path
    const behavior = samePage ? scrollMotion() : 'instant'
    if (to.hash && document.getElementById(decodeURIComponent(to.hash.slice(1)))) {
      const header = document.querySelector('header')?.getBoundingClientRect().height ?? 0
      return { el: to.hash, top: header + 16, behavior }
    }
    if (!samePage || (from.hash && !to.hash)) return { top: 0, behavior }
    return false
  },
  routes: [
    { path: '/', name: 'home', component: RouteTarget },
    { path: '/profile', name: 'profile', component: RouteTarget },
    { path: '/settings', name: 'settings', component: RouteTarget },
    { path: '/admin', name: 'admin', component: RouteTarget },
    // What an account logs of its money.
    { path: '/timeline', name: 'timeline', component: RouteTarget },
    { path: '/overview', name: 'overview', component: RouteTarget },
    { path: '/insights', name: 'insights', component: RouteTarget },
    { path: '/categories', name: 'categories', component: RouteTarget },
    { path: '/payees', name: 'payees', component: RouteTarget },
    { path: '/import', name: 'import', component: RouteTarget },
    { path: '/help', name: 'help', component: RouteTarget },
    { path: '/impressum', name: 'legal', component: RouteTarget },
    { path: '/nutzungsbedingungen', name: 'terms', component: RouteTarget },
    // The link in the email that confirms a new account.
    { path: '/verify-email', name: 'verify-email', component: RouteTarget },
    // The link in the email that confirms an account's new address.
    { path: '/confirm-email', name: 'confirm-email', component: RouteTarget },
    // The link in the email that sets a new password for a forgotten one.
    { path: '/reset-password', name: 'reset-password', component: RouteTarget },
    { path: '/:pathMatch(.*)*', redirect: '/' },
  ],
})

// A page is loaded before the route settles, so scrolling to a section or back finds it in place.
router.beforeResolve(async to => {
  const load = routePages[String(to.name)]
  if (!load) return
  try {
    await load()
  } catch {
    // A file of an older release is gone from the server; the new release brings the page.
    reloadOnce()
  }
})
