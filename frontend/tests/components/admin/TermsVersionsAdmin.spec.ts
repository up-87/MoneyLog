import { flushPromises, mount } from '@vue/test-utils'
import TermsVersionsAdmin from '@/components/admin/TermsVersionsAdmin.vue'
import { i18n } from '@/i18n'

const apiFetch = vi.hoisted(() => vi.fn())
vi.mock('@/composables/useAuth', () => ({ useAuth: () => ({ apiFetch, apiRequest: vi.fn() }) }))

let announced = false
let drafts = ['de', 'en']
const overview = () => ({
  serverTime: '2026-11-26T23:30:00+01:00',
  zone: 'Europe/Berlin',
  versions: [
    { version: '2027-02-01', mustAccept: false, publishedAt: '2026-11-01T10:00:00+01:00', announcedAt: announced ? '2026-11-26T23:30:00+01:00' : null, languages: ['en'], accepted: 0 },
    { version: '2026-10-30', mustAccept: true, publishedAt: '2026-10-01T10:00:00+02:00', announcedAt: '2026-10-02T09:15:00+02:00', languages: ['en', 'de'], accepted: 7 },
  ],
  // The languages whose terms draft is not still the English one.
  draftLanguages: drafts,
})

async function mountAdmin() {
  const wrapper = mount(TermsVersionsAdmin, { global: { plugins: [i18n] } })
  await flushPromises()
  return wrapper
}

const confirm = (wrapper: Awaited<ReturnType<typeof mountAdmin>>) => wrapper.get('[role="dialog"]').findAll('button').at(-1)!

describe('TermsVersionsAdmin', () => {
  beforeEach(() => {
    i18n.global.locale.value = 'en'
    announced = false
    drafts = ['de', 'en']
    apiFetch.mockReset()
    apiFetch.mockImplementation(async (url: string, options?: RequestInit) => {
      if (url === '/api/admin/terms' && !options?.method) return overview()
      if (url === '/api/admin/terms/2026-10-30/de') return { version: '2026-10-30', language: 'de', text: '# Nutzungsbedingungen\n\nStand {termsDate}' }
      if (options?.method === 'DELETE') return { notified: 2 }
      if (url.endsWith('/announce')) {
        announced = true
        return { recipients: 5 }
      }
      return {}
    })
  })

  it('shows the time of the server in its zone', async () => {
    const wrapper = await mountAdmin()

    expect(wrapper.get('[data-server-time]').text()).toContain('11:30')
    expect(wrapper.text()).toContain('Europe/Berlin')
    expect(wrapper.text()).toContain('00:00 server time')
  })

  it('reads a version in one of its languages without a field to edit', async () => {
    const wrapper = await mountAdmin()
    await wrapper.get('[data-terms-view-version]').setValue('2026-10-30')
    expect(wrapper.findAll('[data-terms-view-language] option').map(option => option.attributes('value'))).toEqual(['en', 'de'])
    await wrapper.get('[data-terms-view-language]').setValue('de')
    await flushPromises()

    expect(wrapper.get('[data-terms-view]').text()).toContain('Nutzungsbedingungen')
    expect(wrapper.get('[data-terms-view]').find('textarea').exists()).toBe(false)
    expect(wrapper.find('textarea').exists()).toBe(false)
  })

  it('publishes a version from a date not before the server\'s today, after asking', async () => {
    const wrapper = await mountAdmin()
    expect(wrapper.get('[data-terms-date]').attributes('min')).toBe('2026-11-26')
    await wrapper.get('[data-terms-date]').setValue('2027-01-01')
    await wrapper.get('[data-terms-must-accept]').setValue(true)
    await wrapper.get('form').trigger('submit')
    const dialog = wrapper.get('[role="dialog"]')
    expect(dialog.text()).toContain('Publish the version of Jan 1, 2027?')
    expect(dialog.text()).toContain('Every account must accept it')
    expect(dialog.text()).not.toContain('in force at once')
    expect(apiFetch).not.toHaveBeenCalledWith('/api/admin/terms', expect.objectContaining({ method: 'POST' }))
    await confirm(wrapper).trigger('click')
    await flushPromises()

    const call = apiFetch.mock.calls.find(([url, options]) => url === '/api/admin/terms' && options?.method === 'POST')!
    expect(JSON.parse(call[1].body)).toEqual({ version: '2027-01-01', mustAccept: true })
  })

  it('warns that a version dated the server\'s today is in force at once and for good', async () => {
    const wrapper = await mountAdmin()
    await wrapper.get('[data-terms-date]').setValue('2026-11-26')
    await wrapper.get('form').trigger('submit')

    const dialog = wrapper.get('[role="dialog"]')
    expect(dialog.text()).toContain('It need not be accepted')
    expect(dialog.text()).toContain('It is dated today: it is in force at once and can no longer be withdrawn.')
    await dialog.findAll('button').at(-2)!.trigger('click')
    expect(wrapper.find('[role="dialog"]').exists()).toBe(false)
    expect(apiFetch).not.toHaveBeenCalledWith('/api/admin/terms', expect.objectContaining({ method: 'POST' }))
  })

  it('withdraws only a version still to come, after asking', async () => {
    const wrapper = await mountAdmin()
    expect(wrapper.findAll('[data-terms-withdraw]')).toHaveLength(1)
    expect(wrapper.get('[data-terms-row="2026-10-30"]').find('[data-terms-withdraw]').exists()).toBe(false)
    await wrapper.get('[data-terms-row="2027-02-01"] [data-terms-withdraw]').trigger('click')
    expect(apiFetch).not.toHaveBeenCalledWith('/api/admin/terms/2027-02-01', expect.anything())
    await confirm(wrapper).trigger('click')
    await flushPromises()

    expect(apiFetch).toHaveBeenCalledWith('/api/admin/terms/2027-02-01', { method: 'DELETE' })
    expect(wrapper.get('[data-terms-status]').text()).toBe('Withdrawn; 2 accounts notified')
  })

  it('adds a translated language only where the version lacks it, after asking', async () => {
    const wrapper = await mountAdmin()
    expect(wrapper.get('[data-terms-row="2026-10-30"]').find('[data-terms-add]').exists()).toBe(false)

    const add = wrapper.get('[data-terms-row="2027-02-01"] [data-terms-add="de"]')
    expect(add.text()).toBe('Add Deutsch')
    await add.trigger('click')
    expect(wrapper.get('[role="dialog"]').text()).toContain('Add Deutsch to the version of Feb 1, 2027?')
    expect(apiFetch).not.toHaveBeenCalledWith('/api/admin/terms/2027-02-01/languages/de', expect.anything())
    await confirm(wrapper).trigger('click')
    await flushPromises()

    expect(apiFetch).toHaveBeenCalledWith('/api/admin/terms/2027-02-01/languages/de', { method: 'POST' })
  })

  it('offers no language whose terms are still the English ones', async () => {
    drafts = ['en']
    const wrapper = await mountAdmin()

    expect(wrapper.find('[data-terms-add]').exists()).toBe(false)
  })

  it('asks before sending the email, and again where it already went out', async () => {
    const wrapper = await mountAdmin()
    await wrapper.get('[data-terms-row="2027-02-01"] [data-terms-announce]').trigger('click')
    expect(apiFetch).not.toHaveBeenCalledWith(expect.stringContaining('/announce'), expect.anything())
    await confirm(wrapper).trigger('click')
    await flushPromises()
    expect(apiFetch).toHaveBeenCalledWith('/api/admin/terms/2027-02-01/announce', { method: 'POST' })

    expect(wrapper.get('[data-terms-row="2027-02-01"] [data-terms-emailed]').text()).toContain('Nov 26, 2026')

    await wrapper.get('[data-terms-row="2026-10-30"] [data-terms-announce]').trigger('click')
    expect(wrapper.get('[role="dialog"]').text()).toContain('Oct 2, 2026')
    expect(wrapper.get('[data-terms-row="2026-10-30"] [data-terms-emailed]').text()).toContain('Oct 2, 2026')
  })
})
