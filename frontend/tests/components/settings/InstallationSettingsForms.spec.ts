import { flushPromises, mount } from '@vue/test-utils'
import MailSettingsForm from '@/components/settings/MailSettingsForm.vue'
import { i18n } from '@/i18n'
import { noticeTexts } from '../../support/notices'

const apiFetch = vi.hoisted(() => vi.fn())
vi.mock('@/composables/useAuth', () => ({ useAuth: () => ({ apiFetch }) }))

const mail = { enabled: false, host: '', port: 587, username: '', password: '', startTls: true, from: '', fromName: 'MoneyLog noreply', linkBaseUrl: 'http://localhost:5175' }

describe('installation settings', () => {
  beforeEach(() => {
    i18n.global.locale.value = 'en'
    apiFetch.mockReset().mockImplementation(async (url: string, options?: RequestInit) => {
      if (options?.body && url !== '/api/admin/settings/mail/test') return JSON.parse(String(options.body))
      if (url === '/api/admin/settings/mail') return mail
      return undefined
    })
  })

  it('shows a saved mail password only as saved, and sends none unless one is typed', async () => {
    apiFetch.mockImplementation(async (_url: string, options?: RequestInit) =>
      options?.body ? JSON.parse(String(options.body)) : { ...mail, username: 'moneylog', passwordSet: true })
    const wrapper = mount(MailSettingsForm, { global: { plugins: [i18n] } })
    await flushPromises()
    const password = wrapper.get('[data-mail-password]')
    expect((password.element as HTMLInputElement).value).toBe('')
    expect(password.attributes('placeholder')).toBe('Saved – leave empty to keep it')

    await wrapper.get('form').trigger('submit')
    await flushPromises()

    const saved = apiFetch.mock.calls.find(([, options]) => options?.method === 'PUT')
    expect(saved?.[0]).toBe('/api/admin/settings/mail')
    expect(JSON.parse(String(saved?.[1]?.body))).toMatchObject({ username: 'moneylog', password: '' })
  })

  it('sends a test email with the values as entered, before saving them', async () => {
    const wrapper = mount(MailSettingsForm, { global: { plugins: [i18n] } })
    await flushPromises()

    await wrapper.get('[data-mail-host]').setValue('smtp.example.test')
    await wrapper.get('[data-mail-from]').setValue('moneylog@example.test')
    expect((wrapper.get('[data-mail-from-name]').element as HTMLInputElement).value).toBe('MoneyLog noreply')
    await wrapper.get('[data-mail-from-name]').setValue('MoneyLog Team')
    await wrapper.get('[data-mail-test]').trigger('click')
    await flushPromises()

    const test = apiFetch.mock.calls.find(([url]) => url === '/api/admin/settings/mail/test')
    expect(JSON.parse(String(test?.[1]?.body))).toMatchObject({ host: 'smtp.example.test', from: 'moneylog@example.test', fromName: 'MoneyLog Team' })
    expect(apiFetch.mock.calls.some(([, options]) => options?.method === 'PUT')).toBe(false)
    expect(noticeTexts().join()).toContain('The test email is on its way.')
  })
})
