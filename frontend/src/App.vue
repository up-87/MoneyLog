<script setup lang="ts">
import { computed, defineAsyncComponent, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import AppHeader from './components/layout/AppHeader.vue'
import { useAuth } from './composables/useAuth'
import { useRoute, useRouter } from 'vue-router'
import { scrollMotion } from './lib/scrollMotion'
import AppFooter from './components/layout/AppFooter.vue'
import MobileNavigation from './components/layout/MobileNavigation.vue'
import { NoticeStack } from './components/ui/notice'
import { useI18n } from 'vue-i18n'
import LoadingWave from './components/ui/LoadingWave.vue'
import { pages } from './pages'
import { useTerms } from './composables/useTerms'
import { useMoney } from './composables/useMoney'

// Each page is loaded when it is first shown.
const DashboardPage = defineAsyncComponent(pages.dashboard)
const ProfilePage = defineAsyncComponent(pages.profile)
const PublicHome = defineAsyncComponent(pages.publicHome)
const HelpPage = defineAsyncComponent(pages.help)
const AccountSettingsPage = defineAsyncComponent(pages.accountSettings)
const ConfirmEmailPage = defineAsyncComponent(pages.confirmEmail)
const SetupPage = defineAsyncComponent(pages.setup)
const AdminPage = defineAsyncComponent(pages.admin)
const LegalPage = defineAsyncComponent(pages.legal)
const TermsPage = defineAsyncComponent(pages.terms)
const TermsAcceptance = defineAsyncComponent(pages.termsAcceptance)
const TimelinePage = defineAsyncComponent(pages.timeline)
const OverviewPage = defineAsyncComponent(pages.overview)
const InsightsPage = defineAsyncComponent(pages.insights)
const CategoriesPage = defineAsyncComponent(pages.categories)
const PayeesPage = defineAsyncComponent(pages.payees)
const ImportPage = defineAsyncComponent(pages.import)
const EntryDialog = defineAsyncComponent(pages.entryDialog)
const UndoBar = defineAsyncComponent(() => import('./components/money/UndoBar.vue'))

const { apiFetch, currentUser, isAuthenticated, isAdmin, isStaff, initialize, dispose, logout, changePassword } = useAuth()
const route = useRoute()
const { t, locale } = useI18n()
const router = useRouter()

/** The account and code of a confirmation link from an email, while one is open. */
const verifyLink = computed(() => {
  const account = String(route.query.account ?? '')
  const code = String(route.query.code ?? '')
  return route.name === 'verify-email' && account && code ? { account, code } : undefined
})

/** The account and code of a password reset link from an email, while one is open. */
const resetLink = computed(() => {
  const account = String(route.query.account ?? '')
  const code = String(route.query.code ?? '')
  return route.name === 'reset-password' && account && code ? { account, code } : undefined
})

// Emails from others, e.g. the team, arrive in the language last chosen here. The account is told
// once per choice, not with every page that loads: what it was told last is kept in this browser.
watch([isAuthenticated, locale, currentUser], ([authenticated, language, user]) => {
  if (!authenticated) return
  const told = `${user}:${language}`
  if (languageTold() === told) return
  void apiFetch('/api/account/language', {
    method: 'PUT',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ language }),
  }).then(() => {
    try { localStorage.setItem('languageTold', told) } catch { /* Then it is told again with the next page. */ }
  }).catch(() => undefined)
}, { immediate: true })

function languageTold() {
  try { return localStorage.getItem('languageTold') } catch { return null }
}

// Where the account stands with the terms is read on signing in; the administrator is never asked.
const { status: termsStatus, mustAccept: mustAcceptTerms, load: loadTerms, forget: forgetTerms } = useTerms()
watch([isAuthenticated, currentUser], ([authenticated]) => {
  forgetTerms()
  if (authenticated && !isAdmin.value) loadTerms().catch(() => undefined)
}, { immediate: true })

watch(isAuthenticated, authenticated => {
  // Once the link signed the account in, it has done its job.
  if (authenticated && ['verify-email', 'reset-password'].includes(String(route.name))) router.replace('/')
  if (!authenticated && ['profile', 'settings', 'admin', ...LOGGING].includes(String(route.name))) router.replace('/')
})

// The administrator only looks after the installation: it has no profile and keeps no money.
watch([isAdmin, () => route.name], ([admin, name]) => {
  if (admin && ['profile', ...LOGGING].includes(String(name))) router.replace('/')
})

/** The pages of what an account logs: its entries, where the money went, its categories and payees. */
const LOGGING = ['timeline', 'overview', 'insights', 'categories', 'payees', 'import']
/** The dialog that logs an entry, which any page opens; it goes with the session. */
const { draft: entryDraft, closeEntry, openEntry } = useMoney()
watch([isAuthenticated, currentUser], () => closeEntry())

// The app's shortcuts (manifest) lead here to log spending or income at once.
watch([isAuthenticated, () => route.query.log], ([authenticated, log]) => {
  if (!authenticated || isAdmin.value || (log !== 'expense' && log !== 'income')) return
  openEntry({ kind: log === 'income' ? 'INCOME' : 'EXPENSE' })
  void router.replace({ path: route.path, hash: route.hash })
}, { immediate: true })

// PlaceLog's "log spending" leads here: the entry dialog opens for that visit and its day.
watch([isAuthenticated, () => route.query.log], ([authenticated, log]) => {
  if (!authenticated || isAdmin.value || log !== 'visit') return
  const visitId = String(route.query.visit ?? '')
  const day = String(route.query.day ?? '')
  openEntry({
    visitId: /^[0-9a-f-]{36}$/.test(visitId) ? visitId : undefined,
    day: /^\d{4}-\d{2}-\d{2}$/.test(day) ? day : undefined,
  })
  void router.replace({ path: route.path, hash: route.hash })
}, { immediate: true })

/** Whether the installation still waits for its administrator; until then only the setup is shown. */
const setupRequired = ref<boolean>()
/**
 * Whether the session was looked for. Until then nothing is shown, so a signed-in user does not see
 * the page for visitors while their session is being restored.
 */
const sessionChecked = ref(false)

/**
 * Links within the app change the page without loading it anew: the session stays, and going back
 * shows the page as it is now rather than as the browser kept it. Downloads, files from the server,
 * new tabs and other sites are left to the browser.
 */
function followLinkInApp(event: MouseEvent) {
  if (event.defaultPrevented || event.button !== 0 || event.metaKey || event.ctrlKey || event.shiftKey || event.altKey) return
  const link = (event.target as Element | null)?.closest?.('a[href]')
  if (!(link instanceof HTMLAnchorElement) || (link.target && link.target !== '_self') || link.hasAttribute('download')) return
  const url = new URL(link.href, window.location.href)
  if (url.origin !== window.location.origin || /^\/(api|public|auth)(\/|$)/.test(url.pathname)) return
  event.preventDefault()
  const target = url.pathname + url.search + url.hash
  // The router ignores a link to the address already open; it leads back to the top of the
  // page, or to the section it names, as when the page was first opened.
  if (target === route.fullPath) scrollAgain(url.hash)
  else void router.push(target)
}

function scrollAgain(hash: string) {
  const section = hash ? document.getElementById(decodeURIComponent(hash.slice(1))) : null
  if (section) section.scrollIntoView?.({ behavior: scrollMotion() })
  else window.scrollTo({ top: 0, behavior: scrollMotion() })
}

/** A page the browser brings back from its cache would show what was true back then. */
function reloadRestoredPage(event: PageTransitionEvent) {
  if (event.persisted) window.location.reload()
}

onMounted(async () => {
  document.addEventListener('click', followLinkInApp)
  window.addEventListener('pageshow', reloadRestoredPage)
  try {
    const status = await fetch('/public/setup').then(response => response.json() as Promise<{ setupRequired: boolean }>)
    setupRequired.value = status.setupRequired === true
  } catch {
    setupRequired.value = false
  }
  try {
    if (!setupRequired.value) await initialize()
  } finally {
    sessionChecked.value = true
  }
  // The page appears only now, too late for the router to scroll to a section the address names.
  // Its file is there already (the router waited for it); it takes a moment to be drawn.
  await nextTick()
  if (route.hash) {
    const id = decodeURIComponent(route.hash.slice(1))
    for (let attempt = 0; attempt < 20 && !document.getElementById(id); attempt++) await new Promise(resolve => setTimeout(resolve, 50))
    document.getElementById(id)?.scrollIntoView?.({ behavior: 'instant' })
  }
})
onBeforeUnmount(() => {
  document.removeEventListener('click', followLinkInApp)
  window.removeEventListener('pageshow', reloadRestoredPage)
  dispose()
})
</script>

<template>
  <!-- The footer sits at the bottom of the window, or below the page when that is longer. -->
  <div v-if="setupRequired" class="app-shell flex min-h-screen flex-col text-foreground">
    <div class="flex-1">
      <HelpPage v-if="route.name === 'help'" />
      <LegalPage v-else-if="route.name === 'legal'" />
      <TermsPage v-else-if="route.name === 'terms'" />
      <SetupPage v-else @done="setupRequired = false" />
    </div>
    <AppFooter />
  </div>
  <div v-else-if="setupRequired === false && sessionChecked" class="app-shell flex min-h-screen flex-col pb-(--mobile-navigation-height) text-foreground">
    <AppHeader
      :authenticated="isAuthenticated"
      :managing="isAdmin"
      @home="router.push('/')"
      @logout="logout"
    />
    <div class="flex-1">
      <HelpPage v-if="route.name === 'help'" />
      <LegalPage v-else-if="route.name === 'legal'" />
      <TermsPage v-else-if="route.name === 'terms'" />
      <ConfirmEmailPage v-else-if="route.name === 'confirm-email'" :account="String(route.query.account ?? '')" :code="String(route.query.code ?? '')" />
      <AdminPage v-else-if="isAuthenticated && isStaff && route.name === 'admin'" />
      <AccountSettingsPage v-else-if="isAuthenticated && route.name === 'settings'" :change-password="changePassword" />
      <ProfilePage v-else-if="isAuthenticated && !isAdmin && route.name === 'profile'" :username="currentUser" />
      <TimelinePage v-else-if="isAuthenticated && !isAdmin && route.name === 'timeline'" />
      <OverviewPage v-else-if="isAuthenticated && !isAdmin && route.name === 'overview'" />
      <InsightsPage v-else-if="isAuthenticated && !isAdmin && route.name === 'insights'" />
      <CategoriesPage v-else-if="isAuthenticated && !isAdmin && route.name === 'categories'" />
      <PayeesPage v-else-if="isAuthenticated && !isAdmin && route.name === 'payees'" />
      <ImportPage v-else-if="isAuthenticated && !isAdmin && route.name === 'import'" />
      <PublicHome v-else-if="!isAuthenticated" :verify-link="verifyLink" :reset-link="resetLink" />
      <DashboardPage v-else :username="currentUser" :managing="isAdmin" :staff="isStaff" />
    </div>
    <AppFooter />
    <MobileNavigation v-if="isAuthenticated" :managing="isAdmin" />
    <EntryDialog v-if="isAuthenticated && !isAdmin && entryDraft" :key="entryDraft.entry?.id ?? 'new'" />
    <UndoBar v-if="isAuthenticated && !isAdmin" />
    <TermsAcceptance v-if="isAuthenticated && !isAdmin && (mustAcceptTerms || termsStatus?.notice)" />
  </div>
  <!-- While the installation and the session are looked up. -->
  <div v-else class="grid min-h-screen place-items-center"><LoadingWave :label="t('loading')" size="lg" /></div>
  <NoticeStack />
</template>

<style>
.app-shell {
  background: var(--background);
  transition: background .3s, color .3s;
}

html[data-theme='dark'] .app-shell {
  color-scheme: dark;
  background: var(--background);
}

@media (prefers-reduced-motion: reduce) {
  *, *::before, *::after { transition: none !important; }
}
</style>
