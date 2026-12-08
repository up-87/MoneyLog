<script setup lang="ts">
import { computed, ref } from 'vue'

/**
 * A row that a finger swipes aside on touch screens: far enough to the left it does [left] (e.g.
 * delete), to the right [right] (e.g. log again). Behind the row, each side names what it does.
 * Mouse and keyboard leave it alone; the row's own button still opens it.
 */
const props = defineProps<{ leftLabel?: string; rightLabel?: string }>()
const emit = defineEmits<{ left: []; right: [] }>()

const THRESHOLD = 96
const offset = ref(0)
const dragging = ref(false)
let startX = 0
let startY = 0
let horizontal: boolean | undefined
let swiped = false

function down(event: PointerEvent) {
  if (event.pointerType !== 'touch') return
  startX = event.clientX
  startY = event.clientY
  horizontal = undefined
  dragging.value = true
}

function move(event: PointerEvent) {
  if (!dragging.value) return
  const dx = event.clientX - startX
  const dy = event.clientY - startY
  // Decided once per touch: a mostly vertical one scrolls the page.
  if (horizontal === undefined && Math.abs(dx) + Math.abs(dy) > 10) horizontal = Math.abs(dx) > Math.abs(dy) * 1.5
  if (!horizontal) return
  const allowed = (dx < 0 && props.leftLabel) || (dx > 0 && props.rightLabel)
  offset.value = allowed ? dx : dx / 6
}

function up() {
  if (!dragging.value) return
  dragging.value = false
  swiped = horizontal === true && Math.abs(offset.value) > 10
  if (offset.value <= -THRESHOLD && props.leftLabel) emit('left')
  else if (offset.value >= THRESHOLD && props.rightLabel) emit('right')
  offset.value = 0
}

/** A swipe is no tap: the row's button is not clicked by it. */
function click(event: MouseEvent) {
  if (!swiped) return
  swiped = false
  event.stopPropagation()
  event.preventDefault()
}

const reached = computed(() => Math.abs(offset.value) >= THRESHOLD)
</script>

<template>
  <div class="relative overflow-hidden" data-swipe-row>
    <div v-if="offset" class="absolute inset-0 flex items-center px-5 text-sm font-black" :class="offset < 0 ? 'justify-end bg-destructive text-white' : 'justify-start bg-primary text-primary-foreground'" aria-hidden="true">
      <span class="transition-transform" :class="reached ? 'scale-110' : 'opacity-70'">{{ offset < 0 ? leftLabel : rightLabel }}</span>
    </div>
    <div
      class="relative bg-background touch-pan-y"
      :class="dragging ? '' : 'transition-transform duration-200'"
      :style="offset ? { transform: `translateX(${offset}px)` } : undefined"
      @pointerdown="down"
      @pointermove="move"
      @pointerup="up"
      @pointercancel="up"
      @click.capture="click"
    >
      <slot />
    </div>
  </div>
</template>
