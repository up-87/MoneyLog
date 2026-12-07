import { mount } from '@vue/test-utils'
import { createI18n } from 'vue-i18n'
import { createMemoryHistory, createRouter } from 'vue-router'
import ThemeSwitcher from '@/components/layout/ThemeSwitcher.vue'

async function mountAt(path = '/') {
  const i18n = createI18n({
    legacy: false,
    locale: 'en',
    messages: { en: { themeLight: 'Use light theme', themeDark: 'Use dark theme', themeGoodVibes: 'Use good vibes theme' } },
  })
  const target = { template: '<div />' }
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [{ path: '/', name: 'home', component: target }, { path: '/impressum', name: 'legal', component: target }],
  })
  await router.push(path)
  return { router, wrapper: mount(ThemeSwitcher, { global: { plugins: [i18n, router] } }) }
}

describe('ThemeSwitcher', () => {
  let changeListener: ((event: MediaQueryListEvent) => void) | undefined
  const removeEventListener = vi.fn()

  beforeEach(() => {
    localStorage.clear()
    document.documentElement.removeAttribute('data-theme')
    vi.stubGlobal('matchMedia', vi.fn(() => ({
      matches: false,
      addEventListener: vi.fn((_event, listener) => { changeListener = listener }),
      removeEventListener,
    })))
  })

  afterEach(() => vi.unstubAllGlobals())

  it('applies and persists the selected theme', async () => {
    const { wrapper } = await mountAt()

    expect(document.documentElement.dataset.theme).toBe('light')
    await wrapper.get('button').trigger('click')

    expect(document.documentElement.dataset.theme).toBe('dark')
    expect(localStorage.getItem('theme')).toBe('dark')
    expect(wrapper.get('button').attributes('aria-label')).toBe('Use light theme')
  })

  it('starts with a saved theme instead of the system preference', async () => {
    localStorage.setItem('theme', 'dark')

    await mountAt()

    expect(document.documentElement.dataset.theme).toBe('dark')
  })

  it('tracks system changes until the user chooses a theme and removes its listener', async () => {
    const { wrapper } = await mountAt()

    changeListener?.({ matches: true } as MediaQueryListEvent)
    await wrapper.vm.$nextTick()
    expect(document.documentElement.dataset.theme).toBe('dark')

    await wrapper.get('button').trigger('click')
    changeListener?.({ matches: true } as MediaQueryListEvent)
    await wrapper.vm.$nextTick()
    expect(document.documentElement.dataset.theme).toBe('light')

    wrapper.unmount()
    expect(removeEventListener).toHaveBeenCalledWith('change', changeListener)
  })

  it('offers good vibes on the legal notice once the theme was changed there three times', async () => {
    const { wrapper: elsewhere } = await mountAt()
    for (let change = 0; change < 3; change++) await elsewhere.get('button').trigger('click')
    expect(elsewhere.find('[data-good-vibes]').exists()).toBe(false)
    elsewhere.unmount()

    const { router, wrapper } = await mountAt('/impressum')
    await wrapper.get('button').trigger('click')
    await wrapper.get('button').trigger('click')
    expect(wrapper.find('[data-good-vibes]').exists()).toBe(false)
    await wrapper.get('button').trigger('click')

    await wrapper.get('[data-good-vibes]').trigger('click')
    expect(document.documentElement.dataset.theme).toBe('good-vibes')
    expect(localStorage.getItem('theme')).toBe('good-vibes')
    expect(wrapper.find('[data-good-vibes]').exists()).toBe(false)

    await wrapper.get('button').trigger('click')
    expect(wrapper.find('[data-good-vibes]').exists()).toBe(true)
    await router.push('/')
    expect(wrapper.find('[data-good-vibes]').exists()).toBe(false)
  })

  it('starts with a saved good vibes theme', async () => {
    localStorage.setItem('theme', 'good-vibes')

    await mountAt()

    expect(document.documentElement.dataset.theme).toBe('good-vibes')
  })
})
