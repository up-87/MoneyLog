<script setup lang="ts">
import { useI18n } from 'vue-i18n'
import { useNotice } from '@/composables/useNotice'
import CheckIcon from '../icons/CheckIcon.vue'
import { CloseButton } from '../close-button'

/** Where every confirmation appears: at the bottom of the window, above dialogs too. */
const { notices, dismiss } = useNotice()
const { t } = useI18n()
</script>

<template>
  <div class="pointer-events-none fixed inset-x-0 bottom-[calc(var(--mobile-navigation-height)+1rem)] z-[60] flex flex-col items-center gap-2 px-4" role="status" aria-live="polite" :aria-label="t('notices')" data-notices>
    <TransitionGroup name="notice">
      <p
        v-for="notice in notices"
        :key="notice.id"
        class="pointer-events-auto m-0 flex max-w-md items-center gap-2 border border-emerald-200 bg-emerald-50 py-1.5 pr-1.5 pl-3 text-sm font-bold text-emerald-800 shadow-lg dark:border-emerald-900 dark:bg-emerald-950 dark:text-emerald-200 [&_svg]:size-4"
        data-notice
      >
        <CheckIcon aria-hidden="true" class="shrink-0" />
        <span>{{ notice.text }}</span>
        <CloseButton class="size-6 [&_svg]:size-3.5" @click="dismiss(notice.id)" />
      </p>
    </TransitionGroup>
  </div>
</template>

<style scoped>
.notice-enter-active, .notice-leave-active { transition: opacity .2s ease, transform .2s ease; }
.notice-enter-from, .notice-leave-to { opacity: 0; transform: translateY(.5rem); }
@media (prefers-reduced-motion: reduce) {
  .notice-enter-active, .notice-leave-active { transition: none; }
}
</style>
