<script setup lang="ts">
import { useI18n } from 'vue-i18n'

/** The parts of managing the money, side by side: the categories (with the settings), the payees and importing a bank statement. */
defineProps<{ current: 'categories' | 'payees' | 'import' }>()
const { t } = useI18n()
const tabs = [
  { name: 'categories', path: '/categories', label: 'money.categories' },
  { name: 'payees', path: '/payees', label: 'money.payees' },
  { name: 'import', path: '/import', label: 'money.import.tab' },
] as const
</script>

<template>
  <nav class="mb-6 flex gap-1 border-b" :aria-label="t('manageSection')" data-manage-tabs>
    <a
      v-for="tab in tabs"
      :key="tab.name"
      :href="tab.path"
      class="-mb-px border-b-2 px-3 py-2 text-sm font-bold no-underline transition"
      :class="current === tab.name ? 'border-primary text-foreground' : 'border-transparent text-muted-foreground hover:text-foreground'"
      :aria-current="current === tab.name ? 'page' : undefined"
      :data-manage-tab="tab.name"
    >{{ t(tab.label) }}</a>
  </nav>
</template>
