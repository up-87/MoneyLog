<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { useAuth } from '../../composables/useAuth'
import { useNotice } from '../../composables/useNotice'
import { formatDate } from '../../lib/dateFormat'
import ConfirmDialog from '../common/ConfirmDialog.vue'
import LocalizedDateInput from '../common/LocalizedDateInput.vue'
import { Button } from '../ui/button'
import { FormMessage } from '../ui/form-message'
import { Input } from '../ui/input'

type Block = { id: string; pattern: string; note?: string; expiresAt?: string; createdBy?: string; createdAt: string; matchingAccounts: number }
type Draft = { pattern: string; note: string; expires: string }

/** The addresses that cannot register or be changed to; accounts that already have one stay as they are. */
const { t, locale } = useI18n()
const { apiFetch } = useAuth()
const { notify } = useNotice()
const blocks = ref<Block[]>([])
const added = ref<Draft>({ pattern: '', note: '', expires: '' })
const editing = ref<string>()
const draft = ref<Draft>({ pattern: '', note: '', expires: '' })
const removing = ref<Block>()
const busy = ref(false)
const error = ref('')

function body(value: Draft) {
  return JSON.stringify({
    pattern: value.pattern.trim(),
    note: value.note.trim() || undefined,
    // Valid to the end of the day chosen, in the reader's time zone.
    expiresAt: value.expires ? new Date(`${value.expires}T23:59:59`).toISOString() : undefined,
  })
}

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

function load() {
  return run(async () => {
    blocks.value = await apiFetch<Block[]>('/api/admin/email-blocks')
  })
}

function savedNotice(block: Block) {
  notify(block.matchingAccounts
    ? t('emailBlockSavedMatching', { count: block.matchingAccounts }, block.matchingAccounts)
    : t('choiceSaved'))
}

function add() {
  return run(async () => {
    const block = await apiFetch<Block>('/api/admin/email-blocks', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: body(added.value),
    })
    added.value = { pattern: '', note: '', expires: '' }
    savedNotice(block)
    blocks.value = await apiFetch<Block[]>('/api/admin/email-blocks')
  })
}

function edit(block: Block) {
  editing.value = block.id
  draft.value = { pattern: block.pattern, note: block.note ?? '', expires: block.expiresAt?.slice(0, 10) ?? '' }
}

function save(block: Block) {
  return run(async () => {
    const saved = await apiFetch<Block>(`/api/admin/email-blocks/${block.id}`, {
      method: 'PUT',
      headers: { 'Content-Type': 'application/json' },
      body: body(draft.value),
    })
    blocks.value = blocks.value.map(item => item.id === saved.id ? saved : item)
    editing.value = undefined
    savedNotice(saved)
  })
}

function remove() {
  const block = removing.value!
  return run(async () => {
    await apiFetch(`/api/admin/email-blocks/${block.id}`, { method: 'DELETE' })
    blocks.value = blocks.value.filter(item => item.id !== block.id)
    removing.value = undefined
  })
}

onMounted(load)
</script>

<template>
  <div class="grid gap-4" data-email-blocks>
    <form class="grid gap-3 rounded-2xl border bg-card p-4 text-xs font-bold text-muted-foreground sm:grid-cols-3" @submit.prevent="add">
      <label class="grid gap-1">{{ t('emailBlockPattern') }}<Input v-model="added.pattern" required maxlength="255" placeholder="*@example.com" :disabled="busy" data-new-block /></label>
      <label class="grid gap-1">{{ t('emailBlockNote') }}<Input v-model="added.note" maxlength="500" :disabled="busy" /></label>
      <label class="grid gap-1">{{ t('emailBlockExpires') }}<LocalizedDateInput :model-value="added.expires" :locale="locale" autocomplete="off" :disabled="busy" @update:model-value="added.expires = $event ?? ''" /></label>
      <span class="flex flex-wrap items-center gap-3 sm:col-span-3">
        <Button type="submit" size="sm" :disabled="busy || !added.pattern.trim()" data-add-block>{{ t('add') }}</Button>
        <span class="font-normal">{{ t('emailPatternHint') }}</span>
      </span>
    </form>
    <FormMessage :error="error" />
    <p v-if="!blocks.length && !busy" class="m-0 text-sm text-muted-foreground" data-no-blocks>{{ t('emailBlocksEmpty') }}</p>
    <ul v-else class="m-0 list-none divide-y rounded-2xl border bg-card p-0 text-sm">
      <li v-for="block in blocks" :key="block.id" class="px-4 py-3" :data-block="block.pattern">
        <form v-if="editing === block.id" class="grid gap-3 text-xs font-bold text-muted-foreground sm:grid-cols-3" @submit.prevent="save(block)">
          <label class="grid gap-1">{{ t('emailBlockPattern') }}<Input v-model="draft.pattern" required maxlength="255" :disabled="busy" data-edit-pattern /></label>
          <label class="grid gap-1">{{ t('emailBlockNote') }}<Input v-model="draft.note" maxlength="500" :disabled="busy" /></label>
          <label class="grid gap-1">{{ t('emailBlockExpires') }}<LocalizedDateInput :model-value="draft.expires" :locale="locale" autocomplete="off" :disabled="busy" @update:model-value="draft.expires = $event ?? ''" /></label>
          <span class="flex gap-2 sm:col-span-3">
            <Button type="submit" size="sm" :disabled="busy" data-save-block>{{ t('save') }}</Button>
            <Button type="button" size="sm" variant="ghost" :disabled="busy" @click="editing = undefined">{{ t('cancel') }}</Button>
          </span>
        </form>
        <div v-else class="flex flex-wrap items-start justify-between gap-2">
          <span class="grid min-w-0 gap-0.5">
            <strong class="font-mono [overflow-wrap:anywhere]">{{ block.pattern }}</strong>
            <span v-if="block.note" class="text-muted-foreground [overflow-wrap:anywhere]">{{ block.note }}</span>
            <span class="text-xs text-muted-foreground">
              <template v-if="block.createdBy">@{{ block.createdBy }} · </template>{{ formatDate(block.createdAt.slice(0, 10), 'DAY', locale) }}
              <template v-if="block.expiresAt"> · {{ t('emailBlockUntil', { date: formatDate(block.expiresAt.slice(0, 10), 'DAY', locale) }) }}</template>
              <template v-if="block.matchingAccounts"> · {{ t('emailBlockMatching', { count: block.matchingAccounts }, block.matchingAccounts) }}</template>
            </span>
          </span>
          <span class="flex gap-1">
            <Button type="button" size="sm" variant="ghost" :disabled="busy" data-edit-block @click="edit(block)">{{ t('edit') }}</Button>
            <Button type="button" size="sm" variant="ghost" class="text-destructive" :disabled="busy" data-remove-block @click="removing = block">{{ t('remove') }}</Button>
          </span>
        </div>
      </li>
    </ul>
    <ConfirmDialog
      v-if="removing"
      :title="t('emailBlockRemoveTitle', { pattern: removing.pattern })"
      :description="t('emailBlockRemoveDescription')"
      :confirm-label="t('remove')"
      :cancel-label="t('cancel')"
      :busy="busy"
      @confirm="remove"
      @cancel="removing = undefined"
    />
  </div>
</template>
