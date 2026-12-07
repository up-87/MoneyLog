import { mount } from '@vue/test-utils'
import { createI18n } from 'vue-i18n'
import { createMemoryHistory, createRouter } from 'vue-router'
import SettingsMenu from '@/components/layout/SettingsMenu.vue'

function mountMenu(authenticated = true) {
  const i18n = createI18n({
    legacy: false,
    locale: 'en',
    messages: {
      en: {
        settings: 'Settings', language: 'Language',
        themeLight: 'Use light theme', themeDark: 'Use dark theme', signOut: 'Sign out',
        profile: 'Profile', accountSettings: 'Account settings', help: 'Help',
      },
      de: {
        settings: 'Einstellungen', language: 'Sprache',
        themeLight: 'Helles Design verwenden', themeDark: 'Dunkles Design verwenden', signOut: 'Abmelden',
        profile: 'Profil', accountSettings: 'Kontoeinstellungen', help: 'Hilfe',
      },
    },
  })
  const router = createRouter({ history: createMemoryHistory(), routes: [{ path: '/', component: { template: '<div />' } }] })
  return { i18n, wrapper: mount(SettingsMenu, { props: { authenticated }, global: { plugins: [i18n, router] } }) }
}

describe('SettingsMenu', () => {
  beforeEach(() => {
    localStorage.clear()
    document.documentElement.removeAttribute('data-theme')
    vi.stubGlobal('matchMedia', vi.fn(() => ({
      matches: false,
      addEventListener: vi.fn(),
      removeEventListener: vi.fn(),
    })))
    vi.stubGlobal('fetch', vi.fn(async () => new Response(JSON.stringify({ defaultNotesVisibility: 'PRIVATE' }), { status: 200 })))
  })

  afterEach(() => vi.unstubAllGlobals())

  it('groups language, theme, and sign out under the settings icon', async () => {
    const { i18n, wrapper } = mountMenu()

    expect(wrapper.get('summary').attributes('aria-label')).toBe('Settings')
    // The profile first, then the account settings.
    expect(wrapper.findAll('a').slice(0, 2).map(link => [link.attributes('href'), link.text()])).toEqual([['/profile', 'Profile'], ['/settings', 'Account settings']])
    expect(wrapper.text()).toContain('Language')
    expect(wrapper.text()).toContain('Sign out')
    expect(wrapper.find('.language-submenu').exists()).toBe(true)
    // Each language MoneyLog speaks, by its own name and with its flag.
    expect(wrapper.findAll('[data-locale]').map(button => button.text())).toEqual(['English', 'Deutsch'])
    expect(wrapper.find('[data-flag="en"]').attributes('src')).toBeTruthy()
    expect(wrapper.find('[data-flag="de"]').attributes('src')).toBeTruthy()

    await wrapper.get('[data-locale="de"]').trigger('click')
    expect(i18n.global.locale.value).toBe('de')
    expect(localStorage.getItem('locale')).toBe('de')

    await wrapper.findAll('button').find(button => button.text().includes('Dunkles Design'))!.trigger('click')
    expect(document.documentElement.dataset.theme).toBe('dark')

    await wrapper.findAll('button').find(button => button.text() === 'Abmelden')!.trigger('click')
    expect(wrapper.emitted('logout')).toHaveLength(1)
  })

  it('hides sign out for visitors', () => {
    const { wrapper } = mountMenu(false)
    expect(wrapper.text()).not.toContain('Sign out')
  })

  it('closes when the user clicks outside the menu', async () => {
    const { wrapper } = mountMenu()
    const menu = wrapper.get('details')
    menu.element.setAttribute('open', '')

    document.body.dispatchEvent(new PointerEvent('pointerdown', { bubbles: true }))
    await wrapper.vm.$nextTick()

    expect(menu.attributes('open')).toBeUndefined()
  })
})
