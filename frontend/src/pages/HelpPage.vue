<script setup lang="ts">
import { ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import PageText from '../components/common/PageText.vue'
import { loadPage } from '../lib/pageTexts'

/**
 * How MoneyLog is used, from the reader's language's `help.md`, or the English one. Every language
 * has the same section anchors, so a link to a section works whichever language is chosen.
 */
const { t, locale } = useI18n()
const page = ref<{ source: string; locale: string }>()

// Only the reader's language is loaded; choosing another loads the page again.
watch(locale, async language => {
  const loaded = await loadPage('help', language)
  if (locale.value === language) page.value = loaded
}, { immediate: true })
</script>

<template>
  <main class="mx-auto max-w-3xl px-4 py-12 sm:px-6" data-help-page>
    <a href="/" class="text-sm font-bold text-primary hover:underline">← {{ t('backToMoneyLog') }}</a>

    <div v-if="page" class="help mt-8 leading-relaxed" :lang="page.locale">
      <PageText :source="page.source" />
    </div>
  </main>
</template>

<style scoped>
.help :deep(h1) { margin: 0; font-size: 2.25rem; font-weight: 900; }
.help :deep(h2) { margin: 0; font-size: 1.15rem; font-weight: 800; color: var(--primary); }
.help :deep(p), .help :deep(li) { color: var(--muted-foreground); }
.help :deep(strong) { color: var(--foreground); }
.help :deep(ul) { padding-left: 1.25rem; list-style: disc; }
.help :deep(li + li) { margin-top: .5rem; }
.help :deep(a) { color: var(--primary); text-decoration: underline; }
.help :deep(.section-head) { display: flex; align-items: baseline; justify-content: space-between; gap: 1rem; margin: 2.5rem 0 .5rem; }
.help :deep(.to-top) { flex-shrink: 0; font-size: .75rem; font-weight: 700; text-decoration: none; color: var(--muted-foreground); }
.help :deep(.to-top:hover) { color: var(--primary); text-decoration: underline; }
.help :deep(.toc) { margin-top: 1.5rem; padding: 1rem 1.25rem; border: 1px solid var(--border); background: var(--card); }
.help :deep(.toc ol) { margin: 0; padding-left: 1.25rem; list-style: decimal; columns: 2 14rem; column-gap: 2rem; }
.help :deep(.toc li), .help :deep(.toc li + li) { margin: 0 0 .35rem; break-inside: avoid; }
.help :deep(.toc a) { text-decoration: none; font-weight: 700; }
.help :deep(.toc a:hover) { text-decoration: underline; }
</style>
