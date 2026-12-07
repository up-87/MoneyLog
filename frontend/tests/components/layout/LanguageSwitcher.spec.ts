import { mount } from '@vue/test-utils'
import { createI18n } from 'vue-i18n'
import LanguageSwitcher from '@/components/layout/LanguageSwitcher.vue'

describe('LanguageSwitcher', () => {
  afterEach(() => localStorage.clear())

  it('applies and persists the selected language', async () => {
    const i18n = createI18n({
      legacy: false,
      locale: 'en',
      messages: {
        en: { language: 'Language' },
        de: { language: 'Sprache' },
      },
    })
    const wrapper = mount(LanguageSwitcher, { global: { plugins: [i18n] } })

    await wrapper.findAll('.language-popover button')[1].trigger('click')

    expect(i18n.global.locale.value).toBe('de')
    expect(document.documentElement.lang).toBe('de')
    expect(localStorage.getItem('locale')).toBe('de')
    expect(wrapper.get('summary').attributes('aria-label')).toBe('Sprache')
    expect(wrapper.get('details').attributes('open')).toBeUndefined()
  })

  it('applies the active locale to the document when mounted', () => {
    const i18n = createI18n({
      legacy: false,
      locale: 'de',
      messages: { de: { language: 'Sprache' } },
    })

    mount(LanguageSwitcher, { global: { plugins: [i18n] } })

    expect(document.documentElement.lang).toBe('de')
  })
})
