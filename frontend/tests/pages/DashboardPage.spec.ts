import { flushPromises, mount } from '@vue/test-utils'
import DashboardPage from '@/pages/DashboardPage.vue'
import { i18n } from '@/i18n'

describe('DashboardPage', () => {
  afterEach(() => {
    i18n.global.locale.value = 'en'
    vi.unstubAllGlobals()
  })

  it('greets once, and not again when one comes back', async () => {
    i18n.global.locale.value = 'de'
    const wrapper = mount(DashboardPage, { props: { username: 'bob' }, global: { plugins: [i18n] } })
    expect(wrapper.get('[data-welcome]').text()).toContain('Willkommen zurück, bob.')
    expect(wrapper.get('[data-welcome]').text()).toContain('Dein MoneyLog')

    wrapper.unmount()
    expect(mount(DashboardPage, { props: { username: 'bob' }, global: { plugins: [i18n] } }).find('[data-welcome]').exists()).toBe(false)
  })

  it('closes the welcome with its × and keeps it closed', async () => {
    const wrapper = mount(DashboardPage, { props: { username: 'carol' }, global: { plugins: [i18n] } })
    expect(wrapper.find('[data-welcome]').exists()).toBe(true)

    await wrapper.get('[data-welcome] [data-banner-close]').trigger('click')
    expect(wrapper.find('[data-welcome]').exists()).toBe(false)
    wrapper.unmount()
    expect(mount(DashboardPage, { props: { username: 'carol' }, global: { plugins: [i18n] } }).find('[data-welcome]').exists()).toBe(false)
  })

  it('warns the administrator and the moderators about what the installation still lacks, for good', async () => {
    const answer = (status: { legalNoticeComplete: boolean; mailEnabled: boolean }) => vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL) =>
      new Response(JSON.stringify(String(input).includes('/api/admin/installation') ? status : {}), { status: 200 })))

    answer({ legalNoticeComplete: false, mailEnabled: false })
    const lacking = mount(DashboardPage, { props: { username: 'admin', managing: true, staff: true }, global: { plugins: [i18n] } })
    await flushPromises()
    expect(lacking.get('[data-welcome]').text()).toContain('You look after this MoneyLog')
    const warnings = lacking.get('[data-installation-warnings]')
    // Apart from the welcome, and without a way to close them.
    expect(lacking.get('[data-welcome]').element.contains(warnings.element)).toBe(false)
    // Above the welcome, so they come first.
    expect(warnings.element.compareDocumentPosition(lacking.get('[data-welcome]').element) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy()
    expect(warnings.find('[data-banner-close]').exists()).toBe(false)
    expect(lacking.get('[data-warning="legal-notice"]').text()).toContain('The legal notice is incomplete.')
    expect(lacking.get('[data-warning="legal-notice"] a').attributes('href')).toBe('/settings')
    expect(lacking.get('[data-warning="mail"]').text()).toContain('Switch it on in the settings')

    // Closing the welcome leaves them.
    await lacking.get('[data-welcome] [data-banner-close]').trigger('click')
    expect(lacking.find('[data-warning="legal-notice"]').exists()).toBe(true)
    lacking.unmount()
    // Coming back without the welcome, they are still there.
    const again = mount(DashboardPage, { props: { username: 'admin', managing: true, staff: true }, global: { plugins: [i18n] } })
    await flushPromises()
    expect(again.find('[data-welcome]').exists()).toBe(false)
    expect(again.find('[data-warning="mail"]').exists()).toBe(true)
    again.unmount()

    // A moderator is warned too, but told who can fix it.
    const moderator = mount(DashboardPage, { props: { username: 'mod', staff: true }, global: { plugins: [i18n] } })
    await flushPromises()
    await vi.waitFor(() => expect(moderator.get('[data-warning="mail"]').text()).toContain('Only the administrator can switch it on.'))
    expect(moderator.find('[data-warning] a').exists()).toBe(false)
    moderator.unmount()

    // Ordinary accounts are not asked.
    const fetchCalls = vi.mocked(fetch).mock.calls.length
    mount(DashboardPage, { props: { username: 'user' }, global: { plugins: [i18n] } }).unmount()
    expect(vi.mocked(fetch).mock.calls.slice(fetchCalls).some(([url]) => String(url).includes('/api/admin/installation'))).toBe(false)

    answer({ legalNoticeComplete: true, mailEnabled: true })
    const complete = mount(DashboardPage, { props: { username: 'admin2', managing: true, staff: true }, global: { plugins: [i18n] } })
    await flushPromises()
    expect(complete.find('[data-warning]').exists()).toBe(false)
  })
})
