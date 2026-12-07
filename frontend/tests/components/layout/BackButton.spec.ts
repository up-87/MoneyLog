import { mount } from '@vue/test-utils'
import { i18n } from '@/i18n'
import BackButton from '@/components/layout/BackButton.vue'

describe('BackButton', () => {
  afterEach(() => window.history.replaceState(null, ''))

  it('goes back when the page was reached inside the app', async () => {
    i18n.global.locale.value = 'de'
    window.history.replaceState({ back: '/collection' }, '')
    const back = vi.spyOn(window.history, 'back').mockImplementation(() => undefined)
    const wrapper = mount(BackButton, { global: { plugins: [i18n] } })

    expect(wrapper.text()).toContain('Zurück')
    await wrapper.get('[data-back]').trigger('click')
    expect(back).toHaveBeenCalled()
    back.mockRestore()
  })

  it('stays away when the page was opened through a link from outside', () => {
    window.history.replaceState(null, '')
    const wrapper = mount(BackButton, { global: { plugins: [i18n] } })
    expect(wrapper.find('[data-back]').exists()).toBe(false)
  })
})
