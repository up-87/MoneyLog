import { mount } from '@vue/test-utils'
import LegalPage from '@/pages/LegalPage.vue'
import { i18n } from '@/i18n'

const notice = {
  operatorName: 'Erika Mustermann',
  address: 'Musterweg 1\n12345 Musterstadt\nDeutschland',
  contact: ['kontakt', 'example.test'],
  hostingProvider: 'Host GmbH, Hostweg 2, 54321 Hoststadt',
  mailProvider: '',
}

// The notice answers its own address; the pages' texts are not on the server, so the bundled ones show.
const serveNotice = (status: number, body: string) => vi.fn(async (url: string) => url === '/public/legal-notice'
  ? new Response(body, { status })
  : new Response(null, { status: 404 }))

describe('LegalPage', () => {
  afterEach(() => vi.unstubAllGlobals())

  it('shows the legal notice and privacy policy in German, and in English as a translation', async () => {
    vi.stubGlobal('fetch', serveNotice(200, JSON.stringify(notice)))
    i18n.global.locale.value = 'de'
    const wrapper = mount(LegalPage, { global: { plugins: [i18n] } })
    await vi.waitFor(() => expect(wrapper.text()).toContain('Erika Mustermann'))

    expect(wrapper.get('#impressum').text()).toBe('Impressum')
    expect(wrapper.get('#datenschutz').text()).toBe('Datenschutz')
    // Who runs MoneyLog comes from the administrator's settings.
    expect(wrapper.text()).toContain('Erika Mustermann')
    const address = wrapper.get('#impressum + h2 + p + p')
    expect(address.findAll('br')).toHaveLength(2)
    expect(address.text()).toBe('Musterweg 112345 MusterstadtDeutschland')
    expect(wrapper.text()).toContain('Host GmbH, Hostweg 2, 54321 Hoststadt')
    expect(wrapper.text()).not.toContain('Für den Versand nutzt')
    expect(wrapper.text()).toContain('MONEYLOG_REFRESH')
    expect(wrapper.text()).toContain('Benutzernamen, E-Mail-Adresse, Rolle, Bestätigungsstatus, Registrierungsdatum und letzte Anmeldung')
    expect(wrapper.get('a[href^="mailto:"]').attributes('href')).toBe('mailto:kontakt@example.test')

    i18n.global.locale.value = 'en'
    await vi.waitFor(() => expect(wrapper.find('#datenschutz').text()).toBe('Privacy Policy'))
    // The same anchors, so links to the privacy policy work in both languages.
    expect(wrapper.get('#datenschutz').text()).toBe('Privacy Policy')
    expect(wrapper.text()).toContain('the German version prevails')
    expect(wrapper.text()).toContain('new and deleted accounts, role changes and blocked e-mail addresses')
  })

  it('says what is not given yet', async () => {
    vi.stubGlobal('fetch', serveNotice(503, '{}'))
    i18n.global.locale.value = 'en'
    const wrapper = mount(LegalPage, { global: { plugins: [i18n] } })
    await vi.waitFor(() => expect(wrapper.text()).toContain('[not given yet]'))

    expect(wrapper.find('a[href^="mailto:"]').exists()).toBe(false)
  })
})
