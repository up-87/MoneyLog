<script setup lang="ts">
import { useI18n } from 'vue-i18n'
import { useUndo } from '../../composables/useUndo'

/** The bar at the bottom that takes back what was just done, for a few seconds. */
const { t } = useI18n()
const { pending, undo } = useUndo()
</script>

<template>
  <Transition name="undo">
    <div
      v-if="pending"
      :key="pending.id"
      class="fixed inset-x-0 bottom-[calc(var(--mobile-navigation-height)+1rem)] z-[61] flex justify-center px-4"
      role="status"
      aria-live="polite"
      data-undo-bar
    >
      <p class="m-0 flex w-full max-w-md items-center gap-3 rounded-2xl bg-foreground py-2 pr-2 pl-4 text-sm font-bold text-background shadow-xl">
        <span class="min-w-0 flex-1 truncate">{{ pending.text }}</span>
        <button type="button" class="h-10 shrink-0 rounded-xl px-4 font-black text-primary-foreground bg-primary" data-undo @click="undo">{{ t('money.undo') }}</button>
      </p>
    </div>
  </Transition>
</template>

<style scoped>
.undo-enter-active, .undo-leave-active { transition: opacity .2s ease, transform .2s ease; }
.undo-enter-from, .undo-leave-to { opacity: 0; transform: translateY(.75rem); }
@media (prefers-reduced-motion: reduce) {
  .undo-enter-active, .undo-leave-active { transition: none; }
}
</style>
