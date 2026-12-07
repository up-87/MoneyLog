import type { Directive } from 'vue'

/**
 * A tooltip in MoneyLog's own style instead of the browser's: `v-tooltip="text"`. It appears after a
 * short pause on hover and right away on keyboard focus, above the element (below it near the top
 * of the window), and goes on leaving, blurring, scrolling or Escape. Without text nothing shows.
 * The element keeps its accessible name; while shown, the tooltip describes it.
 */
type TooltipState = {
  text?: string
  bubble?: HTMLElement
  timer?: number
  listeners: Array<[string, EventListener]>
}

const states = new WeakMap<HTMLElement, TooltipState>()
let counter = 0
const SHOW_DELAY = 250
const GAP = 8
const MARGIN = 4

function show(element: HTMLElement, state: TooltipState) {
  if (!state.text || state.bubble) return
  const bubble = document.createElement('div')
  bubble.id = `tooltip-${++counter}`
  bubble.setAttribute('role', 'tooltip')
  bubble.className = 'pointer-events-none fixed z-[100] max-w-xs whitespace-pre-line [overflow-wrap:anywhere] rounded-lg bg-foreground px-2.5 py-1.5 text-xs font-bold leading-snug text-background shadow-lg'
  bubble.textContent = state.text
  bubble.dataset.tooltip = ''
  document.body.appendChild(bubble)
  state.bubble = bubble
  element.setAttribute('aria-describedby', bubble.id)
  place(element, bubble)
}

function place(element: HTMLElement, bubble: HTMLElement) {
  const target = element.getBoundingClientRect()
  const size = bubble.getBoundingClientRect()
  const above = target.top - size.height - GAP
  const top = above >= MARGIN ? above : target.bottom + GAP
  const centered = target.left + target.width / 2 - size.width / 2
  const left = Math.min(Math.max(MARGIN, centered), window.innerWidth - size.width - MARGIN)
  bubble.style.top = `${top}px`
  bubble.style.left = `${Math.max(MARGIN, left)}px`
}

function hide(element: HTMLElement, state: TooltipState) {
  window.clearTimeout(state.timer)
  state.timer = undefined
  if (!state.bubble) return
  state.bubble.remove()
  state.bubble = undefined
  element.removeAttribute('aria-describedby')
}

export const vTooltip: Directive<HTMLElement, string | undefined | null> = {
  mounted(element, binding) {
    const state: TooltipState = { text: binding.value ?? undefined, listeners: [] }
    const later = () => {
      window.clearTimeout(state.timer)
      state.timer = window.setTimeout(() => show(element, state), SHOW_DELAY)
    }
    const now = () => show(element, state)
    const away = () => hide(element, state)
    const escape = (event: Event) => { if ((event as KeyboardEvent).key === 'Escape') away() }
    state.listeners = [
      ['mouseenter', later], ['mouseleave', away], ['focusin', now], ['focusout', away],
      ['keydown', escape], ['pointerdown', away],
    ]
    state.listeners.forEach(([type, listener]) => element.addEventListener(type, listener))
    window.addEventListener('scroll', away, { passive: true, capture: true })
    state.listeners.push(['window-scroll', away])
    states.set(element, state)
  },
  updated(element, binding) {
    const state = states.get(element)
    if (!state) return
    state.text = binding.value ?? undefined
    if (!state.text) hide(element, state)
    else if (state.bubble) {
      state.bubble.textContent = state.text
      place(element, state.bubble)
    }
  },
  beforeUnmount(element) {
    const state = states.get(element)
    if (!state) return
    hide(element, state)
    state.listeners.forEach(([type, listener]) => {
      if (type === 'window-scroll') window.removeEventListener('scroll', listener, { capture: true })
      else element.removeEventListener(type, listener)
    })
    states.delete(element)
  },
}
