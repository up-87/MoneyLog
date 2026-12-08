import { mount } from '@vue/test-utils'
import { i18n } from '@/i18n'
import CategoryDonut from '@/components/money/CategoryDonut.vue'
import { useMoney } from '@/composables/useMoney'

vi.mock('@/composables/useAuth', () => ({ useAuth: () => ({ apiFetch: vi.fn(), currentUser: { __v_isRef: true, value: 'alice' } }) }))

describe('CategoryDonut', () => {
  beforeEach(() => {
    i18n.global.locale.value = 'en'
    useMoney().categories.value = [
      { id: 'food', kind: 'EXPENSE', preset: 'GROCERIES', color: 'blue', entries: 2 },
      { id: 'fun', kind: 'EXPENSE', name: 'Concerts', color: 'violet', entries: 1 },
    ]
  })

  it('names every part with its amount and share, largest first', () => {
    const wrapper = mount(CategoryDonut, {
      props: { currency: 'EUR', totals: [{ categoryId: 'fun', amount: 25, entries: 1 }, { categoryId: 'food', amount: 75, entries: 2 }, { categoryId: null, amount: 0, entries: 0 }] },
      global: { plugins: [i18n] },
    })
    const rows = wrapper.findAll('[data-donut-legend] li').map(row => row.text())
    expect(rows).toEqual(['Groceries€75.0075%', 'Concerts€25.0025%'])
    expect(wrapper.findAll('[data-slice]')).toHaveLength(2)
    expect(wrapper.get('[data-donut-total]').text()).toBe('€100.00')
    expect(wrapper.find('[data-donut-left]').exists()).toBe(false)
  })

  it('weighs the spending against what there was, and says what is left or over', async () => {
    const wrapper = mount(CategoryDonut, {
      props: { currency: 'EUR', available: 400, totals: [{ categoryId: 'food', amount: 100, entries: 2 }] },
      global: { plugins: [i18n] },
    })
    expect(wrapper.get('[data-donut-left]').text()).toBe('€300.00 left')
    // A quarter of the ring: the arc ends at three o'clock.
    expect(wrapper.get('[data-slice="food"]').attributes('d')).toMatch(/^M 100 7 A 93 93 0 0 1 193 100/)

    await wrapper.setProps({ available: 80 })
    expect(wrapper.get('[data-donut-left]').text()).toBe('€20.00 over')
  })

  it('tells which category was chosen', async () => {
    const wrapper = mount(CategoryDonut, {
      props: { currency: 'EUR', totals: [{ categoryId: 'food', amount: 10, entries: 1 }, { categoryId: null, amount: 5, entries: 1 }] },
      global: { plugins: [i18n] },
    })
    await wrapper.get('[data-legend="food"]').trigger('click')
    await wrapper.get('[data-legend="none"]').trigger('click')
    expect(wrapper.emitted('select')).toEqual([['food'], [null]])
  })

  it('draws a whole ring without seams: two circles, no ends', () => {
    const wrapper = mount(CategoryDonut, {
      props: { currency: 'EUR', totals: [{ categoryId: 'food', amount: 100, entries: 2 }] },
      global: { plugins: [i18n] },
    })
    const ring = wrapper.get('[data-slice="food"]')
    expect(ring.attributes('fill-rule')).toBe('evenodd')
    expect(ring.attributes('d')!.match(/M /g)).toHaveLength(2)
    expect(ring.attributes('d')).not.toContain('L ')
  })
})
