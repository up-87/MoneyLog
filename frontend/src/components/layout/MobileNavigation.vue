<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted } from 'vue'
import { useRoute } from 'vue-router'
import { useI18n } from 'vue-i18n'
import { mainSections, sectionOf, type Section } from './mainSections'
import { useMoney } from '../../composables/useMoney'

/**
 * The main navigation on phones: a bar at the bottom of the screen, in reach of the thumb, as in an
 * installed app. Tablets in portrait use it as well: from the width on where all sections fit into
 * the header side by side (the nav breakpoint, style.css), the header navigates. The profile is in
 * the settings menu, as in the header.
 */
/** [managing]: the administrator, with the start page and the administration (see AppHeader). */
const props = defineProps<{ managing?: boolean }>()
const { t } = useI18n()
const route = useRoute()
const tabs = computed(() => mainSections(t, props.managing))
const active = computed(() => sectionOf(String(route.name ?? '')))
const { openEntry } = useMoney()

// Pages make room at their bottom for the bar; notices rise above it (see style.css).
onMounted(() => { document.documentElement.dataset.mobileNavigation = '' })
onBeforeUnmount(() => {
  delete document.documentElement.dataset.mobileNavigation
})

const tab = 'relative flex min-w-0 flex-col items-center justify-center gap-1 px-0.5 pt-2 pb-1.5 text-[10px] leading-none min-[400px]:text-[11px] font-bold transition focus-visible:outline-2 focus-visible:-outline-offset-2 focus-visible:outline-ring [&_svg]:size-6 [&_svg]:fill-none [&_svg]:stroke-current [&_svg]:stroke-2 [&_svg]:[stroke-linecap:round] [&_svg]:[stroke-linejoin:round]'
function tabClass(name: Section) {
  return active.value === name
    ? 'text-primary before:absolute before:inset-x-3 before:top-0 before:h-0.5 before:bg-primary'
    : 'text-muted-foreground hover:text-foreground'
}
</script>

<template>
  <nav
    class="fixed inset-x-0 bottom-0 z-30 border-t border-border/70 bg-background/95 pb-[env(safe-area-inset-bottom)] backdrop-blur-xl nav:hidden"
    :aria-label="t('dashboardSections')"
    data-mobile-navigation
  >
    <div class="mx-auto grid h-16 max-w-md auto-cols-fr grid-flow-col">
      <template v-for="section in tabs" :key="section.name">
        <a
          :href="section.path"
          :class="[tab, tabClass(section.name)]"
          :aria-current="active === section.name ? 'page' : undefined"
          :data-tab="section.name"
        >
          <svg v-if="section.name === 'home'" viewBox="0 0 24 24" aria-hidden="true"><path d="M3 11 12 4l9 7"/><path d="M5 10v10h14V10"/></svg>
          <svg v-else-if="section.name === 'timeline'" viewBox="0 0 24 24" aria-hidden="true"><path d="M5 4v16"/><circle cx="5" cy="7" r="1.5"/><circle cx="5" cy="17" r="1.5"/><path d="M10 7h10M10 12h7M10 17h10"/></svg>
          <svg v-else-if="section.name === 'overview'" viewBox="0 0 24 24" aria-hidden="true"><path d="M12 3a9 9 0 1 0 9 9h-9Z"/><path d="M15 3.5A9 9 0 0 1 20.5 9H15Z"/></svg>
          <svg v-else-if="section.name === 'insights'" viewBox="0 0 24 24" aria-hidden="true"><path d="M3 17l5-5 4 3 8-8"/><path d="M15 7h5v5"/></svg>
          <svg v-else-if="section.name === 'manage'" viewBox="0 0 24 24" aria-hidden="true"><path d="M4 4h7v7H4zM13 4h7v7h-7zM4 13h7v7H4zM13 13h7v7h-7z"/></svg>
          <svg v-else viewBox="0 0 24 24" aria-hidden="true"><path d="M4 6h16M4 12h16M4 18h10"/></svg>
          <span class="max-w-full truncate">{{ section.label }}</span>
        </a>
        <!-- Logging sits in the middle, in reach of the thumb. -->
        <button
          v-if="!managing && section.name === 'timeline'"
          type="button"
          class="grid size-12 place-self-center place-items-center bg-primary text-2xl font-black text-primary-foreground shadow-[3px_3px_0_var(--hard-shadow)] transition hover:bg-foreground hover:text-background focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-ring"
          :aria-label="t('logEntry')"
          data-mobile-log
          @click="openEntry()"
        >+</button>
      </template>
    </div>
  </nav>
</template>
