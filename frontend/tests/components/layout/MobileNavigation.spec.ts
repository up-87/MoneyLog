import { mount } from '@vue/test-utils'
import { createMemoryHistory, createRouter } from 'vue-router'
import { i18n } from '@/i18n'
import MobileNavigation from '@/components/layout/MobileNavigation.vue'
import { useMoney } from '@/composables/useMoney'

vi.mock('@/composables/useAuth', () => ({ useAuth: () => ({ apiFetch: vi.fn().mockResolvedValue([]), currentUser: { __v_isRef: true, value: 'alice' } }) }))

const target = { template: '<div />' }
async function mountAt(path: string, managing = false) {
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/', name: 'home', component: target },
      { path: '/admin', name: 'admin', component: target },
    ],
  })
  await router.push(path)
  return mount(MobileNavigation, { props: { managing }, global: { plugins: [i18n, router] } })
}

describe('MobileNavigation', () => {
  afterEach(() => { i18n.global.locale.value = 'en' })

  it('leads to the start page, the timeline, the overview, the insights and managing from the bottom of the screen and makes room for itself', async () => {
    i18n.global.locale.value = 'de'
    const wrapper = await mountAt('/')

    expect(wrapper.findAll('[data-tab]').map(tab => tab.text())).toEqual(['Start', 'Zeitleiste', 'Übersicht', 'Einblicke', 'Verwalten'])
    expect(wrapper.get('[aria-current="page"]').attributes('data-tab')).toBe('home')
    expect(document.documentElement.dataset.mobileNavigation).toBe('')
    wrapper.unmount()
    expect(document.documentElement.dataset.mobileNavigation).toBeUndefined()
  })

  it('leads the administrator to the start page and the administration', async () => {
    const wrapper = await mountAt('/admin', true)

    expect(wrapper.findAll('[data-tab]').map(tab => tab.attributes('data-tab'))).toEqual(['home', 'admin'])
    expect(wrapper.get('[aria-current="page"]').attributes('href')).toBe('/admin')
    expect(wrapper.find('[data-mobile-log]').exists()).toBe(false)
    wrapper.unmount()
  })

  it('puts a plus in reach that opens the entry dialog', async () => {
    const { draft, closeEntry } = useMoney()
    const wrapper = await mountAt('/')
    const plus = wrapper.get('[data-mobile-log]')

    await plus.trigger('click')
    expect(draft.value).toEqual({})
    closeEntry()
    expect(plus.classes()).not.toContain('rounded-full')
    expect(plus.classes()).not.toContain('border-4')
    expect(plus.classes()).toContain('bg-primary')
    expect(plus.classes()).toContain('text-primary-foreground')
    expect(plus.classes()).toContain('shadow-[3px_3px_0_var(--hard-shadow)]')
    expect(plus.classes()).not.toContain('-mt-5')
    wrapper.unmount()
  })
})
