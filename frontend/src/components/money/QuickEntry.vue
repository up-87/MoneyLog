<script setup lang="ts">
import { computed, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { useEntryActions } from '../../composables/useEntryActions'
import { useMoney } from '../../composables/useMoney'
import { formatDate, todayIso } from '../../lib/dateFormat'
import { categoryName, chartColor, formatMoney, type Entry } from '../../lib/money'
import { parseQuickEntry, usualEntries, type UsualEntry } from '../../lib/quickEntry'

/**
 * Logs an entry from one line, e.g. "4,20 bakery": as it is typed, it shows what it will log, with
 * the payee's category; Enter logs it. Anything more goes to the full dialog, which opens with it.
 * Below, what is often spent ([recent] entries, newest first) logs again in one tap. Each can be undone.
 */
const props = defineProps<{ recent?: Entry[] }>()
const { t, locale } = useI18n()
const { settings, payees, categoryById, openEntry } = useMoney()
const { log: logEntry } = useEntryActions()
const usual = computed(() => usualEntries(props.recent ?? []))

const text = ref('')
const busy = ref(false)
const error = ref('')
const today = todayIso()
const parsed = computed(() => parseQuickEntry(text.value, settings.value.currency, payees.value, today))
const category = computed(() => {
  const id = parsed.value?.payee?.categoryId
  const found = id ? categoryById.value.get(id) : undefined
  return found?.kind === parsed.value?.kind ? found : undefined
})

async function log() {
  const entry = parsed.value
  if (!entry || busy.value) return
  busy.value = true
  error.value = ''
  try {
    await logEntry({
      kind: entry.kind,
      day: entry.day,
      amount: entry.amount,
      payeeId: entry.payee?.id,
      payeeName: entry.payeeName,
      payment: entry.kind === 'EXPENSE' ? settings.value.defaultPayment : undefined,
    })
    text.value = ''
  } catch (caught) {
    error.value = caught instanceof Error ? caught.message : t('requestFailed')
  } finally {
    busy.value = false
  }
}

/** One tap: what is usually spent there, today. */
async function logUsual(usual: UsualEntry) {
  if (busy.value) return
  busy.value = true
  error.value = ''
  try {
    const { entry } = usual
    await logEntry({ kind: 'EXPENSE', day: today, amount: usual.amount, payeeId: entry.payee?.id, categoryId: entry.categoryId, payment: entry.payment }, entry.payee?.name)
  } catch (caught) {
    error.value = caught instanceof Error ? caught.message : t('requestFailed')
  } finally {
    busy.value = false
  }
}

/** The full dialog, for a category, a note or a repeat. */
function more() {
  const entry = parsed.value
  openEntry(entry ? { kind: entry.kind, day: entry.day, amount: entry.amount, payeeId: entry.payee?.id, payeeName: entry.payeeName } : {})
}
</script>

<template>
  <form class="grid gap-2" data-quick-entry @submit.prevent="log">
    <label class="sr-only" for="quick-entry">{{ t('money.quick.label') }}</label>
    <div class="flex gap-2">
      <input
        id="quick-entry"
        v-model="text"
        class="h-11 min-w-0 flex-1 rounded-xl border bg-card px-4 text-base shadow-sm outline-none focus:border-primary"
        :placeholder="t('money.quick.placeholder')"
        autocomplete="off"
        enterkeyhint="done"
        :disabled="busy"
      />
      <button type="submit" class="h-11 shrink-0 rounded-xl bg-primary px-4 text-sm font-bold text-primary-foreground transition disabled:opacity-40" :disabled="!parsed || busy" data-quick-log>
        {{ t('money.quick.log') }}
      </button>
    </div>
    <p class="m-0 flex min-h-5 flex-wrap items-center gap-x-2 gap-y-1 text-sm text-muted-foreground" aria-live="polite" data-quick-preview>
      <template v-if="parsed">
        <strong class="tabular-nums" :class="parsed.kind === 'INCOME' ? 'text-primary' : 'text-foreground'">{{ parsed.kind === 'INCOME' ? '+' : '−' }} {{ formatMoney(parsed.amount, settings.currency, locale) }}</strong>
        <span v-if="parsed.payee">· {{ parsed.payee.name }}</span>
        <span v-else-if="parsed.payeeName">· {{ t('money.quick.newPayee', { name: parsed.payeeName }) }}</span>
        <span v-if="category" class="inline-flex items-center gap-1">· <span class="size-2.5 rounded-[2px]" :style="{ background: chartColor(category.color) }" aria-hidden="true" />{{ categoryName(category, t) }}</span>
        <span>· {{ parsed.day === today ? t('money.entry.today') : formatDate(parsed.day, 'DAY', locale) }}</span>
        <button type="button" class="ml-auto font-bold text-primary" data-quick-more @click="more">{{ t('money.quick.more') }} →</button>
      </template>
      <template v-else-if="error"><span class="text-destructive" role="alert">{{ error }}</span></template>
      <template v-else>{{ t('money.quick.hint') }}</template>
    </p>
    <!-- What is often spent, one tap each; it scrolls sideways on a phone rather than wrapping. -->
    <div v-if="usual.length" class="-mx-4 flex gap-2 overflow-x-auto px-4 pb-1 [scrollbar-width:none] sm:mx-0 sm:flex-wrap sm:px-0" :aria-label="t('money.quick.usual')" role="group" data-usual>
      <button
        v-for="item in usual"
        :key="item.entry.payee!.id"
        type="button"
        class="flex h-10 shrink-0 items-center gap-2 rounded-full border bg-card px-3 text-sm shadow-sm transition active:scale-95 disabled:opacity-50"
        :disabled="busy"
        :aria-label="t('money.quick.logUsual', { name: item.entry.payee!.name, amount: formatMoney(item.amount, settings.currency, locale) })"
        :data-usual-payee="item.entry.payee!.id"
        @click="logUsual(item)"
      >
        <span class="size-2.5 rounded-[2px]" :style="{ background: chartColor(item.entry.categoryId ? categoryById.get(item.entry.categoryId)?.color : 'gray') }" aria-hidden="true" />
        <strong class="max-w-32 truncate">{{ item.entry.payee!.name }}</strong>
        <span class="text-muted-foreground tabular-nums">{{ formatMoney(item.amount, settings.currency, locale) }}</span>
      </button>
    </div>
  </form>
</template>
