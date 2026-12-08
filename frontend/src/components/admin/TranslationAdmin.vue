<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useAuth } from '../../composables/useAuth'
import { useNotice } from '../../composables/useNotice'
import { readResponse } from '../../lib/httpResponse'
import { EDITABLE_PAGES, type PageName } from '../../lib/pageTexts'
import { hasLocale, loadLanguages, ownName, reloadLocale } from '../../i18n'
import ConfirmDialog from '../common/ConfirmDialog.vue'
import OverlayDialog from '../common/OverlayDialog.vue'
import PageTextEditor from './PageTextEditor.vue'
import { Button, buttonVariants } from '../ui/button'
import { FormMessage } from '../ui/form-message'
import { Input } from '../ui/input'

type Language = { code: string; bundled: boolean; flag: boolean }
type TranslationFile = {
  path: string; language?: string | null; bundled: boolean; inVolume: boolean; changed: boolean; database: boolean
  size?: number | null; modified?: string | null
}
type Overview = { folder: string; languages: Language[]; files: TranslationFile[] }
type Entry = { key: string; english: string; bundled?: string | null; value?: string | null }
type Entries = { language: string; file: string; entries: Entry[] }
/** The files whose texts are changed one by one here; the others are word lists, replaced as files. */
/** How many more texts a click shows. */
const PAGE = 100
const EDITABLE = ['ui', 'translationAdmin', 'termsAcceptance', 'texts', 'errors'] as const
type Editable = (typeof EDITABLE)[number]

/**
 * The languages of MoneyLog for the administrator: a language's texts beside those of another, a new
 * language to add and one added to take out, and, on a tab of their own, the files of the translations
 * folder in the data volume, the database's names of a language among them, to download, replace or
 * delete, to export, and to read anew.
 */
const { t, locale } = useI18n()
const { apiFetch, apiRequest } = useAuth()
const { notify } = useNotice()

const overview = ref<Overview>()
const language = ref('')
/** The language the texts are compared with, never the one edited. */
const compare = ref('en')
/** Its texts of the file edited, by key; empty for English, whose texts the entries bring. */
const compared = ref<Record<string, string>>({})
const TABS = ['texts', 'files'] as const
const tab = ref<(typeof TABS)[number]>('texts')
/** Whether the dialog for a new language is open. */
const creating = ref(false)
const file = ref<Editable>('ui')
/** The page whose Markdown text is edited instead of the entries, if one is chosen. */
const page = ref<PageName>()
const entries = ref<Entry[]>([])
/** What was typed, by key, until saved. */
const drafts = ref<Record<string, string>>({})
const filter = ref('')
const onlyMissing = ref(false)
/** How many texts are shown, more on request: a language has some two thousand. */
const shownCount = ref(PAGE)
const newCode = ref('')
const replacing = ref<TranslationFile>()
const removingLanguage = ref<Language>()
const busy = ref(false)
const error = ref('')
const languages = computed(() => overview.value?.languages ?? [])
const current = computed(() => languages.value.find(item => item.code === language.value))
const others = computed(() => languages.value.filter(item => item.code !== language.value))
/** What is edited, as the list offers it: a file of texts, or `page:help` for a page. */
const editing = computed({
  get: () => page.value ? `page:${page.value}` : file.value,
  set: (value: string) => {
    if (value.startsWith('page:')) page.value = value.slice('page:'.length) as PageName
    else {
      page.value = undefined
      file.value = value as Editable
    }
  },
})
/** The files a language is edited in; English messages are the keys of the others, so English has no errors file. */
const editable = computed(() => EDITABLE.filter(kind => !(kind === 'errors' && language.value === 'en')))
const files = computed(() => (overview.value?.files ?? []).filter(item => !item.language || item.language === language.value))
const changedKeys = computed(() => Object.keys(drafts.value).filter(key => drafts.value[key] !== (entries.value.find(entry => entry.key === key)?.value ?? '')))
const matching = computed(() => {
  const words = filter.value.trim().toLowerCase()
  return entries.value.filter(entry =>
    (!onlyMissing.value || !(drafts.value[entry.key] ?? entry.value ?? '').trim())
    && (!words || [entry.key, comparison(entry), drafts.value[entry.key] ?? entry.value ?? ''].some(text => text.toLowerCase().includes(words))))
})
const shown = computed(() => matching.value.slice(0, shownCount.value))
const translated = computed(() => entries.value.filter(entry => (entry.value ?? '').trim()).length)

async function run(action: () => Promise<void>, success?: string) {
  busy.value = true
  error.value = ''
  try {
    await action()
    if (success) notify(success)
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : t('requestFailed')
  } finally {
    busy.value = false
  }
}

function json(body: unknown): RequestInit {
  return { headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body) }
}

async function loadOverview() {
  overview.value = await apiFetch<Overview>('/api/admin/translations')
  if (!languages.value.some(item => item.code === language.value)) {
    language.value = languages.value.find(item => item.code !== 'en')?.code ?? 'en'
  }
}

async function loadEntries() {
  if (!language.value) return
  if (!editable.value.includes(file.value)) file.value = 'ui'
  const loaded = await apiFetch<Entries>(`/api/admin/translations/languages/${language.value}/${file.value}`)
  entries.value = loaded.entries
  drafts.value = {}
  shownCount.value = PAGE
  await loadCompared()
}

async function loadCompared() {
  if (compare.value === 'en') {
    compared.value = {}
    return
  }
  const loaded = await apiFetch<Entries>(`/api/admin/translations/languages/${compare.value}/${file.value}`)
  compared.value = Object.fromEntries(loaded.entries.filter(entry => entry.value?.trim()).map(entry => [entry.key, entry.value!]))
}

/** The text an entry is compared with; English where the language compared with has none. */
function comparison(entry: Entry) {
  return compared.value[entry.key] ?? entry.english
}

/** The pages show what was saved at once, in every language loaded. */
async function refreshPages() {
  await loadLanguages()
  await Promise.all([language.value, locale.value, 'en'].filter((code, index, all) => all.indexOf(code) === index && hasLocale(code)).map(code => reloadLocale(code).catch(() => undefined)))
}

function save() {
  return run(async () => {
    const changed = Object.fromEntries(changedKeys.value.map(key => [key, drafts.value[key]]))
    const saved = await apiFetch<Entries>(`/api/admin/translations/languages/${language.value}/${file.value}`, { method: 'PUT', ...json({ entries: changed }) })
    entries.value = saved.entries
    drafts.value = {}
    await loadOverview()
    if (['ui', 'translationAdmin', 'termsAcceptance'].includes(file.value)) await refreshPages()
  }, t('translationAdmin.saved'))
}

function createLanguage() {
  return run(async () => {
    const created = await apiFetch<Language>('/api/admin/translations/languages', { method: 'POST', ...json({ code: newCode.value }) })
    newCode.value = ''
    creating.value = false
    await loadOverview()
    language.value = created.code
    await refreshPages()
  }, t('translationAdmin.languageCreated'))
}

function deleteLanguage() {
  const removed = removingLanguage.value!
  return run(async () => {
    overview.value = await apiFetch<Overview>(`/api/admin/translations/languages/${removed.code}`, { method: 'DELETE' })
    removingLanguage.value = undefined
    language.value = ''
    await loadOverview()
    await loadLanguages()
  }, t('translationAdmin.languageDeleted'))
}

function reload() {
  return run(async () => {
    overview.value = await apiFetch<Overview>('/api/admin/translations/reload', { method: 'POST' })
    await loadEntries()
    await refreshPages()
  }, t('translationAdmin.wasReloaded'))
}

async function download(url: string, name: string) {
  const response = await apiRequest(url)
  if (!response.ok) await readResponse(response, t('requestFailed'))
  const link = document.createElement('a')
  link.href = URL.createObjectURL(await response.blob())
  link.download = name
  link.click()
  setTimeout(() => URL.revokeObjectURL(link.href))
}

function downloadFile(item: TranslationFile) {
  return run(() => download(`/api/admin/translations/file?path=${encodeURIComponent(item.path)}`, item.path.split('/').pop()!))
}

function exportFiles(all: boolean) {
  const query = all ? '' : `?language=${language.value}`
  return run(() => download(`/api/admin/translations/export${query}`, `moneylog-translations${all ? '' : `-${language.value}`}.zip`))
}

/** Writes the chosen file to [path] in the folder; a database file is taken into the database. */
function upload(path: string, chosen: File) {
  return run(async () => {
    const body = new FormData()
    body.append('file', chosen)
    overview.value = await apiFetch<Overview>(`/api/admin/translations/file?path=${encodeURIComponent(path)}`, { method: 'PUT', body })
    await loadEntries()
    await refreshPages()
  }, t('translationAdmin.fileSaved'))
}

function chosenFile(event: Event): File | undefined {
  const input = event.target as HTMLInputElement
  const chosen = input.files?.[0]
  input.value = ''
  return chosen
}

function uploadNew(event: Event) {
  const chosen = chosenFile(event)
  if (chosen) upload(`i18n/${chosen.name}`, chosen)
}

/** Writes the files of a chosen ZIP, e.g. a changed export, to the folder at once. */
function uploadArchive(event: Event) {
  const chosen = chosenFile(event)
  if (!chosen) return
  return run(async () => {
    const body = new FormData()
    body.append('file', chosen)
    const result = await apiFetch<{ written: string[]; overview: Overview }>('/api/admin/translations/import', { method: 'POST', body })
    overview.value = result.overview
    await loadEntries()
    await refreshPages()
    notify(t('translationAdmin.archiveSaved', { count: result.written.length }, result.written.length))
  })
}

function replace(item: TranslationFile, event: Event) {
  const chosen = chosenFile(event)
  if (chosen) upload(item.path, chosen)
}

function deleteFile() {
  const item = replacing.value!
  return run(async () => {
    overview.value = await apiFetch<Overview>(`/api/admin/translations/file?path=${encodeURIComponent(item.path)}`, { method: 'DELETE' })
    replacing.value = undefined
    await loadEntries()
    await refreshPages()
  }, item.bundled ? t('translationAdmin.fileReset') : t('translationAdmin.fileDeleted'))
}

function status(item: TranslationFile) {
  if (item.database) return t('translationAdmin.fileDatabase')
  if (!item.bundled) return t('translationAdmin.fileOwn')
  return item.changed ? t('translationAdmin.fileChanged') : t('translationAdmin.fileBundled')
}

// The language compared with is another one: English, or where English is edited the first other one.
watch(language, code => {
  if (compare.value === code || !languages.value.some(item => item.code === compare.value)) {
    compare.value = code === 'en' ? (others.value[0]?.code ?? 'en') : 'en'
  }
})
watch([language, file], () => run(loadEntries))
watch(compare, () => run(loadCompared))
watch([filter, onlyMissing], () => { shownCount.value = PAGE })
onMounted(() => run(async () => {
  await loadOverview()
  await loadEntries()
}))
</script>

<template>
  <div class="grid gap-4" data-translation-admin>
    <div class="grid gap-2 rounded-2xl border bg-card p-4 text-sm">
      <p class="m-0">{{ t('translationAdmin.intro') }}</p>
      <p v-if="overview" class="m-0 text-xs text-muted-foreground">{{ t('translationAdmin.folder') }} <code class="[overflow-wrap:anywhere]" data-translation-folder>{{ overview.folder }}</code></p>
      <p class="m-0 text-xs text-muted-foreground">{{ t('translationAdmin.folderHint') }}</p>
      <p class="m-0 text-xs text-muted-foreground">{{ t('translationAdmin.pagesHint') }}</p>
    </div>

    <div class="flex flex-wrap items-end gap-2 border-b" role="tablist">
      <button
        v-for="name in TABS"
        :key="name"
        type="button"
        role="tab"
        :aria-selected="tab === name"
        class="rounded-none border border-b-0 px-4 py-2 text-sm font-black"
        :class="tab === name ? 'border-primary bg-primary text-primary-foreground' : 'bg-card text-muted-foreground hover:text-foreground'"
        :data-translation-tab="name"
        @click="tab = name"
      >{{ t(name === 'texts' ? 'translationAdmin.texts' : 'translationAdmin.filesTab') }}</button>
      <Button type="button" size="sm" variant="outline" class="mb-1.5 ml-auto" :disabled="busy" data-new-language-open @click="creating = true">{{ t('translationAdmin.newLanguage') }}</Button>
    </div>
    <FormMessage v-if="!creating" :error="error" />

    <section v-if="tab === 'texts'" class="grid gap-3" role="tabpanel" data-translation-texts>
      <div class="flex flex-wrap items-end gap-3 rounded-2xl border bg-card p-4">
        <label class="grid gap-1 text-xs font-bold text-muted-foreground">
          {{ t('language') }}
          <select v-model="language" class="h-9 rounded-md border bg-background px-2 text-sm text-foreground" :disabled="busy" data-translation-language>
            <option v-for="item in languages" :key="item.code" :value="item.code">{{ ownName(item.code) }} ({{ item.code }})</option>
          </select>
        </label>
        <label class="grid gap-1 text-xs font-bold text-muted-foreground">
          {{ t('translationAdmin.compareWith') }}
          <select v-model="compare" class="h-9 rounded-md border bg-background px-2 text-sm text-foreground" :disabled="busy" data-translation-compare>
            <option v-for="item in others" :key="item.code" :value="item.code">{{ ownName(item.code) }} ({{ item.code }})</option>
          </select>
        </label>
        <label class="grid gap-1 text-xs font-bold text-muted-foreground">
          {{ t('translationAdmin.edit') }}
          <select v-model="editing" class="h-9 rounded-md border bg-background px-2 text-sm text-foreground" :disabled="busy" data-translation-edit>
            <optgroup :label="t('translationAdmin.texts')">
              <option v-for="kind in editable" :key="kind" :value="kind">{{ t(`translationAdmin.fileKind.${kind}`) }}</option>
            </optgroup>
            <optgroup :label="t('translationAdmin.pages')">
              <option v-for="name in EDITABLE_PAGES" :key="name" :value="`page:${name}`">{{ t(`translationAdmin.page.${name}`) }}</option>
            </optgroup>
          </select>
        </label>
      </div>
      <PageTextEditor v-if="page && language" :language="language" :compare="compare" :page="page" />
      <template v-else>
      <div class="flex flex-wrap items-center gap-3">
        <Input v-model="filter" class="max-w-sm" :placeholder="t('translationAdmin.filter')" data-translation-filter />
        <label class="flex items-center gap-2 text-sm"><input v-model="onlyMissing" type="checkbox" data-translation-missing>{{ t('translationAdmin.onlyMissing') }}</label>
        <span class="text-xs text-muted-foreground" data-translation-progress>{{ t('translationAdmin.progress', { translated, total: entries.length }) }}</span>
        <Button type="button" size="sm" class="ml-auto" :disabled="busy || !changedKeys.length" data-save-translations @click="save">{{ t('translationAdmin.save', { count: changedKeys.length }) }}</Button>
      </div>
      <ul class="m-0 list-none divide-y rounded-2xl border bg-card p-0 text-sm">
        <li v-for="entry in shown" :key="entry.key" class="grid gap-1 px-4 py-3 sm:grid-cols-2 sm:gap-4" :data-translation-key="entry.key">
          <span class="grid min-w-0 content-start gap-0.5">
            <code class="text-xs text-muted-foreground [overflow-wrap:anywhere]">{{ entry.key }}</code>
            <span class="whitespace-pre-line [overflow-wrap:anywhere]" :lang="entry.key in compared ? compare : 'en'" data-translation-compared>{{ comparison(entry) }}</span>
          </span>
          <textarea
            :value="drafts[entry.key] ?? entry.value ?? ''"
            rows="2"
            class="min-h-9 w-full rounded-md border bg-background px-2 py-1.5 text-sm"
            :placeholder="entry.english"
            :lang="language"
            :disabled="busy"
            :aria-label="entry.key"
            data-translation-value
            @input="drafts[entry.key] = ($event.target as HTMLTextAreaElement).value"
          />
        </li>
      </ul>
      <p v-if="!matching.length" class="m-0 text-sm text-muted-foreground">{{ t('translationAdmin.noTexts') }}</p>
      <Button v-if="matching.length > shown.length" type="button" size="sm" variant="ghost" class="w-fit" data-more-translations @click="shownCount += PAGE">
        {{ t('translationAdmin.showMore', { count: matching.length - shown.length }) }}
      </Button>
      <p class="m-0 text-xs text-muted-foreground">{{ t('translationAdmin.emptyHint') }}</p>
      </template>
    </section>

    <!-- What concerns every language first, then one language and its files. -->
    <section v-else class="grid gap-4" role="tabpanel" data-translation-files>
      <div class="grid gap-2 rounded-2xl border bg-card p-4" data-files-reload>
        <h2 class="m-0 text-lg font-black">{{ t('translationAdmin.reloadTitle') }}</h2>
        <p class="m-0 text-xs text-muted-foreground">{{ t('translationAdmin.reloadHint') }}</p>
        <Button type="button" size="sm" variant="outline" class="w-fit" :disabled="busy" data-reload-translations @click="reload">{{ t('translationAdmin.reload') }}</Button>
      </div>

      <div class="grid gap-3 rounded-2xl border bg-card p-4" data-files-upload>
        <h2 class="m-0 text-lg font-black">{{ t('translationAdmin.uploadTitle') }}</h2>
        <div class="grid gap-1">
          <label :class="buttonVariants({ variant: 'outline', size: 'sm' })" class="w-fit cursor-pointer">
            {{ t('translationAdmin.uploadArchive') }}
            <input type="file" class="sr-only" accept=".zip,application/zip" :disabled="busy" data-upload-archive @change="uploadArchive">
          </label>
          <p class="m-0 text-xs text-muted-foreground">{{ t('translationAdmin.uploadArchiveHint') }}</p>
        </div>
        <div class="grid gap-1">
          <span class="flex flex-wrap items-center gap-2">
            <label :class="buttonVariants({ variant: 'outline', size: 'sm' })" class="cursor-pointer">
              {{ t('translationAdmin.upload') }}
              <input type="file" class="sr-only" accept=".json,.svg,.md" :disabled="busy" data-upload-file @change="uploadNew">
            </label>
          </span>
          <p class="m-0 text-xs text-muted-foreground">{{ t('translationAdmin.uploadHint') }}</p>
        </div>
      </div>

      <div class="grid gap-2 rounded-2xl border bg-card p-4" data-files-export-all>
        <h2 class="m-0 text-lg font-black">{{ t('translationAdmin.exportTitle') }}</h2>
        <p class="m-0 text-xs text-muted-foreground">{{ t('translationAdmin.exportHint') }}</p>
        <Button type="button" size="sm" variant="outline" class="w-fit" :disabled="busy" data-export-all @click="exportFiles(true)">{{ t('translationAdmin.exportAll') }}</Button>
      </div>

      <div class="grid gap-3 rounded-2xl border bg-card p-4" data-files-language>
        <div class="flex flex-wrap items-end gap-3">
          <label class="grid gap-1 text-xs font-bold text-muted-foreground">
            {{ t('language') }}
            <select v-model="language" class="h-9 rounded-md border bg-background px-2 text-sm text-foreground" :disabled="busy" data-files-language-select>
              <option v-for="item in languages" :key="item.code" :value="item.code">{{ ownName(item.code) }} ({{ item.code }})</option>
            </select>
          </label>
          <Button type="button" size="sm" variant="outline" :disabled="busy || !language" data-export-language @click="exportFiles(false)">{{ t('translationAdmin.export', { language: language ? ownName(language) : '' }) }}</Button>
          <Button v-if="current && !current.bundled" type="button" size="sm" variant="ghost" class="ml-auto text-destructive" :disabled="busy" data-delete-language @click="removingLanguage = current">{{ t('translationAdmin.deleteLanguage') }}</Button>
        </div>
        <h3 class="m-0 mt-2 text-base font-black">{{ t('translationAdmin.files') }}</h3>
        <p class="m-0 text-xs text-muted-foreground">{{ t('translationAdmin.filesHint') }}</p>
        <ul class="m-0 list-none divide-y rounded-xl border p-0 text-sm">
          <li v-for="item in files" :key="item.path" class="flex flex-wrap items-center justify-between gap-2 px-4 py-2" :data-translation-path="item.path">
            <span class="grid min-w-0 gap-0.5">
              <code class="[overflow-wrap:anywhere]">{{ item.path }}</code>
              <span class="text-xs text-muted-foreground">{{ status(item) }}</span>
            </span>
            <span class="flex flex-wrap gap-1">
              <Button type="button" size="sm" variant="ghost" :disabled="busy" data-download-file @click="downloadFile(item)">{{ t('translationAdmin.download') }}</Button>
              <label :class="buttonVariants({ variant: 'ghost', size: 'sm' })" class="cursor-pointer">
                {{ t('translationAdmin.replace') }}
                <input type="file" class="sr-only" :accept="item.path.endsWith('.txt') ? '.txt' : item.path.endsWith('.md') ? '.md' : item.path.endsWith('.svg') ? '.svg' : '.json'" :disabled="busy" data-replace-file @change="replace(item, $event)">
              </label>
              <Button
                v-if="item.inVolume && (!item.bundled || item.changed)"
                type="button"
                size="sm"
                variant="ghost"
                class="text-destructive"
                :disabled="busy"
                data-delete-file
                @click="replacing = item"
              >{{ item.bundled ? t('translationAdmin.resetFile') : t('remove') }}</Button>
            </span>
          </li>
        </ul>
      </div>
    </section>

    <OverlayDialog v-if="creating" :label="t('translationAdmin.newLanguageTitle')" @close="creating = false">
      <form class="mx-auto grid w-full max-w-md gap-4 rounded-3xl border bg-card p-6 shadow-2xl sm:p-8" data-new-language-dialog @submit.prevent="createLanguage">
        <h2 class="m-0 text-2xl font-black">{{ t('translationAdmin.newLanguageTitle') }}</h2>
        <p class="m-0 text-sm leading-relaxed text-muted-foreground">{{ t('translationAdmin.newLanguageHint') }}</p>
        <label class="grid gap-1 text-xs font-bold text-muted-foreground">
          {{ t('translationAdmin.newLanguageCode') }}
          <Input v-model="newCode" class="w-24" maxlength="3" placeholder="fr" pattern="[a-zA-Z]{2,3}" :disabled="busy" autofocus data-new-language />
        </label>
        <FormMessage :error="error" />
        <div class="flex justify-end gap-3">
          <Button type="button" variant="outline" :disabled="busy" @click="creating = false">{{ t('cancel') }}</Button>
          <Button type="submit" :disabled="busy || !newCode.trim()" data-create-language>{{ t('add') }}</Button>
        </div>
      </form>
    </OverlayDialog>

    <ConfirmDialog
      v-if="removingLanguage"
      :title="t('translationAdmin.deleteLanguageTitle', { language: ownName(removingLanguage.code) })"
      :description="t('translationAdmin.deleteLanguageDescription')"
      :confirm-label="t('remove')"
      :cancel-label="t('cancel')"
      :busy="busy"
      @confirm="deleteLanguage"
      @cancel="removingLanguage = undefined"
    />
    <ConfirmDialog
      v-if="replacing"
      :title="replacing.bundled ? t('translationAdmin.resetFileTitle', { file: replacing.path }) : t('translationAdmin.deleteFileTitle', { file: replacing.path })"
      :description="replacing.bundled ? t('translationAdmin.resetFileDescription') : t('translationAdmin.deleteFileDescription')"
      :confirm-label="replacing.bundled ? t('translationAdmin.resetFile') : t('remove')"
      :cancel-label="t('cancel')"
      :busy="busy"
      @confirm="deleteFile"
      @cancel="replacing = undefined"
    />
  </div>
</template>
