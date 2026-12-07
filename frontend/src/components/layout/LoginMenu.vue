<script setup lang="ts">
import { nextTick, onBeforeUnmount, onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import LoginPage from '../../pages/LoginPage.vue'
import { vTooltip } from '../../directives/tooltip'

/**
 * Signing in from any page, where signed in the notifications are: the form of the start page and
 * the way to a new account, without its welcome.
 */
const { t } = useI18n()
const menu = ref<HTMLDetailsElement | null>(null)

async function opened(event: Event) {
  if (!(event.target as HTMLDetailsElement).open) return
  await nextTick()
  menu.value?.querySelector<HTMLInputElement>('[data-login-form] input')?.focus()
}

/** The overlays for a new account or a forgotten password stay open when the menu closes behind them. */
function closeOnOutsideClick(event: PointerEvent) {
  if (menu.value?.open && !menu.value.contains(event.target as Node)) menu.value.removeAttribute('open')
}

onMounted(() => document.addEventListener('pointerdown', closeOnOutsideClick))
onBeforeUnmount(() => document.removeEventListener('pointerdown', closeOnOutsideClick))
</script>

<template>
  <details ref="menu" class="group relative" data-login-menu @toggle="opened">
    <summary
      class="grid size-10.5 cursor-pointer list-none place-items-center rounded-none border border-border bg-card/85 text-foreground shadow-sm transition hover:border-primary group-open:border-primary [&::-webkit-details-marker]:hidden"
      :aria-label="t('signIn')"
      v-tooltip="t('signIn')"
    >
      <svg class="size-5 fill-none stroke-current stroke-2" viewBox="0 0 24 24" aria-hidden="true"><path d="M10 17l5-5-5-5m5 5H3m10-9h6a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2h-6"/></svg>
    </summary>
    <!-- As the notifications: on phones across the screen below the header, otherwise under the button. -->
    <div class="fixed inset-x-4 top-17 z-30 max-h-[calc(100dvh-10rem)] overflow-y-auto rounded-xl border border-border bg-card/98 px-5 py-6 shadow-xl backdrop-blur-xl sm:absolute sm:inset-x-auto sm:top-13 sm:right-0 sm:max-h-[calc(100dvh-5rem)] sm:w-[24rem]">
      <LoginPage compact />
    </div>
  </details>
</template>
