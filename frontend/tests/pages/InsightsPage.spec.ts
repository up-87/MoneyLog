import { flushPromises, mount } from '@vue/test-utils'
import { createMemoryHistory, createRouter } from 'vue-router'
import { i18n, loadTexts } from '@/i18n'
import InsightsPage from '@/pages/InsightsPage.vue'

const insights = {
  today: '2026-12-08',
  currency: 'EUR',
  firstDay: '2026-11-01',
  forecast: { from: '2026-12-01', to: '2026-12-31', spent: 300, upcoming: 800, upcomingIncome: 0, dailyPace: 20, projected: 1560, available: 2000, safePerDay: 37.5 },
  days: [{ day: '2026-12-01', spent: 300 }],
  trends: [{ categoryId: null, recent: 300, usual: 100 }],
}
const recurrences = [{ id: 'rent', interval: 'MONTHLY', firstDay: '2026-11-20', nextDay: '2026-12-20', kind: 'EXPENSE', amount: 800, payee: { id: 'p', name: 'Landlord', kind: 'PERSON' } }]
const apiFetch = vi.fn(async (url: string) => {
  if (url === '/api/money/insights') return insights
  if (url === '/api/money/recurrences') return recurrences
  if (url === '/api/money/settings') return { currency: 'EUR' }
  return []
})
vi.mock('@/composables/useAuth', () => ({ useAuth: () => ({ apiFetch, currentUser: { __v_isRef: true, value: 'alice' } }) }))

describe('InsightsPage', () => {
  it('shows the forecast, the year, the changes and the recurring spending', async () => {
    i18n.global.locale.value = 'en'
    await loadTexts('money')
    const router = createRouter({ history: createMemoryHistory(), routes: [{ path: '/:any(.*)*', component: { template: '<span />' } }] })
    const wrapper = mount(InsightsPage, { global: { plugins: [i18n, router] } })
    await flushPromises()

    expect(wrapper.get('[data-projected]').text()).toBe('€1,560.00')
    expect(wrapper.get('[data-safe-per-day]').text()).toContain('€37.50')
    expect(wrapper.get('[data-safe-per-day]').text()).toContain('for the 24 days left')
    expect(wrapper.get('[data-verdict]').text()).toContain('€440.00')
    expect(wrapper.get('[data-day="2026-12-01"]').attributes('data-level')).toBe('1')
    expect(wrapper.find('[data-day="2026-12-09"]').attributes('disabled')).toBeDefined()
    // Since 1 December, a day of spending: seven days without.
    expect(wrapper.get('[data-streak-current]').text()).toContain('7 days')
    expect(wrapper.get('[data-trend="none"]').text()).toContain('+200%')
    expect(wrapper.get('[data-fixed-monthly]').text()).toBe('€800.00')
    expect(wrapper.get('[data-fixed-yearly]').text()).toBe('€9,600.00')
  })
})
