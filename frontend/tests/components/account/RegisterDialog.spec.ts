import { flushPromises, mount } from '@vue/test-utils'
import RegisterDialog from '@/components/account/RegisterDialog.vue'

const auth = vi.hoisted(() => ({
  register: vi.fn(),
  verifyEmail: vi.fn(),
  resendVerification: vi.fn(),
}))

vi.mock('@/composables/useAuth', async importOriginal => ({
  ...await importOriginal<typeof import('@/composables/useAuth')>(),
  useAuth: () => auth,
}))

const sister = vi.hoisted(() => ({ value: { enabled: false } as Record<string, unknown> }))

vi.mock('@/composables/usePeer', async importOriginal => ({
  ...await importOriginal<typeof import('@/composables/usePeer')>(),
  loadPublicPeer: async () => sister.value,
}))

const members = [
  { name: 'MediaLog', url: 'https://medialog.example', termsUrl: 'https://medialog.example/nutzungsbedingungen', privacyUrl: 'https://medialog.example/impressum' },
  { name: 'PlaceLog', url: 'https://placelog.example', termsUrl: 'https://placelog.example/nutzungsbedingungen', privacyUrl: 'https://placelog.example/impressum' },
]

async function fillIn(wrapper: ReturnType<typeof mount>) {
  await wrapper.get('input[autocomplete="username"]').setValue('alice')
  await wrapper.get('input[type="email"]').setValue('alice@example.com')
  await wrapper.get('input[type="password"]').setValue('tricycle-harbor-42')
  await wrapper.get('[data-accept-terms]').setValue(true)
}

describe('RegisterDialog', () => {
  beforeEach(() => {
    Object.values(auth).forEach(value => value.mockReset())
    sister.value = { enabled: false }
    vi.useFakeTimers()
  })
  afterEach(() => vi.useRealTimers())

  it('says nothing of other apps while there is no federation', async () => {
    const { i18n } = await import('@/i18n')
    i18n.global.locale.value = 'en'
    auth.register.mockResolvedValue({ username: 'alice', email: 'alice@example.com' })
    const wrapper = mount(RegisterDialog, { global: { plugins: [i18n] } })
    await flushPromises()
    expect(wrapper.find('[data-federation-note]').exists()).toBe(false)
    expect(wrapper.find('[data-accept-peer-terms]').exists()).toBe(false)
    await fillIn(wrapper)
    await wrapper.get('[data-register-form]').trigger('submit')
    await flushPromises()
    expect(auth.register).toHaveBeenCalledWith(expect.not.objectContaining({ alsoPeer: expect.anything() }))
  })

  it('makes the account in every app of the federation, the other apps\' terms agreed to while they differ', async () => {
    const { i18n } = await import('@/i18n')
    i18n.global.locale.value = 'en'
    sister.value = { enabled: true, peerName: 'MediaLog', members }
    auth.register.mockResolvedValue({ username: 'alice', email: 'alice@example.com' })
    const wrapper = mount(RegisterDialog, { global: { plugins: [i18n] } })
    await flushPromises()
    expect(wrapper.get('[data-federation-note]').text()).toContain('Your account is made in MediaLog and PlaceLog as well')
    // One privacy policy covers every app.
    expect(wrapper.findAll('[data-privacy-link]').map(link => link.attributes('href'))).toEqual(['/impressum#datenschutz'])
    expect(wrapper.find('[data-peer-privacy-link]').exists()).toBe(false)
    expect(wrapper.findAll('[data-peer-terms-link]').map(link => link.attributes('href'))).toEqual(members.map(member => member.termsUrl))
    expect(wrapper.get<HTMLInputElement>('[data-accept-peer-terms]').element.required).toBe(true)

    await fillIn(wrapper)
    await wrapper.get('[data-accept-peer-terms]').setValue(true)
    await wrapper.get('[data-register-form]').trigger('submit')
    await flushPromises()
    expect(auth.register).toHaveBeenCalledWith(expect.objectContaining({ acceptedTerms: true }))
  })

  it('asks for one tick only while every app has the same terms in force', async () => {
    const { i18n } = await import('@/i18n')
    i18n.global.locale.value = 'en'
    sister.value = { enabled: true, peerName: 'MediaLog', sharedTerms: true, members }
    const wrapper = mount(RegisterDialog, { global: { plugins: [i18n] } })
    await flushPromises()
    expect(wrapper.find('[data-accept-peer-terms]').exists()).toBe(false)
    expect(wrapper.find('[data-federation-note]').exists()).toBe(true)
  })

  it('registers with the gender chosen, and with none said if left alone', async () => {
    const { i18n } = await import('@/i18n')
    i18n.global.locale.value = 'en'
    auth.register.mockResolvedValue({ username: 'alice', email: 'alice@example.com' })
    const wrapper = mount(RegisterDialog, { global: { plugins: [i18n] } })
    const gender = wrapper.get<HTMLSelectElement>('[data-register-gender]')
    expect(gender.element.value).toBe('UNSPECIFIED')
    expect(gender.findAll('option').map(option => option.text())).toEqual(['Not specified', 'Male', 'Female', 'Diverse'])

    await wrapper.get('input[autocomplete="username"]').setValue('alice')
    await wrapper.get('input[type="email"]').setValue('alice@example.com')
    await wrapper.get('input[type="password"]').setValue('tricycle-harbor-42')
    await wrapper.get('[data-accept-terms]').setValue(true)
    await gender.setValue('FEMALE')
    await wrapper.get('[data-register-form]').trigger('submit')
    await flushPromises()

    expect(auth.register).toHaveBeenCalledWith(expect.objectContaining({ username: 'alice', gender: 'FEMALE', acceptedTerms: true }))
  })

  it('asks for a new email only once a minute has passed, and waits again after it', async () => {
    const { i18n } = await import('@/i18n')
    i18n.global.locale.value = 'en'
    auth.resendVerification.mockResolvedValue({ verificationCode: 'WXYZ-2345' })
    const wrapper = mount(RegisterDialog, {
      props: { verification: { username: 'alice', email: 'alice@example.com', verificationCode: 'ABCD-EFGH' } },
      global: { plugins: [i18n] },
    })
    const button = wrapper.get('[data-resend-verification]')
    expect(button.attributes('disabled')).toBeDefined()
    expect(button.text()).toBe('Send a new email (60 s)')

    await vi.advanceTimersByTimeAsync(59_000)
    expect(button.attributes('disabled')).toBeDefined()
    await vi.advanceTimersByTimeAsync(1_000)
    expect(button.attributes('disabled')).toBeUndefined()
    expect(button.text()).toBe('Send a new email')

    await button.trigger('click')
    await flushPromises()
    expect(auth.resendVerification).toHaveBeenCalledWith('alice')
    // A development installation answers with the code, which replaces the one shown.
    expect(wrapper.get('[data-shown-code]').text()).toContain('WXYZ-2345')
    expect(wrapper.text()).toContain('A new email is on its way.')
    expect(button.attributes('disabled')).toBeDefined()
  })
})
