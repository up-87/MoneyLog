import { mount } from '@vue/test-utils'
import HelpPage from '@/pages/HelpPage.vue'
import { i18n } from '@/i18n'

describe('HelpPage', () => {
  afterEach(() => { i18n.global.locale.value = 'en' })

  it('explains MoneyLog in German and English, with the same anchors in both', async () => {
    i18n.global.locale.value = 'de'
    const wrapper = mount(HelpPage, { global: { plugins: [i18n] } })
    await vi.waitFor(() => expect(wrapper.get('h1').text()).toBe('Hilfe'))

    expect(wrapper.get('#profile').text()).toBe('Profil')
    expect(wrapper.text()).toContain('Zum Home-Bildschirm')
    // The contents lead to every section.
    const anchors = wrapper.findAll('nav a').map(link => link.attributes('href'))
    expect(anchors).toContain('#install-app')
    for (const anchor of anchors) expect(wrapper.find(anchor!).exists()).toBe(true)
    // Every section leads back to the top.
    const toTop = wrapper.findAll('[data-to-top]')
    expect(toTop).toHaveLength(anchors.length)
    expect(toTop[0]!.attributes('href')).toBe('#')
    expect(toTop[0]!.text()).toContain('Nach oben')

    i18n.global.locale.value = 'en'
    await vi.waitFor(() => expect(wrapper.get('h1').text()).toBe('Help'))
    expect(wrapper.get('#profile').text()).toBe('Profile')
    expect(wrapper.text()).toContain('Add to Home Screen')
  })
})
