<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useAuth } from '../../composables/useAuth'
import { ownName } from '../../i18n'
import { formatDate } from '../../lib/dateFormat'
import { loadPublicPeer, servicesName, type PublicPeer } from '../../composables/usePeer'
import ConfirmDialog from '../common/ConfirmDialog.vue'
import PageText from '../common/PageText.vue'
import { Button } from '../ui/button'
import { FormMessage } from '../ui/form-message'

/**
 * The versions of the terms for the administrator: the server's time (a version comes into force
 * at midnight in the server's zone), a list with how many accepted each, publishing a new version
 * from the drafts, withdrawing one still to come, adding a language to a version, emailing the
 * accounts about one, and reading any version in any of its languages without changing it. Each of
 * these but reading asks first. A language whose terms draft is still the English one is not offered.
 */
type Version = { version: string; mustAccept: boolean; publishedAt: string; announcedAt: string | null; languages: string[]; accepted: number }
type Overview = { serverTime: string; zone: string; versions: Version[]; draftLanguages: string[] }

const { t, locale } = useI18n()
const { apiFetch } = useAuth()

const versions = ref<Version[]>([])
/** The languages whose terms draft is their own, not still the English one. */
const draftLanguages = ref<string[]>([])
const zone = ref('UTC')
/** The server's clock is the client's plus this, from the moment the list was loaded. */
const offset = ref(0)
const now = ref(Date.now())
const busy = ref(false)
const error = ref('')
const status = ref('')
const publishDate = ref('')
const mustAccept = ref(false)
const withdrawing = ref<string>()
const publishing = ref(false)
const adding = ref<{ version: Version; language: string }>()
const announcing = ref<Version>()
const viewVersion = ref('')
const viewLanguage = ref('')
const viewText = ref('')
let timer: ReturnType<typeof setInterval> | undefined

const serverDate = computed(() => new Date(now.value + offset.value))
const serverToday = computed(() => new Intl.DateTimeFormat('sv', { timeZone: zone.value }).format(serverDate.value))
const serverClock = computed(() => new Intl.DateTimeFormat(locale.value, { dateStyle: 'medium', timeStyle: 'medium', timeZone: zone.value }).format(serverDate.value))
const viewed = computed(() => versions.value.find(v => v.version === viewVersion.value))
const peer = ref<PublicPeer>({ enabled: false })
loadPublicPeer().then(found => { peer.value = found })
const values = computed(() => ({
  termsDate: formatDate(viewVersion.value, 'DAY', locale.value),
  services: servicesName(peer.value, (own, other) => t('termsServices', { own, other })),
}))

/** A moment in the server's zone, e.g. when a version was emailed. */
const moment = (iso: string) => new Intl.DateTimeFormat(locale.value, { dateStyle: 'medium', timeStyle: 'short', timeZone: zone.value }).format(new Date(iso))
const missing = (version: Version) => draftLanguages.value.filter(language => !version.languages.includes(language))
/** What publishing the chosen date does, to confirm: whether it must be accepted, and that today's is in force at once for good. */
const publishDescription = computed(() => [
  t(mustAccept.value ? 'translationAdmin.terms.publishMustAccept' : 'translationAdmin.terms.publishOptional'),
  ...(publishDate.value === serverToday.value ? [t('translationAdmin.terms.publishToday')] : []),
].join(' '))

async function run(action: () => Promise<void>) {
  busy.value = true
  error.value = ''
  try {
    await action()
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : t('requestFailed')
  } finally {
    busy.value = false
  }
}

async function load() {
  const overview = await apiFetch<Overview>('/api/admin/terms')
  versions.value = overview.versions
  draftLanguages.value = overview.draftLanguages
  zone.value = overview.zone
  offset.value = new Date(overview.serverTime).getTime() - Date.now()
  now.value = Date.now()
}

const post = (body?: unknown): RequestInit => body === undefined
  ? { method: 'POST' }
  : { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body) }

function publish() {
  return run(async () => {
    await apiFetch('/api/admin/terms', post({ version: publishDate.value, mustAccept: mustAccept.value }))
    publishing.value = false
    status.value = t('translationAdmin.terms.published', { date: formatDate(publishDate.value, 'DAY', locale.value) })
    publishDate.value = ''
    mustAccept.value = false
    await load()
  })
}

function withdraw() {
  const version = withdrawing.value!
  return run(async () => {
    const result = await apiFetch<{ notified: number }>(`/api/admin/terms/${version}`, { method: 'DELETE' })
    withdrawing.value = undefined
    status.value = t('translationAdmin.terms.withdrawn', { count: result.notified }, result.notified)
    if (viewVersion.value === version) viewVersion.value = ''
    await load()
  })
}

function addLanguage() {
  const { version, language } = adding.value!
  return run(async () => {
    await apiFetch(`/api/admin/terms/${version.version}/languages/${language}`, post())
    adding.value = undefined
    await load()
  })
}

function announce() {
  const version = announcing.value!
  return run(async () => {
    const result = await apiFetch<{ recipients: number }>(`/api/admin/terms/${version.version}/announce`, post())
    announcing.value = undefined
    status.value = t('translationAdmin.terms.announced', { count: result.recipients }, result.recipients)
    await load()
  })
}

// Choosing a version picks the reader's language where it has one, else the first it has.
watch(viewVersion, version => {
  const languages = viewed.value?.languages ?? []
  viewLanguage.value = languages.includes(locale.value) ? locale.value : languages[0] ?? ''
  if (!version) viewText.value = ''
})

watch([viewVersion, viewLanguage], async ([version, language]) => {
  if (!version || !language) return
  try {
    const result = await apiFetch<{ text: string }>(`/api/admin/terms/${version}/${language}`)
    if (viewVersion.value === version && viewLanguage.value === language) viewText.value = result.text
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : t('requestFailed')
  }
})

onMounted(() => {
  run(load)
  timer = setInterval(() => { now.value = Date.now() }, 1000)
})
onBeforeUnmount(() => clearInterval(timer))
</script>

<template>
  <section class="grid gap-4 border-t pt-4" data-terms-versions>
    <h3 class="m-0 text-base font-black">{{ t('translationAdmin.terms.title') }}</h3>
    <p class="m-0 text-sm text-muted-foreground">
      {{ t('translationAdmin.terms.serverTime') }} <strong data-server-time>{{ serverClock }}</strong> ({{ zone }}). {{ t('translationAdmin.terms.activeAtMidnight') }}
    </p>
    <FormMessage :error="error" />
    <p v-if="status" class="m-0 text-sm font-bold text-primary" role="status" data-terms-status>{{ status }}</p>

    <form class="flex flex-wrap items-end gap-3" @submit.prevent="publishing = true">
      <label class="grid gap-1 text-xs font-bold text-muted-foreground">
        {{ t('translationAdmin.terms.date') }}
        <input v-model="publishDate" type="date" :min="serverToday" required class="h-8 rounded-md border bg-background px-2 text-sm font-normal text-foreground" data-terms-date>
      </label>
      <label class="flex items-center gap-2 pb-1 text-sm">
        <input v-model="mustAccept" type="checkbox" data-terms-must-accept>
        {{ t('translationAdmin.terms.mustAccept') }}
      </label>
      <Button type="submit" size="sm" :disabled="busy || !publishDate" data-terms-publish>{{ t('translationAdmin.terms.publish') }}</Button>
    </form>

    <div class="overflow-x-auto">
      <table class="w-full text-left text-sm">
        <thead>
          <tr class="text-xs text-muted-foreground">
            <th class="p-1">{{ t('translationAdmin.terms.date') }}</th>
            <th class="p-1">{{ t('translationAdmin.terms.flag') }}</th>
            <th class="p-1">{{ t('translationAdmin.terms.languages') }}</th>
            <th class="p-1">{{ t('translationAdmin.terms.accepted') }}</th>
            <th class="p-1">{{ t('translationAdmin.terms.emailed') }}</th>
            <th class="p-1" />
          </tr>
        </thead>
        <tbody>
          <tr v-for="version in versions" :key="version.version" class="border-t align-top" :data-terms-row="version.version">
            <td class="p-1 font-bold">{{ formatDate(version.version, 'DAY', locale) }}</td>
            <td class="p-1">{{ version.mustAccept ? t('translationAdmin.terms.mustAccept') : t('translationAdmin.terms.optional') }}</td>
            <td class="p-1">{{ version.languages.map(language => language.toUpperCase()).join(', ') }}</td>
            <td class="p-1" data-terms-accepted>{{ version.accepted }}</td>
            <td class="p-1" data-terms-emailed>{{ version.announcedAt ? moment(version.announcedAt) : '–' }}</td>
            <td class="p-1">
              <div class="flex flex-wrap gap-1">
                <Button v-for="language in missing(version)" :key="language" type="button" size="sm" variant="outline" :disabled="busy" :data-terms-add="language" @click="adding = { version, language }">{{ t('translationAdmin.terms.add', { language: ownName(language) }) }}</Button>
                <Button type="button" size="sm" variant="outline" :disabled="busy" data-terms-announce @click="announcing = version">{{ t('translationAdmin.terms.announce') }}</Button>
                <Button v-if="version.version > serverToday" type="button" size="sm" variant="ghost" class="text-destructive" :disabled="busy" data-terms-withdraw @click="withdrawing = version.version">{{ t('translationAdmin.terms.withdraw') }}</Button>
              </div>
            </td>
          </tr>
        </tbody>
      </table>
    </div>

    <div class="grid gap-2">
      <span class="text-xs font-bold text-muted-foreground">{{ t('translationAdmin.terms.read') }}</span>
      <div class="flex flex-wrap gap-2">
        <select v-model="viewVersion" class="h-8 rounded-md border bg-background px-2 text-sm" :aria-label="t('translationAdmin.terms.date')" data-terms-view-version>
          <option value="" disabled>{{ t('translationAdmin.terms.chooseVersion') }}</option>
          <option v-for="version in versions" :key="version.version" :value="version.version">{{ formatDate(version.version, 'DAY', locale) }}</option>
        </select>
        <select v-if="viewed" v-model="viewLanguage" class="h-8 rounded-md border bg-background px-2 text-sm" :aria-label="t('translationAdmin.terms.languages')" data-terms-view-language>
          <option v-for="language in viewed.languages" :key="language" :value="language">{{ ownName(language) }}</option>
        </select>
      </div>
      <div v-if="viewVersion && viewText" class="max-h-[32rem] overflow-auto rounded-md border bg-muted/40 p-3 text-sm leading-relaxed" :lang="viewLanguage" data-terms-view>
        <PageText :source="viewText" :values="values" />
      </div>
    </div>

    <ConfirmDialog
      v-if="publishing"
      :title="t('translationAdmin.terms.publishTitle', { date: formatDate(publishDate, 'DAY', locale) })"
      :description="publishDescription"
      :confirm-label="t('translationAdmin.terms.publish')"
      :cancel-label="t('cancel')"
      :busy="busy"
      :error="error"
      @confirm="publish"
      @cancel="publishing = false"
    />
    <ConfirmDialog
      v-if="adding"
      :title="t('translationAdmin.terms.addTitle', { language: ownName(adding.language), date: formatDate(adding.version.version, 'DAY', locale) })"
      :description="t('translationAdmin.terms.addDescription')"
      :confirm-label="t('translationAdmin.terms.add', { language: ownName(adding.language) })"
      :cancel-label="t('cancel')"
      :busy="busy"
      :error="error"
      @confirm="addLanguage"
      @cancel="adding = undefined"
    />
    <ConfirmDialog
      v-if="withdrawing"
      :title="t('translationAdmin.terms.withdrawTitle', { date: formatDate(withdrawing, 'DAY', locale) })"
      :description="t('translationAdmin.terms.withdrawDescription')"
      :confirm-label="t('translationAdmin.terms.withdraw')"
      :cancel-label="t('cancel')"
      :busy="busy"
      :error="error"
      @confirm="withdraw"
      @cancel="withdrawing = undefined"
    />
    <ConfirmDialog
      v-if="announcing"
      :title="t('translationAdmin.terms.announceTitle', { date: formatDate(announcing.version, 'DAY', locale) })"
      :description="announcing.announcedAt ? t('translationAdmin.terms.announceAgain', { sent: moment(announcing.announcedAt) }) : t('translationAdmin.terms.announceDescription')"
      :confirm-label="t('translationAdmin.terms.announce')"
      :cancel-label="t('cancel')"
      :busy="busy"
      :error="error"
      @confirm="announce"
      @cancel="announcing = undefined"
    />
  </section>
</template>
