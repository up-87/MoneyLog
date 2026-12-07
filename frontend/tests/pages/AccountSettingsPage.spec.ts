import { flushPromises, mount } from '@vue/test-utils'
import AccountSettingsPage from '@/pages/AccountSettingsPage.vue'
import { i18n } from '@/i18n'
import { noticeTexts } from '../support/notices'

const apiFetch = vi.hoisted(() => vi.fn())
const deleteAccount = vi.hoisted(() => vi.fn())
const changeUsername = vi.hoisted(() => vi.fn())
const isAdmin = vi.hoisted(() => ({ __v_isRef: true, value: false }))
vi.mock('@/composables/useAuth', async () => {
  const { ref } = await import('vue')
  return { useAuth: () => ({ apiFetch, deleteAccount, changeUsername, currentUser: ref('alice'), isAdmin }) }
})

describe('AccountSettingsPage', () => {
  const changePassword = vi.fn()

  beforeEach(() => {
    i18n.global.locale.value = 'en'
    changePassword.mockReset().mockResolvedValue(undefined)
    deleteAccount.mockReset()
    apiFetch.mockReset().mockResolvedValue({ email: 'alice@example.com', pendingEmail: null })
  })

  /** Mounts the page with every accordion section opened, as a user would before editing. */
  async function confirmDelete(wrapper: Awaited<ReturnType<typeof mountSettings>>) {
    const question = wrapper.get('[role="dialog"]')
    expect(question.text()).toContain('Delete account?')
    await question.findAll('button').find(choice => choice.text() === 'Delete account')!.trigger('click')
    await flushPromises()
  }

  async function mountSettings() {
    const wrapper = mount(AccountSettingsPage, {
      props: { changePassword },
      global: { plugins: [i18n] },
      attachTo: document.body,
    })
    await flushPromises()
    for (const trigger of wrapper.findAll('button[aria-expanded]')) await trigger.trigger('click')
    await flushPromises()
    return wrapper
  }

  it('shows every section collapsed until it is opened', async () => {
    const wrapper = mount(AccountSettingsPage, { props: { changePassword }, global: { plugins: [i18n] } })
    await flushPromises()

    const triggers = wrapper.findAll('button[aria-expanded]')
    expect(triggers.map(trigger => trigger.text())).toEqual([
      expect.stringContaining('Change username'),
      expect.stringContaining('Change email address'), expect.stringContaining('Update password'),
      expect.stringContaining('Delete account'),
    ])
    expect(triggers.every(trigger => trigger.attributes('aria-expanded') === 'false')).toBe(true)
    expect(wrapper.find('[data-testid="username-settings"]').exists()).toBe(false)

    await triggers[2]!.trigger('click')
    expect(wrapper.find('[data-testid="password-settings"]').exists()).toBe(true)
    expect(wrapper.find('[data-testid="username-settings"]').exists()).toBe(false)
  })

  it('shows feedback inside the section that caused it', async () => {
    const wrapper = await mountSettings()
    await wrapper.get('[data-testid="password-settings"]').trigger('submit')

    const alert = wrapper.get('[role="alert"]')
    expect(wrapper.get('[data-testid="password-settings"]').element.contains(alert.element)).toBe(true)
  })

  it('contains the username, the email address, the password and deleting the account', async () => {
    const wrapper = await mountSettings()

    expect(wrapper.get('h1').text()).toBe('Settings')
    expect(wrapper.text()).toContain('Change username')
    expect(wrapper.text()).toContain('Change email address')
    expect(wrapper.text()).toContain('Update password')
    expect(wrapper.text()).toContain('Delete account')
  })

  it('offers the administrator its email address, its password and the installation, the password open right away', async () => {
    isAdmin.value = true
    apiFetch.mockClear()
    try {
      const wrapper = mount(AccountSettingsPage, { props: { changePassword }, global: { plugins: [i18n] }, attachTo: document.body })
      await flushPromises()
      expect(wrapper.findAll('button[aria-expanded]').map(trigger => trigger.text())).toEqual([
        expect.stringContaining('Change email address'), expect.stringContaining('Legal notice'),
        expect.stringContaining('Sending emails'), expect.stringContaining('Update password'),
      ])
      expect(wrapper.find('[data-testid="password-settings"]').exists()).toBe(true)
      expect(wrapper.text()).not.toContain('Change username')
      expect(wrapper.text()).not.toContain('Delete account')
      // Of its account it reads only the address.
      expect(apiFetch.mock.calls.map(([url]) => url)).toEqual(['/api/account/email'])
      wrapper.unmount()
    } finally {
      isAdmin.value = false
    }
  })

  it('changes the username after confirming the password', async () => {
    changeUsername.mockReset().mockResolvedValue(undefined)
    const wrapper = await mountSettings()
    const form = wrapper.get('[data-testid="username-settings"]')
    expect(wrapper.text()).toContain('You are signed in as alice.')

    const inputs = form.findAll('input')
    await inputs[0].setValue(' bob ')
    await inputs[1].setValue('secret123')
    await form.trigger('submit')
    await flushPromises()

    expect(changeUsername).toHaveBeenCalledWith({ username: 'bob', password: 'secret123' })
    expect(noticeTexts().join()).toContain('Your username is now')
  })

  it('changes the email address once the code sent to the new one is confirmed', async () => {
    let current: Record<string, unknown> = { email: 'alice@example.com', pendingEmail: null }
    apiFetch.mockImplementation(async (url: string, options?: RequestInit) => {
      if (url === '/api/account/email' && options?.method === 'PUT') {
        current = { email: 'alice@example.com', pendingEmail: 'new@example.com', verificationCode: 'ABCD-EFGH' }
      } else if (url === '/api/account/email/confirmation') {
        current = { email: 'new@example.com', pendingEmail: null }
      }
      return current
    })
    const wrapper = await mountSettings()
    expect(wrapper.text()).toContain('Currently alice@example.com')

    const form = wrapper.get('[data-testid="email-settings"]')
    const inputs = form.findAll('input')
    await inputs[0].setValue(' new@example.com ')
    await inputs[1].setValue('secret123')
    await form.trigger('submit')
    await flushPromises()

    expect(apiFetch).toHaveBeenCalledWith('/api/account/email', expect.objectContaining({
      method: 'PUT', body: JSON.stringify({ email: 'new@example.com', password: 'secret123' }),
    }))
    // While mail is switched off, the code is shown to be typed in, as when registering.
    const confirmation = wrapper.get('[data-testid="email-confirmation"]')
    expect(confirmation.text()).toContain('Confirm new@example.com')
    expect(confirmation.get('[data-shown-code]').text()).toContain('ABCD-EFGH')
    await confirmation.get('input').setValue('abcd-efgh')
    await confirmation.trigger('submit')
    await flushPromises()

    expect(apiFetch).toHaveBeenCalledWith('/api/account/email/confirmation', expect.objectContaining({
      method: 'POST', body: JSON.stringify({ code: 'abcd-efgh' }),
    }))
    expect(noticeTexts().join()).toContain('Your email address is now new@example.com.')
    expect(wrapper.text()).toContain('Currently new@example.com')
    expect(wrapper.find('[data-testid="email-settings"]').exists()).toBe(true)
  })

  it('gives up a change of the email address that waits for its code', async () => {
    apiFetch.mockImplementation(async (url: string, options?: RequestInit) => {
      if (url === '/api/account/email') return { email: 'alice@example.com', pendingEmail: 'new@example.com' }
      if (url === '/api/account/email/pending' && options?.method === 'DELETE') return { email: 'alice@example.com', pendingEmail: null }
      return undefined
    })
    const wrapper = await mountSettings()
    const confirmation = wrapper.get('[data-testid="email-confirmation"]')
    // A code sent by email is not shown.
    expect(confirmation.find('[data-shown-code]').exists()).toBe(false)

    await wrapper.get('[data-cancel-email-change]').trigger('click')
    await flushPromises()

    expect(wrapper.find('[data-testid="email-confirmation"]').exists()).toBe(false)
    expect(wrapper.find('[data-testid="email-settings"]').exists()).toBe(true)
  })

  it('validates and submits password changes', async () => {
    const wrapper = await mountSettings()
    const form = wrapper.get('[data-testid="password-settings"]')
    const inputs = form.findAll('input')
    await inputs[0].setValue('old-password')
    await inputs[1].setValue('new-password')
    await inputs[2].setValue('different-password')
    await form.trigger('submit')
    expect(wrapper.get('[role="alert"]').text()).toContain('do not match')

    await inputs[2].setValue('new-password')
    await form.trigger('submit')
    expect(changePassword).toHaveBeenCalledWith({
      currentPassword: 'old-password',
      newPassword: 'new-password',
    })
  })

  it('deletes the account with the password once asked', async () => {
    deleteAccount.mockResolvedValue(undefined)
    const assign = vi.fn()
    vi.stubGlobal('location', { ...window.location, assign })
    try {
      const wrapper = await mountSettings()
      const form = wrapper.get('[data-testid="delete-account"]')
      await form.get('input').setValue('secret123')
      await form.trigger('submit')
      expect(deleteAccount).not.toHaveBeenCalled()

      await confirmDelete(wrapper)
      expect(deleteAccount).toHaveBeenCalledWith('secret123')
      expect(assign).toHaveBeenCalledWith('/')
      wrapper.unmount()
    } finally {
      vi.unstubAllGlobals()
    }
  })

  it('says that the account goes in every app it is kept in', async () => {
    deleteAccount.mockResolvedValue(undefined)
    apiFetch.mockImplementation(async (url: string) =>
      url === '/api/peer'
        ? { enabled: true, members: [{ name: 'MediaLog', url: '', status: 'ACTIVE' }, { name: 'PlaceLog', url: '', status: 'ACTIVE' }] }
        : { email: 'alice@example.com', pendingEmail: null })
    vi.stubGlobal('location', { ...window.location, assign: vi.fn() })
    try {
      const wrapper = await mountSettings()
      const form = wrapper.get('[data-testid="delete-account"]')
      expect(form.get('[data-delete-everywhere]').text()).toContain('MediaLog, PlaceLog')
      await form.get('input[type="password"]').setValue('secret123')
      await form.trigger('submit')
      await confirmDelete(wrapper)
      expect(deleteAccount).toHaveBeenCalledWith('secret123')
      wrapper.unmount()
    } finally {
      vi.unstubAllGlobals()
    }
  })
})
