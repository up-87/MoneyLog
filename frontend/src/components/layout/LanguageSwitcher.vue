<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { hasLocale, loadLocale, ownName, supportedLocales, type SupportedLocale } from '../../i18n'
import LanguageFlag from './LanguageFlag.vue'
import { vTooltip } from '../../directives/tooltip'
import { useClickOutside } from '../../composables/useClickOutside'

const { t, locale } = useI18n()
const menu = ref<HTMLDetailsElement | null>(null)
defineProps<{ embedded?: boolean }>()
const emit = defineEmits<{ selected: [] }>()
useClickOutside(menu, () => menu.value?.removeAttribute('open'))

async function selectLocale(value: SupportedLocale) {
  // The other language is loaded now; the first time this takes a moment.
  if (!hasLocale(value)) await loadLocale(value).catch(() => undefined)
  if (!hasLocale(value)) return
  locale.value = value
  localStorage.setItem('locale', value)
  document.documentElement.lang = value
  menu.value?.removeAttribute('open')
  emit('selected')
}

onMounted(() => document.documentElement.lang = locale.value)
</script>

<template>
  <details v-if="embedded" ref="menu" class="language-submenu group/submenu">
    <summary class="flex w-full cursor-pointer list-none items-center gap-2.5 rounded-lg px-3 py-2 text-sm font-bold text-foreground hover:bg-accent hover:text-accent-foreground [&::-webkit-details-marker]:hidden">
      <svg class="size-4.5 fill-none stroke-current stroke-2" viewBox="0 0 24 24" aria-hidden="true"><circle cx="12" cy="12" r="9"/><path d="M3 12h18M12 3c2.2 2.5 3.3 5.5 3.3 9S14.2 18.5 12 21M12 3C9.8 5.5 8.7 8.5 8.7 12s1.1 6.5 3.3 9"/></svg>
      <span class="flex-1">{{ t('language') }}</span>
      <svg class="size-4 fill-none stroke-current stroke-2 transition group-open/submenu:rotate-90" viewBox="0 0 24 24" aria-hidden="true"><path d="m9 18 6-6-6-6"/></svg>
    </summary>
    <div class="language-options mt-1 grid gap-1 border-l-2 border-border pl-3">
      <button v-for="option in supportedLocales" :key="option" type="button" class="flex w-full items-center gap-2.5 rounded-lg border-0 bg-transparent px-3 py-2 text-left text-sm font-bold text-foreground hover:bg-accent hover:text-accent-foreground" :class="{ 'bg-accent text-accent-foreground': locale === option }" :lang="option" :data-locale="option" @click="selectLocale(option)"><LanguageFlag :locale="option" />{{ ownName(option) }}</button>
    </div>
  </details>
  <details v-else ref="menu" class="group relative">
    <summary class="grid size-10.5 cursor-pointer list-none place-items-center rounded-none border border-border bg-card/85 text-foreground backdrop-blur-xl transition hover:-translate-y-0.5 hover:border-primary group-open:-translate-y-0.5 group-open:border-primary [&::-webkit-details-marker]:hidden [&_svg]:w-4.5 [&_svg]:fill-none [&_svg]:stroke-current [&_svg]:stroke-2" :aria-label="t('language')" v-tooltip="t('language')">
      <svg viewBox="0 0 24 24" aria-hidden="true"><path d="M12 21a9 9 0 1 0 0-18 9 9 0 0 0 0 18Zm0 0c2.2 0 4-4 4-9s-1.8-9-4-9-4 4-4 9 1.8 9 4 9ZM3 12h18"/></svg>
    </summary>
    <div class="language-popover absolute top-13 right-0 grid min-w-41 gap-1 rounded-xl border border-border bg-card/95 p-2 shadow-xl backdrop-blur-xl">
      <button v-for="option in supportedLocales" :key="option" type="button" class="flex w-full items-center gap-2.5 rounded-lg border-0 bg-transparent px-3 py-2 text-left text-sm font-bold text-foreground hover:bg-accent hover:text-accent-foreground" :class="{ 'bg-accent text-accent-foreground': locale === option }" :lang="option" :data-locale="option" @click="selectLocale(option)"><LanguageFlag :locale="option" />{{ ownName(option) }}</button>
    </div>
  </details>
</template>
