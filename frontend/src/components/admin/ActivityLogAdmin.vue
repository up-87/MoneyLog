<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { useAuth } from '../../composables/useAuth'
import { Button } from '../ui/button'
import { FormMessage } from '../ui/form-message'
import { Input } from '../ui/input'
import LocalizedDateInput from '../common/LocalizedDateInput.vue'

type Entry = { id: string; actor?: string; action: string; targetType: string; targetLabel?: string; detail?: string; createdAt: string }

const ACTIONS = [
  'ACCOUNT_CREATED', 'ACCOUNT_DELETED', 'ROLE_CHANGED',
  'EMAIL_BLOCK_ADDED', 'EMAIL_BLOCK_CHANGED', 'EMAIL_BLOCK_REMOVED',
  'PEER_CONFLICT',
] as const

/** What happened to MoneyLog's accounts and blocked addresses, newest first. */
const { t, locale } = useI18n()
const { apiFetch } = useAuth()
const entries = ref<Entry[]>([])
const action = ref('')
const actor = ref('')
const query = ref('')
const from = ref('')
const to = ref('')
const page = ref(1)
const totalPages = ref(1)
const busy = ref(false)
const error = ref('')

function moment(value: string) {
  return new Date(value).toLocaleString(locale.value, { dateStyle: 'medium', timeStyle: 'short' })
}

async function load() {
  busy.value = true
  error.value = ''
  try {
    const parameters = new URLSearchParams({ page: String(page.value), size: '50' })
    if (action.value) parameters.set('action', action.value)
    if (actor.value.trim()) parameters.set('actor', actor.value.trim())
    if (query.value.trim()) parameters.set('q', query.value.trim())
    if (from.value) parameters.set('from', from.value)
    if (to.value) parameters.set('to', to.value)
    const result = await apiFetch<{ items: Entry[]; totalPages: number }>(`/api/admin/activity?${parameters}`)
    entries.value = result.items
    totalPages.value = Math.max(result.totalPages, 1)
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : t('requestFailed')
  } finally {
    busy.value = false
  }
}

function filter() {
  page.value = 1
  return load()
}

onMounted(load)
</script>

<template>
  <div class="grid gap-4" data-activity-log>
    <form class="grid gap-3 rounded-2xl border bg-card p-4 text-xs font-bold text-muted-foreground sm:grid-cols-3" @submit.prevent="filter">
      <label class="grid gap-1">{{ t('logAction') }}
        <select v-model="action" class="h-10 rounded-md border bg-background px-3 text-sm font-normal text-foreground" data-log-action @change="filter">
          <option value="">{{ t('logAllActions') }}</option>
          <option v-for="item in ACTIONS" :key="item" :value="item">{{ t(`activityAction.${item}`) }}</option>
        </select>
      </label>
      <label class="grid gap-1">{{ t('logActor') }}<Input v-model="actor" data-log-actor /></label>
      <label class="grid gap-1">{{ t('logSearch') }}<Input v-model="query" data-log-query /></label>
      <label class="grid gap-1">{{ t('logFrom') }}<LocalizedDateInput :model-value="from" :locale="locale" autocomplete="off" data-log-from @update:model-value="from = $event ?? ''" /></label>
      <label class="grid gap-1">{{ t('logTo') }}<LocalizedDateInput :model-value="to" :locale="locale" autocomplete="off" data-log-to @update:model-value="to = $event ?? ''" /></label>
      <span class="flex items-end"><Button type="submit" size="sm" :disabled="busy" data-log-filter>{{ t('search') }}</Button></span>
    </form>
    <FormMessage :error="error" />
    <p v-if="!entries.length && !busy" class="m-0 text-sm text-muted-foreground" data-no-log>{{ t('logEmpty') }}</p>
    <ul v-else class="m-0 list-none divide-y rounded-2xl border bg-card p-0 text-sm">
      <li v-for="entry in entries" :key="entry.id" class="grid gap-0.5 px-4 py-3" data-log-entry>
        <span><strong>{{ t(`activityAction.${entry.action}`) }}</strong><template v-if="entry.targetLabel"> · {{ entry.targetLabel }}</template></span>
        <span v-if="entry.detail" class="text-muted-foreground [overflow-wrap:anywhere]">{{ entry.detail }}</span>
        <span class="text-xs text-muted-foreground">{{ entry.actor ? `@${entry.actor}` : t('logNobody') }} · {{ moment(entry.createdAt) }}</span>
      </li>
    </ul>
    <div v-if="totalPages > 1" class="flex items-center gap-2 text-sm">
      <Button type="button" size="sm" variant="outline" :disabled="busy || page <= 1" @click="page--; load()">←</Button>
      <span>{{ page }} / {{ totalPages }}</span>
      <Button type="button" size="sm" variant="outline" :disabled="busy || page >= totalPages" @click="page++; load()">→</Button>
    </div>
    <p class="m-0 text-xs text-muted-foreground">{{ t('logHint') }}</p>
  </div>
</template>
