<script setup lang="ts">
import { onMounted, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import PageText from '../components/common/PageText.vue'
import { loadPage } from '../lib/pageTexts'
import type { PageValues } from '../lib/pageMarkdown'

/** Who runs the installation, as its administrator entered it in the settings. */
export type LegalNotice = { operatorName: string; address: string; contactEmail: string; hostingProvider: string; mailProvider: string }

/**
 * Legal notice and privacy policy of all Log apps, LogLib's `legal.md` in the reader's language, or the English one;
 * the German version prevails. Who runs MoneyLog, where and with whom comes from the
 * administrator's settings.
 */
const { t, locale } = useI18n()
const page = ref<{ source: string; locale: string }>()
const values = ref<PageValues>({})

// Only the reader's language is loaded; choosing another loads the page again.
watch(locale, async language => {
  const loaded = await loadPage('legal', language)
  if (locale.value === language) page.value = loaded
}, { immediate: true })

/**
 * The legal notice as the server hands it out: the contact address in two parts, before and after
 * the @, so harvesters looking for addresses miss it. Only the browser puts it together.
 */
type PublicLegalNotice = Omit<LegalNotice, 'contactEmail'> & { contact: string[] }

onMounted(async () => {
  try {
    const response = await fetch('/public/legal-notice')
    if (!response.ok) return
    const { contact, ...rest } = await response.json() as PublicLegalNotice
    values.value = { ...rest, contactEmail: contact.length === 2 ? contact.join('@') : '' }
  } catch {
    // Until the installation is set up, nothing is filled in yet.
  }
})
</script>

<template>
  <main class="mx-auto max-w-3xl px-4 py-12 sm:px-6" data-legal-page>
    <a href="/" class="text-sm font-bold text-primary hover:underline">← {{ t('backToMoneyLog') }}</a>

    <div v-if="page" class="legal mt-8 leading-relaxed" :lang="page.locale">
      <PageText :source="page.source" :values="values" />
    </div>
  </main>
</template>

<style scoped>
.legal :deep(h1) { margin: 2.5rem 0 0; font-size: 2.25rem; font-weight: 900; }
.legal :deep(h1:first-child) { margin-top: 0; }
.legal :deep(h2) { margin: 2rem 0 .5rem; font-size: 1.15rem; font-weight: 800; color: var(--primary); }
.legal :deep(p), .legal :deep(li) { color: var(--muted-foreground); }
.legal :deep(ul) { padding-left: 1.25rem; list-style: disc; }
.legal :deep(li + li) { margin-top: .5rem; }
.legal :deep(a) { color: var(--primary); text-decoration: underline; }
</style>
