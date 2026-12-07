<script setup lang="ts">
/**
 * MoneyLog's loading sign: four squares in the main colour that, one after another, stretch to
 * twice their height and settle again, a small Mexican wave that keeps going. For those who asked
 * for less motion they only fade in turn. The label is read out, and shown with [showLabel].
 */
withDefaults(defineProps<{ label: string; size?: 'sm' | 'md' | 'lg'; showLabel?: boolean }>(), { size: 'md' })
</script>

<template>
  <span class="loading-wave" :class="`loading-wave-${size}`" role="status" data-loading>
    <span class="loading-wave-squares" aria-hidden="true">
      <i v-for="square in 4" :key="square" :style="{ animationDelay: `${(square - 1) * 140}ms` }" />
    </span>
    <span :class="showLabel ? 'loading-wave-label' : 'sr-only'">{{ label }}</span>
  </span>
</template>

<style scoped>
.loading-wave { display: inline-flex; align-items: center; gap: .75rem; }
.loading-wave-sm { --square: .375rem; gap: .5rem; }
.loading-wave-md { --square: .625rem; }
.loading-wave-lg { --square: 1rem; gap: 1rem; }
/* Room for the stretched height, so nothing around moves. */
.loading-wave-squares { display: inline-flex; align-items: flex-end; gap: calc(var(--square) / 2); height: calc(var(--square) * 2); }
.loading-wave-squares i {
  display: block;
  width: var(--square);
  height: var(--square);
  background: var(--primary);
  transform-origin: bottom;
  animation: loading-wave 1.3s ease-in-out infinite;
}
.loading-wave-label { color: var(--muted-foreground); font-size: .875rem; }

/* Up to a rectangle twice as high as wide and back; the rest of the cycle is the pause before the
   next wave. */
@keyframes loading-wave {
  0%, 44%, 100% { transform: scaleY(1); }
  18% { transform: scaleY(2); }
}

@media (prefers-reduced-motion: reduce) {
  .loading-wave-squares i { animation-name: loading-wave-fade; }
  @keyframes loading-wave-fade {
    0%, 44%, 100% { opacity: 1; }
    18% { opacity: .35; }
  }
}
</style>
