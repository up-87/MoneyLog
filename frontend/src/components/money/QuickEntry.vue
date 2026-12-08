<script setup lang="ts">
import { computed, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { useAuth } from '../../composables/useAuth'
import { useMoney } from '../../composables/useMoney'
import { useNotice } from '../../composables/useNotice'
import { formatDate, todayIso } from '../../lib/dateFormat'
import { categoryName, chartColor, formatMoney } from '../../lib/money'
import { parseQuickEntry } from '../../lib/quickEntry'

/**
 * Logs an entry from one line, e.g. "4,20 bakery": as it is typed, it shows what it will log, with
 * the payee's category; Enter logs it. Anything more goes to the full dialog, which opens with it.
 */
const { t, locale } = useI18n()
const { apiFetch } = useAuth()
const { notify } = useNotice()
const { settings, payees, categoryById, changed, openEntry } = useMoney()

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
    await apiFetch('/api/money/entries', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({
        kind: entry.kind,
        day: entry.day,
        amount: entry.amount,
        payeeId: entry.payee?.id,
        payeeName: entry.payeeName,
        payment: entry.kind === 'EXPENSE' ? settings.value.defaultPayment ?? undefined : undefined,
      }),
    })
    notify(t(entry.kind === 'EXPENSE' ? 'money.entry.loggedExpense' : 'money.entry.loggedIncome'))
    text.value = ''
    await changed()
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
  </form>
</template>
