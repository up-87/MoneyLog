<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRoute } from 'vue-router'
import PageText from '../components/common/PageText.vue'
import { formatDate } from '../lib/dateFormat'
import { loadPage } from '../lib/pageTexts'
import { loadPublicPeer, servicesName, type PublicPeer } from '../composables/usePeer'

/**
 * The terms of service: the version asked for with `?version=`, else the one in force, in the
 * reader's language or English; the German version prevails. Where the server has no version yet,
 * the draft in the files shows.
 */
type Version = { version: string; languages: string[] }
const { t, locale } = useI18n()
const route = useRoute()
const versions = ref<Version[]>([])
const loaded = ref(false)
const shown = ref<Version>()
const page = ref<{ source: string; locale: string }>()
const failed = ref(false)
const peer = ref<PublicPeer>({ enabled: false })
loadPublicPeer().then(found => { peer.value = found })

const link =(version: string) => `/nutzungsbedingungen?version=${version}`
const today = () => new Date().toLocaleDateString('sv')
// The versions come newest first: the first already in force is the current one, the last still to come the next.
const inForce = computed(() => versions.value.find(v => v.version <= today()))
const upcoming = computed(() => versions.value.filter(v => v.version > today()).at(-1))
const wanted = computed(() => versions.value.find(v => v.version === route.query.version) ?? inForce.value)

onMounted(async () => {
  try {
    const response = await fetch('/public/terms')
    if (response.ok) versions.value = await response.json() as Version[]
  } catch {
    // Without the list, the draft shows.
  }
  loaded.value = true
})

// Only the reader's language is loaded; choosing another loads the text again.
watch([loaded, wanted, locale], async ([ready, version, language]) => {
  if (!ready) return
  let result: { source: string; locale: string } | undefined
  let error = false
  if (version) {
    const response = await fetch(`/public/terms/${version.version}/${language}`).catch(() => undefined)
    if (response?.ok) {
      const body = await response.json() as { language: string; text: string }
      result = { source: body.text, locale: body.language }
    }
  }
  // A version whose text is missing shows an error, never the draft under its date.
  if (version) error = !result
  else result = await loadPage('terms', language)
  if (locale.value !== language || wanted.value !== version) return
  shown.value = version
  failed.value = error
  page.value = result
}, { immediate: true })

// The date of the shown version, in the reader's date format, and what the terms cover.
const values = computed(() => ({
  termsDate: formatDate(shown.value?.version ?? '2026-10-30', 'DAY', locale.value),
  services: servicesName(peer.value, (own, other) => t('termsServices', { own, other })),
}))
</script>

<template>
  <main class="mx-auto w-full max-w-3xl px-4 py-8 sm:px-6">
    <a href="/" class="text-sm font-bold text-primary hover:underline">← {{ t('backToMoneyLog') }}</a>

    <p v-if="upcoming && upcoming !== shown" class="mt-6 rounded-lg bg-muted p-3 text-sm" data-terms-upcoming>
      <a :href="link(upcoming.version)" class="font-bold text-primary hover:underline">{{ t('termsUpcoming', { date: formatDate(upcoming.version, 'DAY', locale) }) }}</a>
    </p>

    <p v-if="failed" class="mt-8 text-sm font-bold text-destructive" role="alert" data-terms-error>{{ t('termsLoadFailed') }}</p>
    <div v-else-if="page" class="terms mt-8 leading-relaxed" :lang="page.locale" data-terms>
      <PageText :source="page.source" :values="values" />
    </div>

    <nav v-if="shown" class="mt-10 text-sm text-muted-foreground">
      <p data-terms-languages>{{ t('termsInLanguages', { languages: shown.languages.map(l => l.toUpperCase()).join(', ') }) }}</p>
      <p class="mt-3 font-bold">{{ t('termsVersions') }}</p>
      <ul class="mt-1" data-terms-versions>
        <li v-for="v in versions" :key="v.version">
          <a :href="link(v.version)" class="hover:underline" :class="{ 'font-bold': v === shown }">{{ formatDate(v.version, 'DAY', locale) }}</a>
        </li>
      </ul>
    </nav>
  </main>
</template>

<style scoped>
.terms :deep(h1) { margin: 0 0 1rem; font-size: 1.875rem; font-weight: 900; }
.terms :deep(h2) { margin: 2rem 0 0.5rem; font-size: 1.125rem; font-weight: 800; }
.terms :deep(p) { margin: 0 0 0.75rem; }
.terms :deep(ul) { margin: 0 0 0.75rem; padding-left: 1.25rem; list-style: disc; }
.terms :deep(li) { margin-bottom: 0.25rem; }
.terms :deep(a) { color: var(--primary); text-decoration: underline; }
</style>
