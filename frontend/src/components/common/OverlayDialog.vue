<script setup lang="ts">
import { onBeforeUnmount, onMounted } from 'vue'

/**
 * A form over the page, as logging time is: rising from the bottom on phones, in the middle on wider
 * screens, never taller than what the phone's keyboard leaves of the screen. Escape or a click
 * beside it closes it, as its own ×.
 * [label] names it for screen readers; the form inside brings its own heading and ×. [wide] gives
 * it more room, for tables; [narrow] less, for a form of a few fields.
 */
defineProps<{ label: string; wide?: boolean; narrow?: boolean }>()
const emit = defineEmits<{ close: [] }>()

function keydown(event: KeyboardEvent) {
  if (event.key === 'Escape') emit('close')
}
onMounted(() => window.addEventListener('keydown', keydown))
onBeforeUnmount(() => window.removeEventListener('keydown', keydown))
</script>

<template>
  <div class="fixed inset-0 z-50 grid items-end overscroll-contain bg-black/60 backdrop-blur-sm sm:place-items-center sm:p-4" data-overlay @mousedown.self="emit('close')">
    <section role="dialog" aria-modal="true" :aria-label="label" class="max-h-[92dvh] w-full overflow-y-auto overscroll-contain pb-[env(safe-area-inset-bottom)] sm:pb-0" :class="wide ? 'sm:max-w-5xl' : narrow ? 'sm:max-w-md' : 'sm:max-w-3xl'">
      <slot />
    </section>
  </div>
</template>
