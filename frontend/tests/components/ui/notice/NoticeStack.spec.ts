import { mount } from '@vue/test-utils'
import { i18n } from '@/i18n'
import { useNotice } from '@/composables/useNotice'
import NoticeStack from '@/components/ui/notice/NoticeStack.vue'

describe('NoticeStack', () => {
  afterEach(() => vi.useRealTimers())

  it('shows every confirmation in one place and lets it fade after a few seconds', async () => {
    vi.useFakeTimers()
    const wrapper = mount(NoticeStack, { global: { plugins: [i18n] } })
    const { notify } = useNotice()

    notify('Saved.')
    notify('Rating deleted.')
    // The same confirmation again is shown once.
    notify('Saved.')
    await wrapper.vm.$nextTick()
    expect(wrapper.findAll('[data-notice]').map(notice => notice.text())).toEqual(['Rating deleted.', 'Saved.'])

    await wrapper.get('[data-notice] [data-close]').trigger('click')
    expect(wrapper.findAll('[data-notice]').map(notice => notice.text())).toEqual(['Saved.'])
    vi.advanceTimersByTime(4000)
    await wrapper.vm.$nextTick()
    expect(useNotice().notices.value).toEqual([])
  })
})
