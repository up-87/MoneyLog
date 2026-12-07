import { flushPromises, mount } from '@vue/test-utils'
import SetupPage from '@/pages/SetupPage.vue'
import { i18n } from '@/i18n'

const completeSetup = vi.hoisted(() => vi.fn())
const verifyEmail = vi.hoisted(() => vi.fn())
vi.mock('@/composables/useAuth', () => ({ useAuth: () => ({ completeSetup, verifyEmail, register: vi.fn() }) }))

describe('SetupPage', () => {
  beforeEach(() => {
    i18n.global.locale.value = 'en'
    completeSetup.mockReset().mockResolvedValue({ username: 'admin', email: 'owner@example.com', verificationCode: 'ABCD-EFGH' })
    verifyEmail.mockReset().mockResolvedValue(undefined)
  })

  it('sets the administrator up with an email address that is then confirmed like a new account', async () => {
    const wrapper = mount(SetupPage, { global: { plugins: [i18n] }, attachTo: document.body })
    const inputs = wrapper.findAll('[data-setup] input')
    await inputs[1]!.setValue(' owner@example.com ')
    await inputs[2]!.setValue('administrator-password')
    await inputs[3]!.setValue('administrator-password')
    await wrapper.get('[data-setup] form').trigger('submit')
    await flushPromises()

    expect(completeSetup).toHaveBeenCalledWith({ password: 'administrator-password', email: 'owner@example.com' })
    // While mail is switched off, the code is shown to be typed in.
    expect(document.body.querySelector('[data-shown-code]')?.textContent).toContain('ABCD-EFGH')
    await wrapper.get('[data-verify-form] input').setValue('ABCD-EFGH')
    await wrapper.get('[data-verify-form]').trigger('submit')
    await flushPromises()

    expect(verifyEmail).toHaveBeenCalledWith('admin', 'ABCD-EFGH')
    expect(wrapper.emitted('done')).toHaveLength(1)
    wrapper.unmount()
  })

  it('is done at once where the setup signed the administrator in, as MoneyLog cannot send emails yet', async () => {
    completeSetup.mockResolvedValue(undefined)
    const wrapper = mount(SetupPage, { global: { plugins: [i18n] }, attachTo: document.body })
    const inputs = wrapper.findAll('[data-setup] input')
    await inputs[1]!.setValue('owner@example.com')
    await inputs[2]!.setValue('administrator-password')
    await inputs[3]!.setValue('administrator-password')
    await wrapper.get('[data-setup] form').trigger('submit')
    await flushPromises()

    expect(document.body.querySelector('[data-verify-form]')).toBeNull()
    expect(wrapper.emitted('done')).toHaveLength(1)
    wrapper.unmount()
  })

  it('asks for the password twice', async () => {
    const wrapper = mount(SetupPage, { global: { plugins: [i18n] } })
    const inputs = wrapper.findAll('[data-setup] input')
    await inputs[1]!.setValue('owner@example.com')
    await inputs[2]!.setValue('administrator-password')
    await inputs[3]!.setValue('something-else')
    await wrapper.get('[data-setup] form').trigger('submit')

    expect(completeSetup).not.toHaveBeenCalled()
    expect(wrapper.get('[role="alert"]').text()).toBe('The new passwords do not match.')
  })
})
