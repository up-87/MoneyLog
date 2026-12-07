import { flushPromises, mount } from '@vue/test-utils'
import { defineComponent, h } from 'vue'
import { Accordion } from '@/components/ui/accordion'
import PeerSettings from '@/components/account/PeerSettings.vue'
import { i18n } from '@/i18n'

const apiFetch = vi.hoisted(() => vi.fn())
vi.mock('@/composables/useAuth', () => ({ useAuth: () => ({ apiFetch }) }))

/** The settings as they stand in the account settings, opened. */
async function mountSettings() {
  const wrapper = mount(defineComponent({ render: () => h(Accordion, { type: 'multiple' }, () => h(PeerSettings)) }), {
    global: { plugins: [i18n] },
    attachTo: document.body,
  })
  await flushPromises()
  for (const trigger of wrapper.findAll('button[aria-expanded]')) await trigger.trigger('click')
  await flushPromises()
  return wrapper
}

describe('PeerSettings', () => {
  beforeEach(() => {
    apiFetch.mockReset()
    i18n.global.locale.value = 'en'
  })

  it('names every app the account is kept in, with a link and how far it has come there', async () => {
    apiFetch.mockResolvedValue({
      enabled: true,
      members: [
        { name: 'MediaLog', url: 'https://medialog.example', status: 'ACTIVE' },
        { name: 'PlaceLog', url: 'https://placelog.example', status: 'USERNAME_TAKEN' },
      ],
    })
    const wrapper = await mountSettings()
    const media = wrapper.get('[data-member="MediaLog"]')
    expect(media.get('a').attributes('href')).toBe('https://medialog.example')
    expect(media.text()).toContain('Kept alike in MediaLog.')
    const place = wrapper.get('[data-member="PlaceLog"]')
    expect(place.text()).toContain('Your username belongs to someone else in PlaceLog')
    expect(place.find('.text-destructive').exists()).toBe(true)
    wrapper.unmount()
  })

  it('shows nothing without a federation', async () => {
    apiFetch.mockResolvedValue({ enabled: false, members: [] })
    const wrapper = await mountSettings()
    expect(wrapper.find('[data-peer-settings]').exists()).toBe(false)
    wrapper.unmount()
  })
})
