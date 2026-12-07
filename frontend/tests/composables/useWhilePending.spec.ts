import { defineComponent, h, ref } from 'vue'
import { flushPromises, mount } from '@vue/test-utils'
import { useWhilePending } from '@/composables/useWhilePending'

function mountWith(pending: () => boolean, reload: () => Promise<unknown>, limit?: number) {
  return mount(defineComponent({ setup() { useWhilePending(pending, reload, 5000, limit); return () => h('div') } }))
}

describe('useWhilePending', () => {
  beforeEach(() => vi.useFakeTimers())
  afterEach(() => vi.useRealTimers())

  it('asks again every few seconds while something is pending, and stops when it is done', async () => {
    const pending = ref(true)
    const reload = vi.fn(async () => { if (reload.mock.calls.length === 2) pending.value = false })
    mountWith(() => pending.value, reload)

    await vi.advanceTimersByTimeAsync(4999)
    expect(reload).not.toHaveBeenCalled()
    await vi.advanceTimersByTimeAsync(1)
    expect(reload).toHaveBeenCalledTimes(1)
    await vi.advanceTimersByTimeAsync(5000)
    expect(reload).toHaveBeenCalledTimes(2)
    await vi.advanceTimersByTimeAsync(60_000)
    expect(reload).toHaveBeenCalledTimes(2)
  })

  it('does not ask at all when nothing is pending', async () => {
    const reload = vi.fn(async () => undefined)
    mountWith(() => false, reload)

    await vi.advanceTimersByTimeAsync(60_000)

    expect(reload).not.toHaveBeenCalled()
  })

  it('gives up after its limit and goes on after a failed round', async () => {
    const reload = vi.fn(async () => { throw new Error('offline') })
    mountWith(() => true, reload, 3)

    await vi.advanceTimersByTimeAsync(60_000)
    await flushPromises()

    expect(reload).toHaveBeenCalledTimes(3)
  })

  it('stops when the page is left', async () => {
    const reload = vi.fn(async () => undefined)
    const wrapper = mountWith(() => true, reload)

    wrapper.unmount()
    await vi.advanceTimersByTimeAsync(60_000)

    expect(reload).not.toHaveBeenCalled()
  })
})
