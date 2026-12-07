<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import LanguageSwitcher from './LanguageSwitcher.vue'
import ThemeSwitcher from './ThemeSwitcher.vue'
import { useAuth } from '../../composables/useAuth'
import { vTooltip } from '../../directives/tooltip'

/** [managing]: the administrator, which has the administration in the main navigation instead. */
defineProps<{ authenticated?: boolean; managing?: boolean }>()
const emit = defineEmits<{ logout: [] }>()
const { t } = useI18n()
const { isStaff } = useAuth()
const menu = ref<HTMLDetailsElement | null>(null)

function closeMenu() {
  menu.value?.removeAttribute('open')
}

function closeOnOutsideClick(event: PointerEvent) {
  if (menu.value?.open && !menu.value.contains(event.target as Node)) closeMenu()
}

function logout() {
  closeMenu()
  emit('logout')
}

onMounted(() => document.addEventListener('pointerdown', closeOnOutsideClick))
onBeforeUnmount(() => document.removeEventListener('pointerdown', closeOnOutsideClick))
</script>

<template>
  <details ref="menu" class="group relative">
    <summary
      class="grid size-10.5 cursor-pointer list-none place-items-center rounded-none border border-border bg-card/85 text-foreground shadow-sm transition hover:border-primary group-open:border-primary [&::-webkit-details-marker]:hidden [&_svg]:size-5 [&_svg]:fill-none [&_svg]:stroke-current [&_svg]:stroke-2"
      :aria-label="t('settings')"
      v-tooltip="t('settings')"
    >
      <svg class="rotate-90" viewBox="0 0 24 24" aria-hidden="true">
        <path d="m12 2.75 8 4.63v9.24l-8 4.63-8-4.63V7.38l8-4.63Z"/>
      </svg>
    </summary>
    <div class="absolute top-13 right-0 z-30 grid min-w-56 gap-1 rounded-xl border border-border bg-card/98 p-2 shadow-xl backdrop-blur-xl">
      <template v-if="authenticated">
        <!-- The administrator keeps nothing of its own, so it has no profile. -->
        <a v-if="!managing" href="/profile" class="flex w-full items-center gap-2.5 rounded-lg px-3 py-2 text-left text-sm font-bold hover:bg-muted" data-profile-link @click="closeMenu">
          <svg class="size-4.5 fill-none stroke-current stroke-2" viewBox="0 0 24 24" aria-hidden="true"><circle cx="12" cy="8" r="4"/><path d="M4 21a8 8 0 0 1 16 0"/></svg>
          {{ t('profile') }}
        </a>
        <a href="/settings" class="flex w-full items-center gap-2.5 rounded-lg px-3 py-2 text-left text-sm font-bold hover:bg-muted" @click="closeMenu">
          <svg class="size-4.5 fill-none stroke-current stroke-2" viewBox="0 0 24 24" aria-hidden="true"><circle cx="12" cy="12" r="3"/><path d="M19.4 15a1.7 1.7 0 0 0 .34 1.88l.06.06-2.83 2.83-.06-.06A1.7 1.7 0 0 0 15 19.4a1.7 1.7 0 0 0-1 .6 1.7 1.7 0 0 0-.4 1.1V21h-4v-.1A1.7 1.7 0 0 0 8.5 19.4a1.7 1.7 0 0 0-1.88.34l-.06.06-2.83-2.83.06-.06A1.7 1.7 0 0 0 4.6 15a1.7 1.7 0 0 0-.6-1 1.7 1.7 0 0 0-1.1-.4H3v-4h.1A1.7 1.7 0 0 0 4.6 8.5a1.7 1.7 0 0 0-.34-1.88l-.06-.06 2.83-2.83.06.06A1.7 1.7 0 0 0 9 4.6a1.7 1.7 0 0 0 1-.6 1.7 1.7 0 0 0 .4-1.1V3h4v.1A1.7 1.7 0 0 0 15.5 4.6a1.7 1.7 0 0 0 1.88-.34l.06-.06 2.83 2.83-.06.06A1.7 1.7 0 0 0 19.4 9c.08.37.3.72.6 1 .3.27.7.4 1.1.4h.1v4h-.1a1.7 1.7 0 0 0-1.7.6Z"/></svg>
          {{ t('accountSettings') }}
        </a>
        <a v-if="isStaff && !managing" href="/admin" class="flex w-full items-center gap-2.5 rounded-lg px-3 py-2 text-left text-sm font-bold hover:bg-muted" data-admin-link @click="closeMenu">
          <svg class="size-4.5 fill-none stroke-current stroke-2" viewBox="0 0 24 24" aria-hidden="true"><path d="M4 6h16M4 12h16M4 18h10"/></svg>
          {{ t('administration') }}
        </a>
        <div class="my-1 border-t" />
      </template>
      <a href="/help" class="flex w-full items-center gap-2.5 rounded-lg px-3 py-2 text-left text-sm font-bold hover:bg-muted" data-help-link @click="closeMenu">
        <svg class="size-4.5 fill-none stroke-current stroke-2" viewBox="0 0 24 24" aria-hidden="true"><circle cx="12" cy="12" r="9"/><path d="M9.5 9.5a2.5 2.5 0 1 1 3.5 2.3c-.6.3-1 .9-1 1.6v.6M12 17h.01"/></svg>
        {{ t('help') }}
      </a>
      <div class="my-1 border-t" />
      <LanguageSwitcher embedded @selected="closeMenu" />
      <div class="my-1 border-t" />
      <ThemeSwitcher embedded @toggled="closeMenu" />
      <template v-if="authenticated">
        <div class="my-1 border-t" />
        <button type="button" class="flex w-full items-center gap-2.5 rounded-lg px-3 py-2 text-left text-sm font-bold text-destructive hover:bg-red-50 dark:hover:bg-red-950/40" @click="logout">
          <svg class="size-4.5 fill-none stroke-current stroke-2" viewBox="0 0 24 24" aria-hidden="true"><path d="M14 7l5 5-5 5m5-5H7m4-9H5a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h6"/></svg>
          {{ t('signOut') }}
        </button>
      </template>
    </div>
  </details>
</template>
