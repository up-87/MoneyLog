import { mount } from '@vue/test-utils'
import SwipeRow from '@/components/money/SwipeRow.vue'

function swipe(target: Element, dx: number, pointerType = 'touch') {
  const init = (x: number) => ({ pointerType, clientX: x, clientY: 100, bubbles: true }) as PointerEventInit
  target.dispatchEvent(new PointerEvent('pointerdown', init(200)))
  target.dispatchEvent(new PointerEvent('pointermove', init(200 + dx / 2)))
  target.dispatchEvent(new PointerEvent('pointermove', init(200 + dx)))
  target.dispatchEvent(new PointerEvent('pointerup', init(200 + dx)))
}

describe('SwipeRow', () => {
  it('deletes on a long swipe left, logs again on one right, and leaves short ones and mice alone', async () => {
    const clicked = vi.fn()
    const wrapper = mount(SwipeRow, {
      props: { leftLabel: 'Delete', rightLabel: 'Again' },
      slots: { default: '<button data-inner>Row</button>' },
      attrs: { onClick: clicked },
    })
    const row = wrapper.get('[data-swipe-row] > div:last-child').element
    swipe(row, -150)
    swipe(row, 150)
    swipe(row, -40)
    swipe(row, -150, 'mouse')
    expect(wrapper.emitted('left')).toHaveLength(1)
    expect(wrapper.emitted('right')).toHaveLength(1)
  })

  it('keeps a swipe from clicking the row', async () => {
    const tapped = vi.fn()
    const wrapper = mount(SwipeRow, { props: { leftLabel: 'Delete' }, slots: { default: '<button data-inner>Row</button>' } })
    wrapper.get('[data-inner]').element.addEventListener('click', tapped)
    const row = wrapper.get('[data-swipe-row] > div:last-child').element
    swipe(row, -150)
    await wrapper.get('[data-inner]').trigger('click')
    expect(tapped).not.toHaveBeenCalled()
    await wrapper.get('[data-inner]').trigger('click')
    expect(tapped).toHaveBeenCalledOnce()
  })
})
