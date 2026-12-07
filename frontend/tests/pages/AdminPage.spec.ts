import { flushPromises, mount } from '@vue/test-utils'
import AdminPage from '@/pages/AdminPage.vue'
import { i18n } from '@/i18n'

const apiFetch = vi.hoisted(() => vi.fn())
const isAdmin = vi.hoisted(() => ({ __v_isRef: true, value: true }))
vi.mock('@/composables/useAuth', async () => {
  const { ref } = await import('vue')
  return { useAuth: () => ({ apiFetch, apiRequest: vi.fn(), currentUser: ref('admin'), isAdmin }) }
})

describe('AdminPage', () => {
  beforeEach(() => {
    i18n.global.locale.value = 'en'
    apiFetch.mockReset().mockImplementation(async (url: string) => {
      if (url === '/api/admin/users') return []
      if (url === '/api/admin/email-blocks') return []
      if (url.startsWith('/api/admin/activity')) return { items: [], totalPages: 1 }
      return undefined
    })
  })

  it('names the topic shown in its menu, which closes once another is chosen', async () => {
    const wrapper = mount(AdminPage, { global: { plugins: [i18n] } })
    await flushPromises()
    expect(wrapper.get('[data-admin-topic]').text()).toBe('Users')
    const menu = wrapper.get<HTMLDetailsElement>('[data-admin-topics]')
    menu.element.open = true

    await wrapper.get('[data-admin-topic-option="BLOCKLIST"]').trigger('click')
    await flushPromises()

    expect(wrapper.get('[data-admin-topic]').text()).toBe('Blocked emails')
    expect(wrapper.get('[data-admin-topic-option="BLOCKLIST"]').attributes('aria-selected')).toBe('true')
    expect(menu.element.open).toBe(false)
    expect(apiFetch).toHaveBeenCalledWith('/api/admin/email-blocks')
  })

  it('offers the accounts, the log and the blocked addresses, and the languages to the administrator only', async () => {
    const topics = async () => {
      const wrapper = mount(AdminPage, { global: { plugins: [i18n] } })
      await flushPromises()
      return wrapper.findAll('[data-admin-topic-option]').map(option => option.attributes('data-admin-topic-option'))
    }
    expect(await topics()).toEqual(['USERS', 'LOG', 'BLOCKLIST', 'TRANSLATIONS'])

    isAdmin.value = false
    try {
      expect(await topics()).toEqual(['USERS', 'LOG', 'BLOCKLIST'])
    } finally {
      isAdmin.value = true
    }
  })
})
