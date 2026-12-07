<script lang="ts">
import { ref } from 'vue'

/**
 * How often the theme was changed on the legal notice since the app was loaded: from the third
 * time on, the good vibes theme can be chosen there too.
 */
const changesOnLegalNotice = ref(0)
</script>

<script setup lang="ts">
import { computed, onBeforeUnmount, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRoute } from 'vue-router'
import { getSystemTheme, getTheme, toggleTheme as nextTheme, type Theme } from '@up-87/loglib'
import { vTooltip } from '../../directives/tooltip'

const { t } = useI18n()
const route = useRoute()
const props = defineProps<{ embedded?: boolean }>()
const emit = defineEmits<{ toggled: [] }>()
const systemPreference = window.matchMedia('(prefers-color-scheme: dark)')
const theme = ref<Theme>(getTheme(localStorage.getItem('theme'), systemPreference.matches))
const buttonClass = computed(() => props.embedded
  ? 'flex w-full items-center gap-2.5 rounded-lg border-0 bg-transparent px-3 py-2 text-left text-sm font-bold text-foreground hover:bg-accent hover:text-accent-foreground [&_svg]:w-4.5 [&_svg]:fill-none [&_svg]:stroke-current [&_svg]:stroke-2'
  : 'grid size-10.5 place-items-center rounded-none border border-border bg-card/85 text-foreground backdrop-blur-xl transition hover:-translate-y-0.5 hover:border-primary [&_svg]:w-4.5 [&_svg]:fill-none [&_svg]:stroke-current [&_svg]:stroke-2')
const label = computed(() => theme.value === 'dark' ? t('themeLight') : t('themeDark'))
const goodVibesOffered = computed(() =>
  theme.value !== 'good-vibes' && changesOnLegalNotice.value >= 3 && route.name === 'legal')

function applySystemPreference(event: MediaQueryListEvent) {
  const systemTheme = getSystemTheme(localStorage.getItem('theme'), event.matches)
  if (systemTheme) theme.value = systemTheme
}

function choose(value: Theme) {
  theme.value = value
  localStorage.setItem('theme', value)
  if (route.name === 'legal') changesOnLegalNotice.value++
  emit('toggled')
}

function toggleTheme() {
  choose(nextTheme(theme.value))
}

watch(theme, value => {
  document.documentElement.dataset.theme = value
  // The browser's bar, and the status bar of the installed app, take the page's background.
  const background = getComputedStyle(document.documentElement).getPropertyValue('--background').trim()
  if (background) document.querySelectorAll('meta[name="theme-color"]').forEach(meta => meta.setAttribute('content', background))
}, { immediate: true })
systemPreference.addEventListener('change', applySystemPreference)
onBeforeUnmount(() => systemPreference.removeEventListener('change', applySystemPreference))
</script>

<template>
  <button
    :class="buttonClass"
    type="button" :aria-label="label" v-tooltip="label" @click="toggleTheme"
  >
    <svg v-if="theme === 'dark'" viewBox="0 0 24 24" aria-hidden="true"><path d="M12 3v2m0 14v2M3 12h2m14 0h2M5.64 5.64l1.42 1.42m9.88 9.88 1.42 1.42m0-12.72-1.42 1.42M7.06 16.94l-1.42 1.42M16 12a4 4 0 1 1-8 0 4 4 0 0 1 8 0Z"/></svg>
    <svg v-else viewBox="0 0 24 24" aria-hidden="true"><path d="M21 12.8A9 9 0 1 1 11.2 3 7 7 0 0 0 21 12.8Z"/></svg>
    <span v-if="embedded">{{ label }}</span>
  </button>
  <button
    v-if="goodVibesOffered"
    :class="buttonClass"
    type="button" :aria-label="t('themeGoodVibes')" v-tooltip="t('themeGoodVibes')" data-good-vibes @click="choose('good-vibes')"
  >
    <svg viewBox="0 0 24 24" aria-hidden="true"><path d="M10 3.5 11.6 8.4 16.5 10 11.6 11.6 10 16.5 8.4 11.6 3.5 10 8.4 8.4ZM18 14l.8 2.2L21 17l-2.2.8L18 20l-.8-2.2L15 17l2.2-.8Z"/></svg>
    <span v-if="embedded">{{ t('themeGoodVibes') }}</span>
  </button>
</template>
