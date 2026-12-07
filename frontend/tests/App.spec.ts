import { flushPromises, mount } from '@vue/test-utils'
import App from '@/App.vue'
import { i18n } from '@/i18n'
import { router } from '@/router'

/** What the API answers: a profile, empty money, and an empty list for everything else. */
const answer = vi.hoisted(() => (url: string): unknown => {
  if (url === '/api/profile') return { gender: 'UNSPECIFIED' }
  if (url === '/api/money/settings') return { currency: 'EUR' }
  if (url.startsWith('/api/money/timeline/days')) return { days: [] }
  if (url.startsWith('/api/money/timeline')) return { from: '2026-12-01', to: '2026-12-31', currency: 'EUR', entries: [] }
  if (url.startsWith('/api/money/overview')) {
    return { from: '2026-12-01', to: '2026-12-31', currency: 'EUR', spent: 0, income: 0, previousSpent: 0, expenses: [], incomes: [], topPayees: [], months: [] }
  }
  return []
})

const auth = vi.hoisted(() => ({
  currentUser: { __v_isRef: true, value: 'alice' },
  isAuthenticated: { __v_isRef: true, value: true },
  isAdmin: { __v_isRef: true, value: false },
  initialize: vi.fn(),
  dispose: vi.fn(),
  logout: vi.fn(),
  changePassword: vi.fn(),
  apiFetch: vi.fn(async (url: string): Promise<unknown> => answer(url)),
}))

vi.mock('@/composables/useAuth', () => ({ useAuth: () => auth }))

describe('App', () => {
  beforeEach(() => {
    vi.stubGlobal('fetch', vi.fn(async (url: string) =>
      new Response(JSON.stringify(url === '/public/setup' ? { setupRequired: false } : []), { status: 200 })))
  })

  afterEach(() => vi.unstubAllGlobals())

  it('switches between the start page and the profile and signs out', async () => {
    i18n.global.locale.value = 'en'
    await router.push('/')
    await router.isReady()
    const wrapper = mount(App, { global: { plugins: [i18n, router] }, attachTo: document.body })
    await flushPromises()

    await vi.waitFor(() => expect(wrapper.text()).toContain('Welcome back, alice'))
    expect(wrapper.get('header [aria-current="page"]').text()).toBe('Home')
    await wrapper.get('header [data-profile-link]').trigger('click')
    await vi.waitFor(() => expect(router.currentRoute.value.name).toBe('profile'))
    await vi.waitFor(() => expect(wrapper.text()).toContain('Your profile'))
    await wrapper.findAll('header button').find(button => button.text() === 'Sign out')!.trigger('click')
    expect(auth.logout).toHaveBeenCalledOnce()
    expect(auth.initialize).toHaveBeenCalledOnce()
    wrapper.unmount()
  })

  it('leads an address it does not know to the start page', async () => {
    await router.push('/collection')
    const wrapper = mount(App, { global: { plugins: [i18n, router] }, attachTo: document.body })
    await flushPromises()

    expect(router.currentRoute.value.path).toBe('/')
    expect(router.currentRoute.value.name).toBe('home')
    await vi.waitFor(() => expect(wrapper.get('header [aria-current="page"]').text()).toBe('Home'))
    wrapper.unmount()
  })

  it('shows nothing but the setup until the administrator has a password', async () => {
    vi.stubGlobal('fetch', vi.fn(async (url: string) =>
      new Response(JSON.stringify(url === '/public/setup' ? { setupRequired: true } : []), { status: 200 })))
    auth.initialize.mockClear()
    await router.push('/')
    const wrapper = mount(App, { global: { plugins: [i18n, router] } })
    await flushPromises()

    await vi.waitFor(() => expect(wrapper.find('[data-setup]').exists()).toBe(true))
    expect(wrapper.find('header').exists()).toBe(false)
    // No session is restored before the installation has an owner.
    expect(auth.initialize).not.toHaveBeenCalled()
    wrapper.unmount()
  })

  it('shows no page for visitors while the session is still being restored', async () => {
    let restored!: () => void
    auth.initialize.mockImplementationOnce(() => new Promise<void>(resolve => { restored = resolve }))
    await router.push('/')
    const wrapper = mount(App, { global: { plugins: [i18n, router] } })
    await flushPromises()

    expect(wrapper.find('header').exists()).toBe(false)
    restored()
    await flushPromises()
    expect(wrapper.find('header').exists()).toBe(true)
    wrapper.unmount()
  })

  it('follows links within the app without loading the page anew', async () => {
    await router.push('/')
    const wrapper = mount(App, { global: { plugins: [i18n, router] }, attachTo: document.body })
    await flushPromises()
    const link = document.createElement('a')
    link.href = '/help?section=profile'
    document.body.appendChild(link)
    const download = document.createElement('a')
    download.href = '/api/admin/translations/export'
    document.body.appendChild(download)

    const click = new MouseEvent('click', { bubbles: true, cancelable: true, button: 0 })
    link.dispatchEvent(click)
    expect(click.defaultPrevented).toBe(true)
    await vi.waitFor(() => expect(router.currentRoute.value.fullPath).toBe('/help?section=profile'))

    // Files from the server are left to the browser.
    const fileClick = new MouseEvent('click', { bubbles: true, cancelable: true, button: 0 })
    download.dispatchEvent(fileClick)
    expect(fileClick.defaultPrevented).toBe(false)
    expect(router.currentRoute.value.path).toBe('/help')
    link.remove()
    download.remove()
    wrapper.unmount()
  })

  it('leads back to the top when the page already open is chosen again', async () => {
    await router.push('/help')
    const wrapper = mount(App, { global: { plugins: [i18n, router] }, attachTo: document.body })
    await flushPromises()
    const scrollTo = vi.spyOn(window, 'scrollTo').mockImplementation(() => undefined)

    const click = new MouseEvent('click', { bubbles: true, cancelable: true, button: 0 })
    wrapper.get('footer [data-help-link]').element.dispatchEvent(click)

    expect(click.defaultPrevented).toBe(true)
    expect(scrollTo).toHaveBeenCalledWith(expect.objectContaining({ top: 0 }))
    expect(router.currentRoute.value.fullPath).toBe('/help')
    scrollTo.mockRestore()
    wrapper.unmount()
  })

  it('tells the account its language once per choice, not with every page that loads', async () => {
    const told = () => auth.apiFetch.mock.calls.filter(([url]) => url === '/api/account/language').map(call => JSON.parse((call as unknown as [string, RequestInit])[1].body as string).language)
    localStorage.removeItem('languageTold')
    i18n.global.locale.value = 'en'
    auth.apiFetch.mockClear()
    await router.push('/')
    const first = mount(App, { global: { plugins: [i18n, router] } })
    await flushPromises()
    expect(told()).toEqual(['en'])
    first.unmount()

    // The page loads again: nothing new to tell.
    const second = mount(App, { global: { plugins: [i18n, router] } })
    await flushPromises()
    expect(told()).toEqual(['en'])

    i18n.global.locale.value = 'de'
    await flushPromises()
    expect(told()).toEqual(['en', 'de'])
    i18n.global.locale.value = 'en'
    await flushPromises()
    second.unmount()
  })

  it('reads where the account stands with the terms on signing in, but never asks the administrator', async () => {
    const asked = () => auth.apiFetch.mock.calls.filter(([url]) => url === '/api/terms/status').length
    auth.apiFetch.mockClear()
    await router.push('/')
    const user = mount(App, { global: { plugins: [i18n, router] } })
    await flushPromises()
    expect(asked()).toBe(1)
    user.unmount()

    auth.apiFetch.mockClear()
    auth.isAdmin.value = true
    try {
      const admin = mount(App, { global: { plugins: [i18n, router] } })
      await flushPromises()
      expect(asked()).toBe(0)
      expect(auth.apiFetch.mock.calls.some(([url]) => url.startsWith('/api/money/'))).toBe(false)
      expect(admin.find('[data-terms-dialog]').exists()).toBe(false)
      admin.unmount()
    } finally {
      auth.isAdmin.value = false
    }
  })

  it('opens the dialog that logs an entry from the header and from the bar at the bottom', async () => {
    i18n.global.locale.value = 'en'
    await router.push('/timeline')
    await router.isReady()
    const wrapper = mount(App, { global: { plugins: [i18n, router] }, attachTo: document.body })
    await flushPromises()

    await wrapper.get('header [data-header-log]').trigger('click')
    await vi.waitFor(() => expect(wrapper.find('[data-entry-form]').exists()).toBe(true))
    await wrapper.get('[data-entry-form]').findAll('button').find(button => button.text() === 'Cancel')!.trigger('click')
    await vi.waitFor(() => expect(wrapper.find('[data-entry-form]').exists()).toBe(false))

    await wrapper.get('[data-mobile-navigation] [data-mobile-log]').trigger('click')
    await vi.waitFor(() => expect(wrapper.find('[data-entry-form]').exists()).toBe(true))
    wrapper.unmount()
  })

  it('opens the entry dialog for a visit when PlaceLog leads here', async () => {
    i18n.global.locale.value = 'en'
    await router.push('/?log=visit&visit=3f9a1c2e-7b04-4c1d-8a2b-9e0f1a2b3c4d&day=2026-08-14')
    await router.isReady()
    const wrapper = mount(App, { global: { plugins: [i18n, router] }, attachTo: document.body })
    await flushPromises()
    await vi.waitFor(() => expect(wrapper.find('[data-entry-form]').exists()).toBe(true))
    const { draft } = (await import('@/composables/useMoney')).useMoney()
    expect(draft.value).toEqual({ visitId: '3f9a1c2e-7b04-4c1d-8a2b-9e0f1a2b3c4d', day: '2026-08-14' })
    // The address forgets the link, so going back does not open it again.
    await vi.waitFor(() => expect(router.currentRoute.value.query.log).toBeUndefined())
    wrapper.unmount()
  })
})
