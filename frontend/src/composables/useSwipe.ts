import { onBeforeUnmount, onMounted, type Ref } from 'vue'

/**
 * Calls [left] or [right] when a finger swipes across [element] clearly sideways, e.g. to the next
 * or the previous period; vertical swipes scroll as ever.
 */
export function useSwipe(element: Ref<HTMLElement | null | undefined>, handlers: { left?: () => void; right?: () => void }) {
  let startX = 0
  let startY = 0
  let tracking = false

  function start(event: TouchEvent) {
    if (event.touches.length !== 1) return
    tracking = true
    startX = event.touches[0]!.clientX
    startY = event.touches[0]!.clientY
  }

  function end(event: TouchEvent) {
    if (!tracking) return
    tracking = false
    const touch = event.changedTouches[0]
    if (!touch) return
    const dx = touch.clientX - startX
    const dy = touch.clientY - startY
    if (Math.abs(dx) < 60 || Math.abs(dx) < Math.abs(dy) * 2) return
    if (dx < 0) handlers.left?.()
    else handlers.right?.()
  }

  onMounted(() => {
    element.value?.addEventListener('touchstart', start, { passive: true })
    element.value?.addEventListener('touchend', end, { passive: true })
  })
  onBeforeUnmount(() => {
    element.value?.removeEventListener('touchstart', start)
    element.value?.removeEventListener('touchend', end)
  })
}
