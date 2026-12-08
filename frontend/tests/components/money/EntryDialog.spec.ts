import { flushPromises, mount } from '@vue/test-utils'
import { i18n } from '@/i18n'
import EntryDialog from '@/components/money/EntryDialog.vue'
import { useMoney } from '@/composables/useMoney'
import type { Category, Payee } from '@/lib/money'

const categories: Category[] = [
  { id: 'food', kind: 'EXPENSE', preset: 'GROCERIES', color: 'blue', entries: 3 },
  { id: 'out', kind: 'EXPENSE', preset: 'DINING', color: 'orange', entries: 1 },
  { id: 'salary', kind: 'INCOME', preset: 'SALARY', color: 'green', entries: 0 },
]
const payees: Payee[] = [
  { id: 'market', name: 'Corner Market', kind: 'STORE', categoryId: 'food', entries: 3, spent: 40 },
  { id: 'pizza', name: 'Pizzeria Roma', kind: 'RESTAURANT', categoryId: 'out', entries: 1, spent: 12 },
]

const apiFetch = vi.hoisted(() => vi.fn())
vi.mock('@/composables/useAuth', () => ({ useAuth: () => ({ apiFetch, currentUser: { __v_isRef: true, value: 'alice' } }) }))

/** The visits in PlaceLog on any day: one going on, and one done. */
const visits = vi.hoisted(() => ({ value: { available: true, url: 'https://placelog.example', visits: [] as unknown[] } }))

function answer(url: string, init?: RequestInit): unknown {
  if (url.startsWith('/api/money/visits?')) return visits.value
  if (url === '/api/money/settings') return { currency: 'EUR', defaultPayment: 'CARD' }
  if (url === '/api/money/categories') return categories
  if (url === '/api/money/payees') return payees
  if (init?.method === 'POST' || init?.method === 'PUT') return {}
  return []
}

async function open(start = {}) {
  const money = useMoney()
  await money.load(true)
  money.openEntry(start)
  const wrapper = mount(EntryDialog, { global: { plugins: [i18n] }, attachTo: document.body })
  await flushPromises()
  return { wrapper, money }
}

function sent() {
  const call = apiFetch.mock.calls.find(([, init]) => init?.method === 'POST' || init?.method === 'PUT')
  return call && { url: call[0] as string, method: call[1].method as string, body: JSON.parse(call[1].body as string) }
}

describe('EntryDialog', () => {
  beforeEach(() => {
    visits.value = { available: false, url: '', visits: [] }
    i18n.global.locale.value = 'en'
    apiFetch.mockReset()
    apiFetch.mockImplementation(async (url: string, init?: RequestInit) => answer(url, init))
  })

  it('logs spending at a payee it suggests, taking the payee’s category', async () => {
    const { wrapper, money } = await open()
    await wrapper.get('[data-field="amount"]').setValue('12,40')
    await wrapper.get('[data-field="payee"]').setValue('corner')
    await wrapper.get('[data-field="payee"]').trigger('focus')
    const suggestion = wrapper.get('[data-payee-suggestions] button')
    expect(suggestion.text()).toContain('Corner Market')
    await suggestion.trigger('mousedown')

    expect(wrapper.get('[data-open="category"]').text()).toContain('Groceries')
    await wrapper.get('[data-open="category"]').trigger('click')
    expect(wrapper.get('[data-category="food"]').attributes('aria-pressed')).toBe('true')
    await wrapper.get('[data-entry-form]').trigger('submit')
    await flushPromises()

    expect(sent()).toMatchObject({ url: '/api/money/entries', method: 'POST', body: { kind: 'EXPENSE', amount: 12.4, payeeId: 'market', categoryId: 'food', payment: 'CARD' } })
    expect(money.draft.value).toBeUndefined()
    wrapper.unmount()
  })

  it('adds a payee it does not know yet, with what is behind the icons', async () => {
    const { wrapper } = await open()
    await wrapper.get('[data-field="amount"]').setValue('80')
    await wrapper.get('[data-field="payee"]').setValue('Bike Shop')
    expect(wrapper.find('[data-payments]').exists()).toBe(false)
    await wrapper.get('[data-open="payment"]').trigger('click')
    await wrapper.get('[data-payment="CASH"]').trigger('click')
    expect(wrapper.find('[data-payments]').exists()).toBe(false)
    expect(wrapper.get('[data-open="payment"]').text()).toBe('Cash')
    await wrapper.get('[data-open="repeat"]').trigger('click')
    await wrapper.get('[data-repeat="MONTHLY"]').trigger('click')
    await wrapper.get('[data-open="note"]').trigger('click')
    await wrapper.get('[data-field="note"]').setValue('New tyres')
    await wrapper.get('[data-entry-form]').trigger('submit')
    await flushPromises()

    expect(sent()!.body).toMatchObject({ payeeName: 'Bike Shop', payment: 'CASH', repeat: 'MONTHLY', note: 'New tyres' })
    expect(sent()!.body.payeeId).toBeUndefined()
    wrapper.unmount()
  })

  it('offers only the categories of the kind chosen and refuses an amount it cannot read', async () => {
    const { wrapper } = await open({ kind: 'INCOME' })
    await wrapper.get('[data-open="category"]').trigger('click')
    expect(wrapper.findAll('[data-category]').map(button => button.attributes('data-category'))).toEqual(['salary'])
    await wrapper.get('[data-kind="EXPENSE"]').trigger('click')
    expect(wrapper.findAll('[data-category]').map(button => button.attributes('data-category'))).toEqual(['food', 'out'])

    await wrapper.get('[data-field="amount"]').setValue('lots')
    await wrapper.get('[data-entry-form]').trigger('submit')
    await flushPromises()
    expect(wrapper.get('[role="alert"]').text()).toContain('Enter an amount above zero')
    expect(sent()).toBeUndefined()
    wrapper.unmount()
  })

  it('changes an entry, keeping its category over its payee’s', async () => {
    const entry = { id: 'e1', kind: 'EXPENSE' as const, day: '2026-03-02', amount: 9.5, payee: { id: 'market', name: 'Corner Market', kind: 'STORE' as const }, categoryId: 'out' }
    const { wrapper } = await open({ entry })
    expect((wrapper.get('[data-field="amount"]').element as HTMLInputElement).value).toBe('9.50')
    await wrapper.get('[data-open="category"]').trigger('click')
    expect(wrapper.get('[data-category="out"]').attributes('aria-pressed')).toBe('true')
    expect(wrapper.find('[data-open="repeat"]').exists()).toBe(false)
    await wrapper.get('[data-entry-form]').trigger('submit')
    await flushPromises()

    // An entry without a way to pay keeps none; the usual one is for new entries.
    expect(sent()).toMatchObject({ url: '/api/money/entries/e1', method: 'PUT', body: { amount: 9.5, payeeId: 'market', categoryId: 'out', day: '2026-03-02' } })
    expect(sent()!.body.payment).toBeUndefined()
    wrapper.unmount()
  })

  it('links a new entry to the visit going on, which can be changed or removed', async () => {
    visits.value = {
      available: true,
      url: 'https://placelog.example',
      visits: [
        { id: 'park', path: '/parks/visits/k7f3q2xm-phantasialand-2026-08-14', placeName: 'Phantasialand', city: 'Brühl', country: 'DE', status: 'ACTIVE', startsOn: '2026-08-14' },
        { id: 'fair', path: '/parks/visits/aaaa-kirmes', placeName: 'Kirmes', city: 'Herne', country: 'DE', status: 'DONE', startsOn: '2026-08-14' },
      ],
    }
    const { wrapper } = await open()
    expect(wrapper.get('[data-open="visit"]').text()).toBe('Phantasialand')
    await wrapper.get('[data-open="visit"]').trigger('click')
    const select = wrapper.get<HTMLSelectElement>('[data-field="visit"]')
    expect(select.element.value).toBe('park')
    expect(wrapper.get('[data-visit-link]').attributes('href')).toBe('https://placelog.example/parks/visits/k7f3q2xm-phantasialand-2026-08-14')
    expect(wrapper.find('[data-visit-suggested]').exists()).toBe(true)
    await wrapper.get('[data-field="amount"]').setValue('12')
    await wrapper.get('[data-entry-form]').trigger('submit')
    await flushPromises()
    expect(sent()!.body.visitId).toBe('park')
    wrapper.unmount()

    apiFetch.mockClear()
    const again = await open()
    await again.wrapper.get('[data-open="visit"]').trigger('click')
    await again.wrapper.get('[data-field="visit"]').setValue('')
    await again.wrapper.get('[data-field="amount"]').setValue('12')
    await again.wrapper.get('[data-entry-form]').trigger('submit')
    await flushPromises()
    expect(sent()!.body.visitId).toBeUndefined()
    again.wrapper.unmount()
  })

  it('says nothing of visits without PlaceLog', async () => {
    const { wrapper } = await open()
    expect(wrapper.find('[data-open="visit"]').exists()).toBe(false)
    wrapper.unmount()
  })
})
