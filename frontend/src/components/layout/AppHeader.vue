<script setup lang="ts">
import { computed } from 'vue'
import { useRoute } from 'vue-router'
import SettingsMenu from './SettingsMenu.vue'
import LoginMenu from './LoginMenu.vue'
import NotificationMenu from './NotificationMenu.vue'
import { useI18n } from 'vue-i18n'
import { mainSections, sectionOf, type Section } from './mainSections'
import { useMoney } from '../../composables/useMoney'

const { t } = useI18n()
const route = useRoute()
const { openEntry } = useMoney()
const props = defineProps<{
  authenticated?: boolean
  /** The administrator: the start page and the administration, nothing of its own. */
  managing?: boolean
}>()
defineEmits<{ home: []; logout: [] }>()

/**
 * The main navigation; the page one is on stands out. The profile is in the settings menu, and so
 * is the administration for moderators, who only look after things on the side.
 */
const sections = computed(() => mainSections(t, props.managing))
const active = computed(() => sectionOf(String(route.name ?? '')))

const item = 'inline-flex h-9 shrink-0 items-center px-3 text-sm font-bold whitespace-nowrap transition focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-ring'
function itemClass(name: Section) {
  return active.value === name ? 'bg-primary text-primary-foreground' : 'text-muted-foreground hover:bg-muted hover:text-foreground'
}
</script>

<template>
  <header class="sticky top-0 z-20 border-b border-border/70 bg-background/85 backdrop-blur-xl">
    <div class="mx-auto flex h-16 max-w-7xl items-center gap-x-3 px-4 sm:px-6">
      <!-- Signed in, the navigation pushes the rest to the right; without it the logo does. -->
      <button class="brand-logo mr-auto flex h-16 items-center text-lg font-black tracking-[.16em]" :class="{ 'nav:mr-4': authenticated }" :aria-label="t('moneyLogHome')" @click="$emit('home')"><span class="text-primary">MONEY</span>LOG</button>
      <template v-if="authenticated">
        <!-- Narrower than all sections need side by side, they are in the bar at the bottom of the screen (MobileNavigation). -->
        <nav class="mr-auto hidden gap-1 nav:flex" :aria-label="t('dashboardSections')" data-main-navigation>
          <a
            v-for="section in sections"
            :key="section.name"
            :href="section.path"
            :class="[item, itemClass(section.name)]"
            :aria-current="active === section.name ? 'page' : undefined"
            :data-nav="section.name"
          >{{ section.label }}</a>
        </nav>
        <!-- Logging is a click away on every page. -->
        <button
          v-if="!managing"
          type="button"
          class="hidden h-9 items-center bg-primary px-3 text-sm font-bold text-primary-foreground shadow-[3px_3px_0_var(--hard-shadow)] transition hover:bg-foreground hover:text-background nav:inline-flex"
          data-header-log
          @click="openEntry()"
        >+ {{ t('logEntry') }}</button>
        <!-- The administrator keeps nothing of its own and is never told anything. -->
        <NotificationMenu v-if="!managing" />
      </template>
      <LoginMenu v-else />
      <SettingsMenu :authenticated="authenticated" :managing="managing" @logout="$emit('logout')" />
    </div>
  </header>
</template>
