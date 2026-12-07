import { mount } from '@vue/test-utils'
import { defineComponent, ref } from 'vue'
import { vTooltip } from '@/directives/tooltip'

const Host = defineComponent({
  directives: { tooltip: vTooltip },
  props: { text: { type: String, default: undefined } },
  template: '<button type="button" v-tooltip="text">Icon</button>',
})

function bubble() {
  return document.querySelector<HTMLElement>('[role="tooltip"]')
}

describe('v-tooltip', () => {
  afterEach(() => vi.useRealTimers())

  it('shows its own bubble after a short pause on hover and hides it on leaving', async () => {
    vi.useFakeTimers()
    const wrapper = mount(Host, { props: { text: 'Open the work' }, attachTo: document.body })
    await wrapper.trigger('mouseenter')
    expect(bubble()).toBeNull()
    vi.advanceTimersByTime(300)
    expect(bubble()?.textContent).toBe('Open the work')
    expect(wrapper.attributes('aria-describedby')).toBe(bubble()?.id)
    expect(wrapper.attributes('title')).toBeUndefined()

    await wrapper.setProps({ text: 'Changed' })
    expect(bubble()?.textContent).toBe('Changed')
    await wrapper.trigger('mouseleave')
    expect(bubble()).toBeNull()
    expect(wrapper.attributes('aria-describedby')).toBeUndefined()
    wrapper.unmount()
  })

  it('shows at once on keyboard focus, closes on Escape and stays away without text', async () => {
    const wrapper = mount(Host, { props: { text: 'Settings' }, attachTo: document.body })
    await wrapper.trigger('focusin')
    expect(bubble()?.textContent).toBe('Settings')
    await wrapper.trigger('keydown', { key: 'Escape' })
    expect(bubble()).toBeNull()

    await wrapper.setProps({ text: undefined })
    await wrapper.trigger('focusin')
    expect(bubble()).toBeNull()
    wrapper.unmount()
    expect(document.querySelectorAll('[role="tooltip"]')).toHaveLength(0)
  })

  it('removes its bubble when the element goes', async () => {
    const shown = ref(true)
    const Parent = defineComponent({
      components: { Host },
      setup: () => ({ shown }),
      template: '<Host v-if="shown" text="Gone soon" />',
    })
    const wrapper = mount(Parent, { attachTo: document.body })
    await wrapper.get('button').trigger('focusin')
    expect(bubble()).not.toBeNull()
    shown.value = false
    await wrapper.vm.$nextTick()
    expect(bubble()).toBeNull()
    wrapper.unmount()
  })
})
