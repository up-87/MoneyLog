import { flushPromises, mount } from '@vue/test-utils'
import NotificationMenu from '@/components/layout/NotificationMenu.vue'
import { i18n } from '@/i18n'

const apiFetch = vi.hoisted(() => vi.fn())
vi.mock('@/composables/useAuth', async () => {
  const { ref } = await import('vue')
  const currentUser = ref('someone')
  return { useAuth: () => ({ apiFetch, currentUser }) }
})

const withdrawn = { id: 'withdrawn', type: 'TERMS_WITHDRAWN', subject: '2026-12-01', read: false, createdAt: '2026-11-26T10:00:00Z' }

describe('NotificationMenu', () => {
  beforeEach(() => {
    i18n.global.locale.value = 'en'
    apiFetch.mockReset().mockImplementation(async (url: string) => url === '/api/notifications' ? [withdrawn] : undefined)
  })

  it('counts the unread ones and marks them read once opened', async () => {
    const wrapper = mount(NotificationMenu, { global: { plugins: [i18n] } })
    await flushPromises()
    expect(wrapper.get('[data-notification-count]').text()).toBe('1')

    await wrapper.get('summary').trigger('click')
    await flushPromises()
    expect(apiFetch).toHaveBeenCalledWith('/api/notifications/read', { method: 'POST' })
    expect(wrapper.find('[data-notification-count]').exists()).toBe(false)
    wrapper.unmount()
  })

  it('tells that terms one accepted were withdrawn, with their date, leading to the terms', async () => {
    const wrapper = mount(NotificationMenu, { global: { plugins: [i18n] } })
    await flushPromises()
    await wrapper.get('summary').trigger('click')
    await flushPromises()

    const notice = wrapper.get('[data-terms-withdrawn]')
    expect(notice.text()).toBe('The terms of Dec 1, 2026 you accepted were withdrawn.')
    expect(notice.attributes('href')).toBe('/nutzungsbedingungen')
    wrapper.unmount()
  })

  it('tells that a budget is nearly or wholly spent, naming its category and leading to the month', async () => {
    const dining = { id: 'c-dining', kind: 'EXPENSE', preset: 'DINING', color: 'orange', entries: 3 }
    apiFetch.mockImplementation(async (url: string) => ({
      '/api/notifications': [
        { id: 'b2', type: 'BUDGET_REACHED', subject: '2026-12|100|', read: false, createdAt: '2026-12-20T10:00:00Z' },
        { id: 'b1', type: 'BUDGET_REACHED', subject: '2026-12|80|c-dining', read: false, createdAt: '2026-12-10T10:00:00Z' },
      ],
      '/api/money/settings': { currency: 'EUR' },
      '/api/money/categories': [dining],
      '/api/money/payees': [],
    } as Record<string, unknown>)[url])
    const wrapper = mount(NotificationMenu, { global: { plugins: [i18n] } })
    await flushPromises()

    const [over, near] = wrapper.findAll('[data-budget-reached]')
    expect(over!.text()).toBe('Your budget for December 2026 is used up.')
    expect(near!.text()).toBe('Eating out: 80 % of the budget for December 2026 is spent.')
    expect(near!.attributes('href')).toBe('/overview?span=month&day=2026-12-01')
    wrapper.unmount()
  })

  it('throws the notifications away with the bin', async () => {
    const wrapper = mount(NotificationMenu, { global: { plugins: [i18n] } })
    await flushPromises()

    await wrapper.get('[data-dismiss-notifications]').trigger('click')
    await flushPromises()
    expect(apiFetch).toHaveBeenCalledWith('/api/notifications', { method: 'DELETE' })
    expect(wrapper.find('[data-terms-withdrawn]').exists()).toBe(false)
    expect(wrapper.text()).toContain('No notifications.')
    expect(wrapper.find('[data-dismiss-notifications]').exists()).toBe(false)
    wrapper.unmount()
  })

  it('leaves the notifications unread, without a word, while the server will not mark them', async () => {
    apiFetch.mockImplementation(async (url: string) => {
      if (url === '/api/notifications/read') throw new Error('Please accept the terms of service.')
      return url === '/api/notifications' ? [withdrawn] : undefined
    })
    const wrapper = mount(NotificationMenu, { global: { plugins: [i18n] } })
    await flushPromises()
    await wrapper.get('summary').trigger('click')
    await flushPromises()

    expect(wrapper.get('[data-notification-count]').text()).toBe('1')
    expect(wrapper.find('[role="alert"]').exists()).toBe(false)
    wrapper.unmount()
  })

  it('keeps the notifications, without a word, while the terms wait to be accepted', async () => {
    const { HttpError } = await import('@/lib/httpResponse')
    apiFetch.mockImplementation(async (url: string, options?: RequestInit) => {
      if (url === '/api/notifications' && options?.method === 'DELETE') {
        throw new HttpError('Please accept the terms of service.', 403, { error: 'Please accept the terms of service.', code: 'TERMS_NOT_ACCEPTED' })
      }
      return url === '/api/notifications' ? [{ ...withdrawn, read: true }] : undefined
    })
    const wrapper = mount(NotificationMenu, { global: { plugins: [i18n] } })
    await flushPromises()

    await wrapper.get('[data-dismiss-notifications]').trigger('click')
    await flushPromises()
    expect(apiFetch).toHaveBeenCalledWith('/api/notifications', { method: 'DELETE' })
    expect(wrapper.find('[data-terms-withdrawn]').exists()).toBe(true)
    expect(wrapper.find('[role="alert"]').exists()).toBe(false)
    expect(wrapper.get('[data-dismiss-notifications]').attributes('disabled')).toBeUndefined()
    wrapper.unmount()
  })
})
