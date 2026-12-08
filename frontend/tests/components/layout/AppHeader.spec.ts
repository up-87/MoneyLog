import { mount } from '@vue/test-utils'
import { createMemoryHistory, createRouter } from 'vue-router'
import { i18n } from '@/i18n'
import AppHeader from '@/components/layout/AppHeader.vue'
import { useMoney } from '@/composables/useMoney'

const apiFetch = vi.hoisted(() => vi.fn().mockResolvedValue([]))
// Staff, so the settings menu would offer the administration.
vi.mock('@/composables/useAuth', () => ({ useAuth: () => ({ apiFetch, isStaff: { __v_isRef: true, value: true } }) }))

const target = { template: '<div />' }
async function mountAt(path: string, managing = false, authenticated = true) {
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/', name: 'home', component: target },
      { path: '/profile', name: 'profile', component: target },
      { path: '/help', name: 'help', component: target },
      { path: '/admin', name: 'admin', component: target },
    ],
  })
  await router.push(path)
  return mount(AppHeader, { props: { authenticated, managing }, global: { plugins: [i18n, router] } })
}

describe('AppHeader', () => {
  afterEach(() => { i18n.global.locale.value = 'en' })

  it('leads to the start page, the timeline, the overview, the insights and managing; the one open stands out', async () => {
    i18n.global.locale.value = 'de'
    const wrapper = await mountAt('/')

    expect(wrapper.findAll('[data-nav]').map(link => link.text())).toEqual(['Start', 'Zeitleiste', 'Übersicht', 'Einblicke', 'Verwalten'])
    expect(wrapper.get('[aria-current="page"]').attributes('data-nav')).toBe('home')
    expect(wrapper.get('[data-nav="home"]').classes()).toContain('bg-primary')
    expect(wrapper.get('.brand-logo').text()).toBe('MONEYLOG')
    wrapper.get('summary[aria-label="Benachrichtigungen"]')
  })

  it('leads the administrator to the start page and the administration', async () => {
    i18n.global.locale.value = 'de'
    const wrapper = await mountAt('/admin', true)

    expect(wrapper.findAll('[data-nav]').map(link => link.text())).toEqual(['Start', 'Verwaltung'])
    expect(wrapper.get('[aria-current="page"]').attributes('href')).toBe('/admin')
    // It keeps nothing of its own and is never told anything.
    expect(wrapper.find('summary[aria-label="Benachrichtigungen"]').exists()).toBe(false)
    // The administration is in the navigation, so the settings menu leaves it out; moderators keep it there.
    expect(wrapper.find('[data-admin-link]').exists()).toBe(false)
    expect((await mountAt('/')).find('[data-admin-link]').exists()).toBe(true)
  })

  it('leads to the profile from the settings menu, not from the navigation', async () => {
    const wrapper = await mountAt('/help')

    expect(wrapper.find('[data-nav="profile"]').exists()).toBe(false)
    expect(wrapper.get('[data-profile-link]').attributes('href')).toBe('/profile')
    expect(wrapper.find('[aria-current="page"]').exists()).toBe(false)
    // The administrator keeps no profile.
    expect((await mountAt('/', true)).find('[data-profile-link]').exists()).toBe(false)
  })

  it('keeps the settings menu on the right for visitors too', async () => {
    const wrapper = await mountAt('/', false, false)
    // Without the navigation the logo takes the free space at every width, pushing the menu right.
    const logo = wrapper.get('.brand-logo')
    expect(logo.classes()).toContain('mr-auto')
    expect(logo.classes()).not.toContain('nav:mr-4')
    expect(wrapper.find('[data-main-navigation]').exists()).toBe(false)
  })

  it('offers visitors signing in where the notifications would be', async () => {
    const wrapper = await mountAt('/help', false, false)
    const menu = wrapper.get('[data-login-menu]')
    expect(menu.get('summary').attributes('aria-label')).toBe('Sign in')
    expect(wrapper.find('summary[aria-label="Notifications"]').exists()).toBe(false)
    expect(menu.find('[data-login-form]').exists()).toBe(true)
    expect(menu.find('[data-open-register]').exists()).toBe(true)
    expect(menu.text()).not.toContain('Welcome back')
    // Signed in, the notifications take its place.
    expect((await mountAt('/')).find('[data-login-menu]').exists()).toBe(false)
  })

  it('opens the entry dialog from every page, except for the administrator', async () => {
    const { draft, closeEntry } = useMoney()
    const wrapper = await mountAt('/help')

    await wrapper.get('[data-header-log]').trigger('click')
    expect(draft.value).toEqual({})
    closeEntry()
    expect((await mountAt('/', true)).find('[data-header-log]').exists()).toBe(false)
  })
})
