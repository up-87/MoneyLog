<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useAuth } from '../../composables/useAuth'
import { useNotice } from '../../composables/useNotice'
import { vTooltip } from '../../directives/tooltip'
import { insertMarker, LINK_TARGETS, type Marker } from '../../lib/pageLinks'
import { LOGOS, pageNeeds, VALUE_NAMES } from '../../lib/pageMarkdown'
import { loadPage, type PageName } from '../../lib/pageTexts'
import { ownName } from '../../i18n'
import ConfirmDialog from '../common/ConfirmDialog.vue'
import OverlayDialog from '../common/OverlayDialog.vue'
import { Button } from '../ui/button'
import { FormMessage } from '../ui/form-message'
import { Input } from '../ui/input'
import LinkIcon from '../ui/icons/LinkIcon.vue'
import TermsVersionsAdmin from './TermsVersionsAdmin.vue'

/** The pages a link may go to whose sections the picker lists, by the page text they are in. */
const TARGET_PAGES: Record<string, PageName> = { '/help': 'help', '/impressum': 'legal', '/nutzungsbedingungen': 'terms' }
const MARKS = ['bold', 'italic', 'heading', 'list', 'toc', 'top'] as const
const TOOL = 'grid size-8 place-items-center rounded-md border border-transparent text-sm text-foreground hover:border-border hover:bg-background disabled:opacity-50'

/**
 * The editor of one page's text in one language: the text in [compare] beside it, as high, on phones
 * one or the other at a time; what the text still lacks of the sections and values the English one
 * has; buttons for the marks, a dialog for a link and a list of the values; and saving it as the
 * language's file. Pages fetch their text when opened, so nothing else is reloaded.
 */
const props = defineProps<{ language: string; compare: string; page: PageName }>()
const emit = defineEmits<{ saved: [] }>()
const { t } = useI18n()
const { apiFetch } = useAuth()
const { notify } = useNotice()

const english = ref('')
/** The page in the language it is compared with. */
const compared = ref('')
const text = ref('')
const area = ref<HTMLTextAreaElement>()
const busy = ref(false)
const error = ref('')
const resetting = ref(false)
/** On phones, where the two texts do not fit side by side: whether the one compared with is shown. */
const showCompared = ref(false)
/** The link being made in its dialog, with the part of the text it goes around. */
const link = ref<{ text: string; to: 'page' | 'address'; page: string; anchor: string; address: string; start: number; end: number }>()
const targetAnchors = ref<string[]>([])
const valuesOpen = ref(false)
const values = ref<HTMLElement>()
/** The page and language whose text the editor holds: Save and Reset act on its file. */
const loaded = ref<{ page: PageName; language: string }>()
/** Counts the loads, so that one overtaken by a later choice of page or language is dropped. */
let loads = 0
const current = computed(() => loaded.value?.page === props.page && loaded.value.language === props.language)
const path = computed(() => loaded.value && `i18n/${loaded.value.page}.${loaded.value.language}.md`)
/** What the English text has and this one lacks: sections by their anchors, values by their names. */
const needs = computed(() => {
  const wanted = pageNeeds(english.value)
  const have = pageNeeds(text.value)
  return [
    ...wanted.anchors.filter(name => !have.anchors.includes(name)).map(name => ({ name, anchor: true })),
    ...wanted.values.filter(name => !have.values.includes(name)).map(name => ({ name, anchor: false })),
  ]
})
const anyMissingAnchor = computed(() => needs.value.some(need => need.anchor))
const linkHref = computed(() => {
  const made = link.value
  if (!made) return ''
  if (made.to === 'address') return made.address.trim()
  return made.page ? made.page + (made.anchor ? `#${made.anchor}` : '') : ''
})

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

async function load() {
  const { page, language, compare } = props
  const ticket = ++loads
  // A language without a text of its own starts from the English one, as the server's file does.
  const [englishPage, own, other] = await Promise.all([loadPage(page, 'en'), loadPage(page, language), loadPage(page, compare)])
  if (ticket !== loads) return
  english.value = englishPage.source
  compared.value = other.source
  text.value = own.source
  loaded.value = { page, language }
}

/**
 * Puts [marker] into the text from [start] to [end], the selection unless given, and the cursor
 * behind it; neither the text nor the page scroll away from where one was writing.
 */
async function put(marker: Marker, start?: number, end?: number) {
  const field = area.value!
  const top = field.scrollTop
  const done = insertMarker(text.value, start ?? field.selectionStart, end ?? field.selectionEnd, marker)
  text.value = done.text
  await nextTick()
  field.focus({ preventScroll: true })
  field.setSelectionRange(done.cursor, done.cursor)
  field.scrollTop = top
}

function tool(kind: (typeof MARKS)[number]) {
  const firstMissing = needs.value.find(need => need.anchor)?.name ?? ''
  return put(kind === 'heading' ? { kind, anchor: firstMissing } : { kind })
}

/** How a need is named: a section by its anchor, a value in its curly brackets. */
function needLabel(need: { name: string; anchor: boolean }) {
  return need.anchor ? t('translationAdmin.editor.anchor', { name: need.name }) : `{${need.name}}`
}

function putNeed(need: { name: string; anchor: boolean }) {
  return put(need.anchor ? { kind: 'heading', anchor: need.name } : { kind: 'value', name: need.name })
}

function putValue(name: string) {
  valuesOpen.value = false
  return put({ kind: 'value', name })
}

/** Opens the dialog for a link around what is selected, which is its text to begin with. */
function openLink() {
  const field = area.value!
  const start = field.selectionStart
  const end = field.selectionEnd
  link.value = { text: text.value.slice(start, end), to: 'page', page: '', anchor: '', address: '', start, end }
}

function putLink() {
  const made = link.value
  const href = linkHref.value
  if (!made || !href) return
  link.value = undefined
  return put({ kind: 'link', href, text: made.text.trim() }, made.start, made.end)
}

/** The list of values closes when one clicks beside it. */
function closeValues(event: PointerEvent) {
  if (valuesOpen.value && !values.value?.contains(event.target as Node)) valuesOpen.value = false
}

function save() {
  const file = path.value
  if (!file || !current.value) return
  return run(async () => {
    const body = new FormData()
    body.append('file', new File([text.value], file.slice('i18n/'.length), { type: 'text/markdown' }))
    await apiFetch(`/api/admin/translations/file?path=${encodeURIComponent(file)}`, { method: 'PUT', body })
    await load()
    emit('saved')
  }, t('translationAdmin.editor.saved'))
}

function reset() {
  const file = path.value
  if (!file || !current.value) return
  return run(async () => {
    await apiFetch(`/api/admin/translations/file?path=${encodeURIComponent(file)}`, { method: 'DELETE' })
    resetting.value = false
    await load()
    emit('saved')
  }, t('translationAdmin.editor.wasReset'))
}

watch(() => [props.page, props.language, props.compare], () => run(load), { immediate: true })
// The sections of the page a link goes to are read from its English text.
watch(() => link.value?.page, async target => {
  if (link.value) link.value.anchor = ''
  const page = target ? TARGET_PAGES[target] : undefined
  targetAnchors.value = page ? pageNeeds((await loadPage(page, 'en')).source).anchors : []
})
onMounted(() => document.addEventListener('pointerdown', closeValues))
onBeforeUnmount(() => document.removeEventListener('pointerdown', closeValues))
</script>

<template>
  <div class="grid gap-3" data-page-editor>
    <FormMessage :error="error" />
    <div class="flex flex-wrap items-center gap-1 rounded-md border bg-muted/40 p-1" role="toolbar" :aria-label="t('translationAdmin.editor.tools')">
      <button
        v-for="kind in MARKS"
        :key="kind"
        type="button"
        :class="TOOL"
        :disabled="busy"
        :aria-label="t(`translationAdmin.editor.${kind}`)"
        v-tooltip="t(`translationAdmin.editor.${kind}`)"
        :data-page-tool="kind"
        @click="tool(kind)"
      >
        <span v-if="kind === 'bold'" class="font-black" aria-hidden="true">B</span>
        <span v-else-if="kind === 'italic'" class="font-serif italic" aria-hidden="true">I</span>
        <span v-else-if="kind === 'heading'" class="font-black" aria-hidden="true">H</span>
        <svg v-else-if="kind === 'list'" class="size-4" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" aria-hidden="true"><path d="M9 6h11M9 12h11M9 18h11" /><circle cx="4" cy="6" r="1" fill="currentColor" /><circle cx="4" cy="12" r="1" fill="currentColor" /><circle cx="4" cy="18" r="1" fill="currentColor" /></svg>
        <svg v-else-if="kind === 'toc'" class="size-4" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" aria-hidden="true"><path d="M4 6h16M8 12h12M8 18h12M4 12h.01M4 18h.01" /></svg>
        <svg v-else class="size-4" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M12 19V5m-6 6 6-6 6 6M5 3h14" /></svg>
      </button>
      <span class="mx-1 h-5 border-l" aria-hidden="true" />
      <button type="button" :class="TOOL" :disabled="busy" :aria-label="t('translationAdmin.editor.link')" v-tooltip="t('translationAdmin.editor.link')" data-page-tool="link" @click="openLink">
        <LinkIcon class="size-4" />
      </button>
      <span ref="values" class="relative" @keydown.esc="valuesOpen = false">
        <button
          type="button"
          :class="TOOL"
          class="font-mono"
          :disabled="busy"
          :aria-label="t('translationAdmin.editor.value')"
          :aria-expanded="valuesOpen"
          v-tooltip="t('translationAdmin.editor.value')"
          data-page-tool="value"
          @click="valuesOpen = !valuesOpen"
        >{}</button>
        <ul v-if="valuesOpen" class="absolute left-0 top-9 z-20 m-0 grid min-w-48 list-none gap-0.5 rounded-md border bg-card p-1 shadow-xl" data-page-values>
          <li v-for="name in VALUE_NAMES" :key="name">
            <button type="button" class="w-full rounded px-2 py-1.5 text-left font-mono text-xs hover:bg-muted" :data-page-value="name" @click="putValue(name)">{{ needLabel({ name, anchor: false }) }}</button>
          </li>
        </ul>
      </span>
      <button
        v-for="name in Object.keys(LOGOS)"
        :key="name"
        type="button"
        :class="TOOL"
        :disabled="busy"
        :aria-label="t('translationAdmin.editor.logo', { name })"
        v-tooltip="t('translationAdmin.editor.logo', { name })"
        data-page-tool="logo"
        @click="put({ kind: 'logo', name })"
      >
        <svg class="size-4" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><rect x="3" y="4" width="18" height="16" rx="2" /><circle cx="9" cy="10" r="2" /><path d="m21 16-5-5-9 9" /></svg>
      </button>
    </div>

    <!-- On phones one text at a time, switched here; wider, both side by side and as high. -->
    <div class="flex gap-1 md:hidden" role="group">
      <Button type="button" size="sm" :variant="showCompared ? 'outline' : 'default'" :aria-pressed="!showCompared" data-page-show-own @click="showCompared = false">{{ t('translationAdmin.editor.yours') }}</Button>
      <Button type="button" size="sm" :variant="showCompared ? 'default' : 'outline'" :aria-pressed="showCompared" data-page-show-compared @click="showCompared = true">{{ ownName(compare) }}</Button>
    </div>
    <div class="grid gap-3 md:grid-cols-2">
      <div class="min-w-0 content-start gap-1 md:grid" :class="showCompared ? 'grid' : 'hidden'">
        <span class="text-xs font-bold text-muted-foreground">{{ ownName(compare) }} ({{ compare }})</span>
        <pre class="m-0 h-[70vh] min-h-80 overflow-auto whitespace-pre-wrap rounded-md border bg-muted/40 p-3 font-mono text-xs leading-relaxed [overflow-wrap:anywhere]" :lang="compare" data-page-compare>{{ compared }}</pre>
      </div>
      <label class="min-w-0 content-start gap-1 md:grid" :class="showCompared ? 'hidden' : 'grid'">
        <span class="text-xs font-bold text-muted-foreground">{{ t('translationAdmin.editor.yours') }}</span>
        <textarea ref="area" v-model="text" class="h-[70vh] min-h-80 w-full resize-none rounded-md border bg-background p-3 font-mono text-xs leading-relaxed" :lang="language" :disabled="busy" data-page-source />
      </label>
    </div>

    <div v-if="needs.length" class="grid gap-1 text-sm" data-page-needs>
      <span class="text-xs font-bold text-muted-foreground">{{ t('translationAdmin.editor.needed') }}</span>
      <span class="text-xs text-muted-foreground">{{ t('translationAdmin.editor.neededHint') }}</span>
      <ul class="m-0 flex list-none flex-wrap gap-1 p-0">
        <li v-for="need in needs" :key="need.name">
          <button
            type="button"
            class="rounded-md border border-destructive px-2 py-1 text-xs text-destructive hover:bg-destructive/10"
            :data-page-need="need.name"
            @click="putNeed(need)"
          >{{ needLabel(need) }}</button>
        </li>
      </ul>
      <span v-if="anyMissingAnchor" class="text-xs text-muted-foreground" data-page-missing-hint>{{ t('translationAdmin.editor.missingAnchorHint') }}</span>
    </div>

    <div class="flex flex-wrap gap-2">
      <Button type="button" size="sm" :disabled="busy || !current" data-page-save @click="save">{{ t('translationAdmin.editor.save') }}</Button>
      <Button type="button" size="sm" variant="ghost" class="text-destructive" :disabled="busy || !current" data-page-reset @click="resetting = true">{{ t('translationAdmin.editor.reset') }}</Button>
    </div>

    <TermsVersionsAdmin v-if="page === 'terms'" />

    <OverlayDialog v-if="link" :label="t('translationAdmin.editor.link')" @close="link = undefined">
      <form class="mx-auto grid w-full max-w-md gap-4 rounded-3xl border bg-card p-6 shadow-2xl sm:p-8" data-page-link-dialog @submit.prevent="putLink">
        <h2 class="m-0 text-2xl font-black">{{ t('translationAdmin.editor.link') }}</h2>
        <label class="grid gap-1 text-xs font-bold text-muted-foreground">
          {{ t('translationAdmin.editor.linkText') }}
          <Input v-model="link.text" :placeholder="linkHref" data-page-link-text />
        </label>
        <fieldset class="m-0 grid gap-2 border-0 p-0">
          <legend class="mb-1 text-xs font-bold text-muted-foreground">{{ t('translationAdmin.editor.linkTo') }}</legend>
          <span class="flex flex-wrap gap-4 text-sm">
            <label class="flex items-center gap-2"><input v-model="link.to" type="radio" value="page" data-page-link-to="page">{{ t('translationAdmin.editor.linkPage') }}</label>
            <label class="flex items-center gap-2"><input v-model="link.to" type="radio" value="address" data-page-link-to="address">{{ t('translationAdmin.editor.linkUrl') }}</label>
          </span>
          <span v-if="link.to === 'page'" class="flex flex-wrap gap-2">
            <select v-model="link.page" class="h-9 rounded-md border bg-background px-2 text-sm" :aria-label="t('translationAdmin.editor.linkTarget')" data-page-link-target>
              <option value="" disabled>{{ t('translationAdmin.editor.linkTarget') }}</option>
              <option v-for="target in LINK_TARGETS" :key="target" :value="target">{{ target }}</option>
            </select>
            <select v-if="targetAnchors.length" v-model="link.anchor" class="h-9 rounded-md border bg-background px-2 text-sm" :aria-label="t('translationAdmin.editor.linkAnchor')" data-page-link-anchor>
              <option value="">{{ t('translationAdmin.editor.linkWholePage') }}</option>
              <option v-for="anchor in targetAnchors" :key="anchor" :value="anchor">{{ anchor }}</option>
            </select>
          </span>
          <Input v-else v-model="link.address" type="url" placeholder="https://…" :aria-label="t('translationAdmin.editor.linkUrl')" data-page-link-address />
        </fieldset>
        <div class="flex justify-end gap-3">
          <Button type="button" variant="outline" @click="link = undefined">{{ t('cancel') }}</Button>
          <Button type="submit" :disabled="!linkHref" data-page-link-insert>{{ t('translationAdmin.editor.linkInsert') }}</Button>
        </div>
      </form>
    </OverlayDialog>

    <ConfirmDialog
      v-if="resetting"
      :title="t('translationAdmin.editor.resetTitle')"
      :description="t('translationAdmin.editor.resetDescription')"
      :confirm-label="t('translationAdmin.editor.reset')"
      :cancel-label="t('cancel')"
      :busy="busy"
      @confirm="reset"
      @cancel="resetting = false"
    />
  </div>
</template>
