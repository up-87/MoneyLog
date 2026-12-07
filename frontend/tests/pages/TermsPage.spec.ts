import { mount } from '@vue/test-utils'
import { createMemoryHistory, createRouter } from 'vue-router'
import TermsPage from '@/pages/TermsPage.vue'
import { i18n } from '@/i18n'

const versions = [
  { version: '2027-01-01', mustAccept: true, publishedAt: '2026-11-20T10:00:00Z', announcedAt: null, languages: ['en'] },
  { version: '2026-10-30', mustAccept: true, publishedAt: '2026-10-01T10:00:00Z', announcedAt: null, languages: ['en', 'de'] },
]
const texts: Record<string, string> = {
  '2026-10-30/de': '# Nutzungsbedingungen\n\nStand: {termsDate}',
  '2026-10-30/en': '# Terms of Service\n\nAs of {termsDate}',
  '2027-01-01/en': '# Terms of Service 2027\n\nAs of {termsDate}',
}

// The server answers the list and each version's text, English where a language is missing.
const serve = (list: unknown[]) => vi.fn(async (url: string) => {
  if (url === '/public/terms') return new Response(JSON.stringify(list), { status: 200 })
  const [, version, language] = url.match(/^\/public\/terms\/([^/]+)\/(\w+)$/) ?? []
  const given = texts[`${version}/${language}`] ? language : 'en'
  const text = texts[`${version}/${given}`]
  return text ? new Response(JSON.stringify({ version, language: given, text }), { status: 200 }) : new Response(null, { status: 404 })
})

let mounted: { unmount(): void } | undefined
const open = async (query = '') => {
  const router = createRouter({ history: createMemoryHistory(), routes: [{ path: '/nutzungsbedingungen', component: { template: '<div/>' } }] })
  await router.push('/nutzungsbedingungen' + query)
  await router.isReady()
  const wrapper = mount(TermsPage, { global: { plugins: [i18n, router] } })
  mounted = wrapper
  return wrapper
}

describe('TermsPage', () => {
  // The clock is pinned, so which version is in force does not depend on the day the tests run.
  beforeEach(() => { vi.useFakeTimers({ toFake: ['Date'] }); vi.setSystemTime(new Date('2026-11-26T12:00:00')) })
  afterEach(() => { mounted?.unmount(); mounted = undefined; vi.useRealTimers(); i18n.global.locale.value = 'en'; vi.unstubAllGlobals() })

  it('shows the version in force in the reader\'s language, announces the coming one and lists both', async () => {
    vi.stubGlobal('fetch', serve(versions))
    i18n.global.locale.value = 'de'
    const wrapper = await open()
    await vi.waitFor(() => expect(wrapper.get('h1').text()).toBe('Nutzungsbedingungen'))

    expect(wrapper.text()).toContain('Stand: 30.10.2026')
    expect(wrapper.get('[data-terms]').attributes('lang')).toBe('de')
    expect(wrapper.get('[data-terms-upcoming]').text()).toContain('01.01.2027')
    expect(wrapper.get('[data-terms-upcoming] a').attributes('href')).toBe('/nutzungsbedingungen?version=2027-01-01')
    expect(wrapper.findAll('[data-terms-versions] a').map(a => a.attributes('href')))
      .toEqual(['/nutzungsbedingungen?version=2027-01-01', '/nutzungsbedingungen?version=2026-10-30'])
  })

  it('names this app alone, or both apps while they share their accounts', async () => {
    texts['2026-10-30/en'] = '# Terms of Service\n\nThese terms apply to the use of {services}.'
    try {
      vi.stubGlobal('fetch', serve(versions))
      const alone = await open()
      await vi.waitFor(() => expect(alone.text()).toContain('These terms apply to the use of MoneyLog.'))
      alone.unmount()

      const serveVersions = serve(versions)
      vi.stubGlobal('fetch', vi.fn(async (url: string) => url === '/public/peer'
        ? Response.json({ enabled: true, peerName: 'MediaLog' })
        : serveVersions(url)))
      const joined = await open()
      await vi.waitFor(() => expect(joined.text()).toContain('These terms apply to the use of MoneyLog and MediaLog.'))
    } finally {
      texts['2026-10-30/en'] = '# Terms of Service\n\nAs of {termsDate}'
    }
  })

  it('shows the version asked for, in English where it lacks the reader\'s language, with its languages', async () => {
    vi.stubGlobal('fetch', serve(versions))
    i18n.global.locale.value = 'de'
    const wrapper = await open('?version=2027-01-01')
    await vi.waitFor(() => expect(wrapper.get('h1').text()).toBe('Terms of Service 2027'))

    expect(wrapper.get('[data-terms]').attributes('lang')).toBe('en')
    expect(wrapper.text()).toContain('As of 01.01.2027')
    expect(wrapper.get('[data-terms-languages]').text()).toContain('EN')
  })

  it('falls back to the draft in the files when the server has no versions', async () => {
    vi.stubGlobal('fetch', serve([]))
    i18n.global.locale.value = 'de'
    const wrapper = await open()
    await vi.waitFor(() => expect(wrapper.get('h1').text()).toBe('Nutzungsbedingungen'))

    expect(wrapper.text()).toContain('Stand: 30.10.2026')
    expect(wrapper.find('[data-terms-versions]').exists()).toBe(false)
  })

  it('shows an error, not the draft, when the text of a version cannot be loaded', async () => {
    vi.stubGlobal('fetch', vi.fn(async (url: string) => url === '/public/terms'
      ? new Response(JSON.stringify(versions), { status: 200 })
      : new Response(null, { status: 500 })))
    i18n.global.locale.value = 'en'
    const wrapper = await open()
    await vi.waitFor(() => expect(wrapper.get('[data-terms-error]').text()).toBe('These terms could not be loaded.'))

    expect(wrapper.find('[data-terms]').exists()).toBe(false)
    expect(wrapper.text()).not.toContain('Terms of Service')
    expect(wrapper.findAll('[data-terms-versions] a')).toHaveLength(2)
  })
})
