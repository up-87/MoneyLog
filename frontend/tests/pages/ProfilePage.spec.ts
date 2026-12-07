import { flushPromises, mount } from '@vue/test-utils'
import ProfilePage from '@/pages/ProfilePage.vue'
import { i18n } from '@/i18n'
import { noticeTexts } from '../support/notices'

const apiFetch = vi.hoisted(() => vi.fn())
vi.mock('@/composables/useAuth', () => ({ useAuth: () => ({ apiFetch }) }))

describe('ProfilePage', () => {
  beforeEach(() => {
    i18n.global.locale.value = 'en'
    apiFetch.mockReset().mockImplementation(async (url: string, options?: RequestInit) => {
      if (url === '/api/participants' || url === '/api/audiences') return []
      return options?.body ? JSON.parse(String(options.body)) : { birthDate: '1990-05-12', gender: 'UNSPECIFIED', country: 'DE' }
    })
  })

  it('shows the personal details as saved', async () => {
    const wrapper = mount(ProfilePage, { props: { username: 'alice' }, global: { plugins: [i18n] } })
    await flushPromises()

    expect(wrapper.get('h1').text()).toBe('Your profile')
    expect(wrapper.text()).toContain('alice')
    expect((wrapper.get('[data-testid="personal-profile"] select').element as HTMLSelectElement).value).toBe('UNSPECIFIED')
    expect((wrapper.get('#profile-country').element as HTMLInputElement).value).toBe('Germany')
    expect(apiFetch).toHaveBeenCalledWith('/api/profile')
  })

  it('saves a change at once, with the other details as they are', async () => {
    const wrapper = mount(ProfilePage, { props: { username: 'alice' }, global: { plugins: [i18n] } })
    await flushPromises()

    await wrapper.get('[data-testid="personal-profile"] select').setValue('FEMALE')
    await flushPromises()

    const saved = apiFetch.mock.calls.find(([, options]) => options?.method === 'PUT')
    expect(saved?.[0]).toBe('/api/profile')
    expect(JSON.parse(String(saved?.[1]?.body))).toEqual({ birthDate: '1990-05-12', gender: 'FEMALE', country: 'DE' })
    expect(noticeTexts().join()).toContain('Profile updated.')
  })

  it('shows what went wrong in the form', async () => {
    apiFetch.mockImplementation(async (url: string, options?: RequestInit) => {
      if (url === '/api/participants' || url === '/api/audiences') return []
      if (options?.body) throw new Error('Birth date must not be in the future.')
      return { gender: 'UNSPECIFIED' }
    })
    const wrapper = mount(ProfilePage, { props: { username: 'alice' }, global: { plugins: [i18n] } })
    await flushPromises()

    await wrapper.get('[data-testid="personal-profile"] select').setValue('MALE')
    await flushPromises()

    expect(wrapper.get('[data-testid="personal-profile"] [role="alert"]').text()).toBe('Birth date must not be in the future.')
  })
})
