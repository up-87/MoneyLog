import { flushPromises, mount } from '@vue/test-utils'
import ConfirmEmailPage from '@/pages/ConfirmEmailPage.vue'
import { i18n } from '@/i18n'

const apiFetch = vi.hoisted(() => vi.fn())
const isAuthenticated = vi.hoisted(() => ({ __v_isRef: true, value: false }))
vi.mock('@/composables/useAuth', () => ({ useAuth: () => ({ apiFetch, isAuthenticated }) }))

describe('ConfirmEmailPage', () => {
  beforeEach(() => {
    i18n.global.locale.value = 'en'
    apiFetch.mockReset()
    isAuthenticated.value = false
  })

  it('confirms the new address from the link right away and leads to signing in', async () => {
    apiFetch.mockResolvedValue({ email: 'new@example.com' })
    const wrapper = mount(ConfirmEmailPage, { props: { account: 'alice', code: 'ABCD-EFGH' }, global: { plugins: [i18n] } })
    expect(wrapper.find('[data-loading]').exists()).toBe(true)
    await flushPromises()

    expect(apiFetch).toHaveBeenCalledWith('/auth/confirm-email', expect.objectContaining({
      method: 'POST', body: JSON.stringify({ username: 'alice', code: 'ABCD-EFGH' }),
    }))
    expect(wrapper.get('h1').text()).toBe('Email address confirmed')
    expect(wrapper.get('[data-email-confirmed]').text()).toContain('new@example.com')
    expect(wrapper.get('a').attributes('href')).toBe('/')
  })

  it('says why the link did not work and leads a signed-in account to its settings', async () => {
    isAuthenticated.value = true
    apiFetch.mockRejectedValue(new Error('The confirmation code is invalid or has expired.'))
    const wrapper = mount(ConfirmEmailPage, { props: { account: 'alice', code: 'WRONG' }, global: { plugins: [i18n] } })
    await flushPromises()

    expect(wrapper.get('[role="alert"]').text()).toBe('The confirmation code is invalid or has expired.')
    expect(wrapper.get('a').attributes('href')).toBe('/settings')
  })
})
