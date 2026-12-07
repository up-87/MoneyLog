import { flushPromises, mount } from '@vue/test-utils'
import LoginPage from '@/pages/LoginPage.vue'

const auth = vi.hoisted(() => ({
  currentUser: { __v_isRef: true, value: '' },
  isAuthenticated: { __v_isRef: true, value: false },
  login: vi.fn(),
  register: vi.fn(),
  verifyEmail: vi.fn(),
  requestPasswordReset: vi.fn(),
  resetPassword: vi.fn(),
  logout: vi.fn(),
}))

vi.mock('@/composables/useAuth', async importOriginal => ({
  ...await importOriginal<typeof import('@/composables/useAuth')>(),
  useAuth: () => auth,
}))

const { EmailVerificationRequired } = await import('@/composables/useAuth')

/** The dialogs load once opened: waits until one is there. */
async function opened() {
  await vi.dynamicImportSettled()
  await flushPromises()
}

async function mountLoginPage(props: Record<string, unknown> = {}) {
  const { i18n } = await import('@/i18n')
  i18n.global.locale.value = 'en'
  return mount(LoginPage, { props, global: { plugins: [i18n] }, attachTo: document.body })
}

describe('LoginPage', () => {
  beforeEach(() => {
    Object.values(auth).forEach(value => typeof value === 'function' && value.mockReset())
    document.body.innerHTML = ''
  })

  it('submits username and password to the login action', async () => {
    const wrapper = await mountLoginPage()
    const inputs = wrapper.findAll('input')
    await inputs[0].setValue('alice')
    await inputs[1].setValue('secret123')

    await wrapper.get('[data-login-form]').trigger('submit')

    expect(auth.login).toHaveBeenCalledWith({ username: 'alice', password: 'secret123' })
    expect(auth.register).not.toHaveBeenCalled()
  })

  it('signs in with an email address in place of the username', async () => {
    const wrapper = await mountLoginPage()
    const inputs = wrapper.findAll('input')
    await inputs[0].setValue(' alice@example.com ')
    await inputs[1].setValue('secret123')

    await wrapper.get('[data-login-form]').trigger('submit')

    expect(auth.login).toHaveBeenCalledWith({ username: 'alice@example.com', password: 'secret123' })
  })

  it('displays errors returned by the authentication action', async () => {
    auth.login.mockRejectedValue(new Error('Invalid credentials'))
    const wrapper = await mountLoginPage()

    await wrapper.get('[data-login-form]').trigger('submit')
    await vi.waitFor(() => expect(wrapper.get('[role="alert"]').text()).toBe('Invalid credentials'))
  })

  it('in the header shows only the form and the way to an account, its overlays above the whole window', async () => {
    const wrapper = await mountLoginPage({ compact: true })

    expect(wrapper.find('h1').exists()).toBe(false)
    expect(wrapper.text()).not.toContain('Welcome back')
    expect(wrapper.text()).not.toContain('Your media, remembered')
    expect(wrapper.find('[data-login-form]').exists()).toBe(true)
    await wrapper.get('[data-open-register]').trigger('click')
    await opened()
    const dialog = document.querySelector('[role="dialog"]')!
    expect(dialog).not.toBeNull()
    expect(wrapper.element.contains(dialog)).toBe(false)
  })

  it('keeps the sign-in form and registers in a centered dialog', async () => {
    auth.register.mockResolvedValue({ username: 'alice', email: 'alice@example.com', verificationCode: 'ABCD-EFGH' })
    const wrapper = await mountLoginPage()

    await wrapper.get('[data-open-register]').trigger('click')
    await opened()
    expect(wrapper.find('[data-login-form]').exists()).toBe(true)
    const dialog = wrapper.get('[role="dialog"]')
    const inputs = dialog.findAll('input')
    await inputs[0].setValue('alice')
    await inputs[1].setValue('alice@example.com')
    await inputs[2].setValue('secret123')
    await inputs[3].setValue('03/05/1980')
    await inputs[3].trigger('blur')
    await dialog.get('[data-accept-terms]').setValue(true)
    await dialog.get('[data-register-form]').trigger('submit')
    await flushPromises()

    expect(auth.register).toHaveBeenCalledWith({
      username: 'alice', email: 'alice@example.com', password: 'secret123', birthDate: '1980-03-05', gender: 'UNSPECIFIED', acceptedTerms: true,
    })
    expect(dialog.find('input[autocomplete="username"]').exists()).toBe(false)
    expect(wrapper.get('[data-shown-code]').text()).toContain('ABCD-EFGH')

    await wrapper.get('[data-verify-form] input').setValue('abcd-efgh')
    await wrapper.get('[data-verify-form]').trigger('submit')
    expect(auth.verifyEmail).toHaveBeenCalledWith('alice', 'abcd-efgh')
  })

  it('asks for the code when an unconfirmed account signs in', async () => {
    auth.login.mockRejectedValue(new EmailVerificationRequired('Confirm first', { username: 'alice', email: 'alice@example.com' }))
    const wrapper = await mountLoginPage()
    await wrapper.findAll('input')[0].setValue('alice')
    await wrapper.findAll('input')[1].setValue('secret123')

    await wrapper.get('[data-login-form]').trigger('submit')
    await flushPromises()
    await opened()

    expect(wrapper.get('[role="dialog"]').text()).toContain('alice@example.com')
    // Without a code, mail is on: the page shows none.
    expect(wrapper.find('[data-shown-code]').exists()).toBe(false)
    expect(wrapper.find('[data-verify-form]').exists()).toBe(true)
  })

  it('confirms the account of an email link right away', async () => {
    const wrapper = await mountLoginPage({ verifyLink: { account: 'alice', code: 'ABCD-EFGH' } })
    await flushPromises()
    await opened()

    expect(auth.verifyEmail).toHaveBeenCalledWith('alice', 'ABCD-EFGH')
    expect(wrapper.find('[role="dialog"]').exists()).toBe(false)
  })

  it('sends a code for a forgotten password and sets the new one with it', async () => {
    auth.requestPasswordReset.mockResolvedValue({ verificationCode: 'ABCD-EFGH' })
    const wrapper = await mountLoginPage()
    await wrapper.findAll('input')[0].setValue('alice')

    await wrapper.get('[data-open-reset]').trigger('click')
    await opened()
    const dialog = wrapper.get('[data-password-reset]')
    // What was typed into the sign-in form is taken over.
    expect((dialog.get('input').element as HTMLInputElement).value).toBe('alice')
    await dialog.get('[data-reset-request-form]').trigger('submit')
    await flushPromises()

    expect(auth.requestPasswordReset).toHaveBeenCalledWith('alice')
    expect(dialog.get('[data-shown-code]').text()).toContain('ABCD-EFGH')
    const inputs = dialog.findAll('[data-reset-form] input')
    await inputs[0].setValue(' abcd-efgh ')
    await inputs[1].setValue('newpassword1')
    await dialog.get('[data-reset-form]').trigger('submit')
    await flushPromises()

    expect(auth.resetPassword).toHaveBeenCalledWith('alice', 'abcd-efgh', 'newpassword1')
    expect(wrapper.find('[data-password-reset]').exists()).toBe(false)
  })

  it('opens a reset link at choosing the new password and can ask for another code', async () => {
    auth.resetPassword.mockRejectedValue(new Error('The confirmation code is invalid or has expired.'))
    const wrapper = await mountLoginPage({ resetLink: { account: 'alice', code: 'ABCD-EFGH' } })
    await opened()
    const dialog = wrapper.get('[data-password-reset]')
    const inputs = dialog.findAll('[data-reset-form] input')
    expect((inputs[0].element as HTMLInputElement).value).toBe('ABCD-EFGH')

    await inputs[1].setValue('newpassword1')
    await dialog.get('[data-reset-form]').trigger('submit')
    await flushPromises()
    expect(dialog.get('[role="alert"]').text()).toContain('invalid or has expired')

    await dialog.get('[data-reset-again]').trigger('click')
    expect(dialog.find('[data-reset-request-form]').exists()).toBe(true)
    expect((dialog.get('input').element as HTMLInputElement).value).toBe('alice')
  })
})

describe('LoginPage with the real translations', () => {
  it.each(['en', 'de'] as const)('opens the registration dialog in %s', async locale => {
    const { i18n } = await import('@/i18n')
    i18n.global.locale.value = locale
    const wrapper = mount(LoginPage, { global: { plugins: [i18n] } })

    await wrapper.get('[data-open-register]').trigger('click')
    await opened()

    expect(wrapper.get('input[type="email"]').attributes('placeholder')).toMatch(/^\S+@\S+\.\S+$/)
  })
})
