import { flushPromises, mount } from '@vue/test-utils'
import { defineComponent, h } from 'vue'
import TermsAcceptance from '@/components/account/TermsAcceptance.vue'
import App from '@/App.vue'
import { useAuth } from '@/composables/useAuth'
import { useTerms, type TermsStatus } from '@/composables/useTerms'
import { i18n } from '@/i18n'
import { router } from '@/router'

const version = (date: string) => ({ version: date, mustAccept: true, publishedAt: '2026-11-20T10:00:00Z', announcedAt: null, languages: ['en', 'de'] })
const heldBack: TermsStatus = {
  inForce: version('2026-12-01'), upcoming: null, mustAcceptNow: true,
  acceptedInForce: false, acceptedUpcoming: false, notice: null,
}
const accepted: TermsStatus = { ...heldBack, mustAcceptNow: false, acceptedInForce: true }
const withNotice: TermsStatus = {
  inForce: version('2026-12-01'), upcoming: { ...version('2027-01-01'), mustAccept: false }, mustAcceptNow: false,
  acceptedInForce: true, acceptedUpcoming: false, notice: { ...version('2027-01-01'), mustAccept: false },
}
const gated = { error: 'Please accept the terms of service.', code: 'TERMS_NOT_ACCEPTED' }

/** The server: the status given, the terms' text, and the gate in front of the rest of the API. */
function serve(status: TermsStatus | undefined, after: TermsStatus = accepted) {
  const fetch = vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
    const url = String(input)
    const method = init?.method ?? 'GET'
    if (url === '/public/setup') return Response.json({ setupRequired: false })
    if (url === '/auth/csrf') return Response.json({ token: 'csrf', headerName: 'X-XSRF-TOKEN' })
    if (url === '/auth/refresh') return Response.json({ accessToken: 'token', expiresIn: 900 })
    if (url === '/auth/logout') return new Response(null, { status: 204 })
    if (url === '/api/hello') return Response.json({ username: 'alice', role: 'USER' })
    if (url === '/api/terms/status') return status ? Response.json(status) : Response.json(gated, { status: 403 })
    if (/^\/api\/terms\/[\d-]+\/(accept|dismiss)$/.test(url)) return Response.json(after)
    if (url.startsWith('/public/terms/')) {
      const [, , , date, language] = url.split('/')
      return Response.json({ version: date, language, text: '# Terms of service\n\nValid from {termsDate}.' })
    }
    if (url === '/api/media/backup.zip') return new Response('zip', { headers: { 'Content-Type': 'application/zip' } })
    if (url === '/api/account' && method === 'DELETE') return new Response(null, { status: 204 })
    if (url.startsWith('/api/')) return Response.json(gated, { status: 403 })
    return Response.json([])
  })
  vi.stubGlobal('fetch', fetch)
  return fetch
}

function calls(fetch: ReturnType<typeof serve>, url: string) {
  return fetch.mock.calls.filter(([input]) => String(input) === url)
}

/** The notice and dialog as the app shows them, with the terms and the session at hand. */
function mountAcceptance() {
  let terms!: ReturnType<typeof useTerms>
  let auth!: ReturnType<typeof useAuth>
  const Host = defineComponent({
    setup() {
      terms = useTerms()
      auth = useAuth()
      terms.forget()
      return () => h(TermsAcceptance)
    },
  })
  const wrapper = mount(Host, { global: { plugins: [i18n] }, attachTo: document.body })
  return { wrapper, terms, auth }
}

describe('TermsAcceptance', () => {
  beforeEach(() => {
    i18n.global.locale.value = 'en'
    vi.stubGlobal('location', { ...window.location, reload: vi.fn(), assign: vi.fn() })
  })
  afterEach(() => {
    vi.unstubAllGlobals()
    vi.restoreAllMocks()
    document.body.innerHTML = ''
  })

  it('shares terms state and sends the current or explicitly selected language', async () => {
    const fetch = serve(heldBack)
    const { wrapper, terms } = mountAcceptance()
    await terms.load()
    expect(terms.mustAccept.value).toBe(true)
    i18n.global.locale.value = 'de'
    await terms.accept('2026-12-01')
    expect(JSON.parse(String(calls(fetch, '/api/terms/2026-12-01/accept')[0]![1]?.body))).toEqual({ language: 'de' })
    expect(terms.mustAccept.value).toBe(false)
    await terms.accept('2026-12-01', 'en')
    expect(JSON.parse(String(calls(fetch, '/api/terms/2026-12-01/accept')[1]![1]?.body))).toEqual({ language: 'en' })
    terms.forget()
    expect(terms.status.value).toBeUndefined()
    wrapper.unmount()
  })

  it('holds the account back with a dialog that only accepting closes, and loads the app anew then', async () => {
    const fetch = serve(heldBack)
    const { wrapper, terms } = mountAcceptance()
    await terms.load()
    await flushPromises()

    const dialog = wrapper.get('[data-terms-dialog]')
    expect(dialog.attributes('aria-modal')).toBe('true')
    expect(dialog.text()).toContain('Terms of service')
    expect(dialog.text()).toContain('Valid from Dec 1, 2026.')
    expect(dialog.find('[data-close-button], [aria-label="Close"]').exists()).toBe(false)
    window.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }))
    await flushPromises()
    expect(wrapper.find('[data-terms-dialog]').exists()).toBe(true)

    await wrapper.get('[data-terms-accept]').trigger('click')
    await flushPromises()
    const [, init] = calls(fetch, '/api/terms/2026-12-01/accept')[0]!
    expect(init?.method).toBe('POST')
    expect(JSON.parse(String(init?.body))).toEqual({ language: 'en' })
    expect(wrapper.find('[data-terms-dialog]').exists()).toBe(false)
    // What the gate held back is loaded now.
    expect(window.location.reload).toHaveBeenCalledOnce()
    wrapper.unmount()
  })

  it('deletes the account with the password, as the settings do', async () => {
    const fetch = serve(heldBack)
    const { wrapper, terms } = mountAcceptance()
    await terms.load()
    await flushPromises()

    await wrapper.get('[data-terms-delete]').trigger('click')
    const confirm = wrapper.get('[role="dialog"][aria-labelledby^="confirm-dialog-title"]').element
    expect(confirm.textContent).toContain('Delete account?')
    const password = confirm.querySelector('input[type="password"]') as HTMLInputElement
    password.value = 'secret123'
    password.dispatchEvent(new Event('input'))
    const confirmButton = [...confirm.querySelectorAll('button')].find(button => button.textContent === 'Delete account')!
    confirmButton.click()
    await flushPromises()

    const [, init] = calls(fetch, '/api/account')[0]!
    expect(init?.method).toBe('DELETE')
    expect(JSON.parse(String(init?.body))).toEqual({ password: 'secret123' })
    expect(window.location.assign).toHaveBeenCalledWith('/')
    wrapper.unmount()
  })

  it('signs out instead', async () => {
    const fetch = serve(heldBack)
    const { wrapper, terms } = mountAcceptance()
    await terms.load()
    await flushPromises()

    await wrapper.get('[data-terms-sign-out]').trigger('click')
    await flushPromises()
    expect(calls(fetch, '/auth/logout')).toHaveLength(1)
    wrapper.unmount()
  })

  it('tells of the next terms with a notice to accept or close', async () => {
    const fetch = serve(withNotice, { ...withNotice, notice: null })
    const { wrapper, terms } = mountAcceptance()
    await terms.load()
    await flushPromises()

    expect(wrapper.find('[data-terms-dialog]').exists()).toBe(false)
    const notice = wrapper.get('[data-terms-notice]')
    expect(notice.text()).toContain('New terms from Jan 1, 2027.')
    expect(notice.get('[data-terms-accept]').text()).toBe('Accept now')
    expect(notice.get('a').attributes('href')).toBe('/nutzungsbedingungen?version=2027-01-01')

    await notice.get('[data-terms-dismiss]').trigger('click')
    await flushPromises()
    expect(calls(fetch, '/api/terms/2027-01-01/dismiss')[0]![1]?.method).toBe('POST')
    expect(wrapper.find('[data-terms-notice]').exists()).toBe(false)
    expect(window.location.reload).not.toHaveBeenCalled()
    wrapper.unmount()
  })

  it('tells of the very version the server names, and of none where it names none', async () => {
    // Closed with the next one, the one in force is not accepted either, yet no notice comes back.
    serve({ ...withNotice, acceptedInForce: false, notice: null })
    const { wrapper, terms } = mountAcceptance()
    await terms.load()
    await flushPromises()
    expect(wrapper.find('[data-terms-notice]').exists()).toBe(false)

    serve({ ...withNotice, acceptedInForce: false, notice: withNotice.inForce })
    await terms.load()
    await flushPromises()
    expect(wrapper.get('[data-terms-notice] a').attributes('href')).toBe('/nutzungsbedingungen?version=2026-12-01')
    wrapper.unmount()
  })

  it('accepts the next terms from the notice', async () => {
    const fetch = serve(withNotice, { ...withNotice, acceptedUpcoming: true, notice: null })
    const { wrapper, terms } = mountAcceptance()
    await terms.load()
    await flushPromises()

    await wrapper.get('[data-terms-notice] [data-terms-accept]').trigger('click')
    await flushPromises()
    expect(JSON.parse(String(calls(fetch, '/api/terms/2027-01-01/accept')[0]![1]?.body))).toEqual({ language: 'en' })
    expect(wrapper.find('[data-terms-notice]').exists()).toBe(false)
    expect(window.location.reload).not.toHaveBeenCalled()
    wrapper.unmount()
  })

  it('tells of terms in force one need not accept but has not, in words of their own', async () => {
    const inForce = { ...version('2026-12-01'), mustAccept: false }
    const fetch = serve({ ...withNotice, upcoming: null, acceptedInForce: false, inForce, notice: inForce })
    const { wrapper, terms } = mountAcceptance()
    await terms.load()
    await flushPromises()

    const notice = wrapper.get('[data-terms-notice]')
    expect(notice.text()).toContain('The terms of Dec 1, 2026 apply.')
    expect(notice.text()).not.toContain('New terms')
    expect(notice.get('a').attributes('href')).toBe('/nutzungsbedingungen?version=2026-12-01')
    i18n.global.locale.value = 'de'
    await flushPromises()
    expect(notice.text()).toContain('Es gelten die Nutzungsbedingungen vom 01.12.2026.')
    expect(notice.get('[data-terms-accept]').text()).toBe('Jetzt annehmen')
    i18n.global.locale.value = 'en'

    await notice.get('[data-terms-accept]').trigger('click')
    await flushPromises()
    expect(calls(fetch, '/api/terms/2026-12-01/accept')).toHaveLength(1)
    wrapper.unmount()
  })

  it('opens the dialog when any request is turned away for the terms', async () => {
    serve(heldBack)
    const { wrapper, auth } = mountAcceptance()
    await flushPromises()
    expect(wrapper.find('[data-terms-dialog]').exists()).toBe(false)

    await expect(auth.apiFetch('/api/media-settings')).rejects.toThrow('Please accept the terms of service.')
    await flushPromises()
    expect(wrapper.find('[data-terms-dialog]').exists()).toBe(true)
    expect(wrapper.text()).toContain('Valid from Dec 1, 2026.')
    wrapper.unmount()
  })

  it('shows the app with the dialog over it while the rest of the API turns the account away', async () => {
    serve(heldBack)
    await router.push('/')
    await router.isReady()
    const wrapper = mount(App, { global: { plugins: [i18n, router] }, attachTo: document.body })

    await vi.waitFor(() => expect(wrapper.find('header').exists()).toBe(true))
    await vi.waitFor(() => expect(wrapper.find('[data-terms-dialog]').exists()).toBe(true))
    await flushPromises()
    expect(wrapper.find('header').exists()).toBe(true)
    wrapper.unmount()
  })
})
