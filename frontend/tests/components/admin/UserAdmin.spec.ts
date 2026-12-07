import { flushPromises, mount } from '@vue/test-utils'
import { ref } from 'vue'
import UserAdmin from '@/components/admin/UserAdmin.vue'
import { i18n, loadTexts } from '@/i18n'
import { noticeTexts } from '../../support/notices'

const apiFetch = vi.hoisted(() => vi.fn())
const auth = vi.hoisted(() => ({ currentUser: 'admin', admin: true }))
vi.mock('@/composables/useAuth', () => ({
  useAuth: () => ({ apiFetch, currentUser: ref(auth.currentUser), isAdmin: ref(auth.admin) }),
}))

const accounts = [
  { id: 'a', username: 'admin', role: 'ADMIN', emailVerified: false, createdAt: '2026-10-01T10:00:00Z' },
  { id: 'm', username: 'mod', email: 'mod@example.test', role: 'MODERATOR', emailVerified: true, createdAt: '2026-10-02T10:00:00Z' },
  { id: 'u', username: 'ulla', email: 'ulla@example.test', role: 'USER', emailVerified: false, createdAt: '2026-10-03T10:00:00Z' },
]

describe('UserAdmin', () => {
  beforeEach(async () => {
    await loadTexts('translationAdmin')
    i18n.global.locale.value = 'en'
    apiFetch.mockReset()
    apiFetch.mockImplementation(async (url: string, options?: RequestInit) => {
      if (url === '/api/admin/users') return accounts
      if (url.endsWith('/role')) return { ...accounts[2], role: JSON.parse(String(options?.body)).role }
      return undefined
    })
  })

  it('lets the administrator name moderators and delete accounts, but never the administrator', async () => {
    Object.assign(auth, { currentUser: 'admin', admin: true })
    const wrapper = mount(UserAdmin, { global: { plugins: [i18n] } })
    await flushPromises()

    expect(wrapper.get('[data-user="ulla"]').text()).toContain('unconfirmed')
    expect(wrapper.find('[data-user="admin"] [data-delete-user]').exists()).toBe(false)
    expect(wrapper.find('[data-user="mod"] [data-delete-user]').exists()).toBe(true)

    await wrapper.get('[data-user="ulla"] [data-make-moderator]').trigger('click')
    await flushPromises()
    expect(apiFetch).toHaveBeenCalledWith('/api/admin/users/u/role', expect.objectContaining({ method: 'PUT', body: '{"role":"MODERATOR"}' }))
    expect(wrapper.get('[data-user="ulla"]').text()).toContain('Moderator')

    await wrapper.get('[data-user-search]').setValue('mod@')
    expect(wrapper.findAll('[data-user]').map(row => row.attributes('data-user'))).toEqual(['mod'])
  })

  it('lets moderators delete ordinary accounts only', async () => {
    Object.assign(auth, { currentUser: 'mod', admin: false })
    const wrapper = mount(UserAdmin, { global: { plugins: [i18n] } })
    await flushPromises()

    expect(wrapper.find('[data-make-moderator]').exists()).toBe(false)
    expect(wrapper.find('[data-user="mod"] [data-delete-user]').exists()).toBe(false)
    await wrapper.get('[data-user="ulla"] [data-delete-user]').trigger('click')
    expect(wrapper.get('[role="dialog"]').text()).toContain('Delete ulla?')
    await wrapper.get('[role="dialog"]').findAll('button').at(-1)!.trigger('click')
    await flushPromises()

    expect(JSON.parse(apiFetch.mock.calls.find(([url, options]) => url === '/api/admin/users/u' && options?.method === 'DELETE')![1].body)).toEqual({ sendEmail: false })
    expect(wrapper.find('[data-user="ulla"]').exists()).toBe(false)
    expect(noticeTexts()).toContain('ulla was deleted.')
  })
  it('emails the owner and blocks the address with a pattern edited from it', async () => {
    Object.assign(auth, { currentUser: 'admin', admin: true })
    const wrapper = mount(UserAdmin, { global: { plugins: [i18n] } })
    await flushPromises()

    // An unconfirmed address gets no email, but can be blocked.
    await wrapper.get('[data-user="ulla"] [data-delete-user]').trigger('click')
    expect(wrapper.find('[data-delete-send-email]').exists()).toBe(false)
    await wrapper.get('[data-delete-block]').setValue(true)
    expect((wrapper.get('[data-delete-block-pattern]').element as HTMLInputElement).value).toBe('ulla@example.test')
    await wrapper.get('[data-delete-block-pattern]').setValue('*@example.test')
    await wrapper.get('[role="dialog"]').findAll('button').at(-1)!.trigger('click')
    await flushPromises()
    const ulla = apiFetch.mock.calls.find(([url, options]) => url === '/api/admin/users/u' && options?.method === 'DELETE')!
    expect(JSON.parse(ulla[1].body)).toEqual({ sendEmail: false, blockPattern: '*@example.test' })

    await wrapper.get('[data-user="mod"] [data-delete-user]').trigger('click')
    await wrapper.get('[data-delete-send-email]').setValue(true)
    await wrapper.get('[data-delete-reason]').setValue(' Spam ')
    await wrapper.get('[role="dialog"]').findAll('button').at(-1)!.trigger('click')
    await flushPromises()
    const mod = apiFetch.mock.calls.find(([url, options]) => url === '/api/admin/users/m' && options?.method === 'DELETE')!
    expect(JSON.parse(mod[1].body)).toEqual({ sendEmail: true, reason: 'Spam' })
  })

  it('shows beside each name whether the account accepted the terms, with its last acceptance on hover, and the last sign-in in a column of its own', async () => {
    Object.assign(auth, { currentUser: 'admin', admin: true })
    const withTerms = [
      { ...accounts[0], lastLoginAt: '2026-11-26T08:00:00Z', terms: { state: 'CURRENT', lastAccepted: '2026-10-01' } },
      { ...accounts[1], lastLoginAt: '2026-11-25T09:00:00Z', terms: { state: 'PENDING', lastAccepted: '2026-10-30' } },
      { ...accounts[2], lastLoginAt: null, terms: { state: 'REQUIRED', lastAccepted: null } },
    ]
    apiFetch.mockImplementation(async () => withTerms)
    i18n.global.locale.value = 'de'
    await loadTexts('translationAdmin')
    const wrapper = mount(UserAdmin, { global: { plugins: [i18n] } })
    await flushPromises()

    const icon = (name: string) => wrapper.get(`[data-user="${name}"] [data-terms-state]`)
    expect(wrapper.findAll('[data-terms-state]').map(item => item.attributes('data-terms-state'))).toEqual(['CURRENT', 'PENDING', 'REQUIRED'])
    expect(icon('admin').attributes('aria-label')).toBe('Akzeptiert: 01.10.2026')
    expect(icon('mod').attributes('aria-label')).toBe('Zuletzt akzeptiert: 30.10.2026')
    expect(icon('ulla').attributes('aria-label')).toBe('Zuletzt akzeptiert: nie')
    // The same text in MoneyLog's own tooltip, not the browser's.
    await icon('mod').trigger('focusin')
    expect(document.querySelector('[role="tooltip"]')?.textContent).toBe('Zuletzt akzeptiert: 30.10.2026')
    // The last sign-in has a column of its own.
    expect(wrapper.findAll('th').map(th => th.text())).toContain('Letzte Anmeldung')
    expect(wrapper.findAll('[data-last-sign-in]').map(cell => cell.text().replace('Letzte Anmeldung ', ''))).toEqual(['26.11.2026', '25.11.2026', 'nie'])
    expect(icon('mod').attributes('title')).toBeUndefined()
    await icon('mod').trigger('focusout')
    expect(icon('ulla').classes()).toContain('text-destructive')
  })
})
