<script setup lang="ts">
import { computed, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { useAuth } from '../composables/useAuth'
import { useMoney } from '../composables/useMoney'
import { useNotice } from '../composables/useNotice'
import { formatDate } from '../lib/dateFormat'
import { decodeStatement, parseDkb, suggestPayee, type Statement, type StatementRow } from '../lib/bankImport'
import { isCamt, parseCamt } from '../lib/camtImport'
import { layoutComplete, readCsv, sniffCsv, type CsvFile, type CsvLayout, type DateOrder } from '../lib/csvImport'
import { amountSign, amountTone, categorized, categoryName, formatMoney, type MoneyKind, type PayeeKind } from '../lib/money'
import ManageTabs from '../components/money/ManageTabs.vue'
import { Button } from '../components/ui/button'
import { Input } from '../components/ui/input'
import { FormMessage } from '../components/ui/form-message'

/**
 * Imports a bank statement: DKB's CSV, CAMT.053, or any bank's CSV once its columns are named. The
 * file is read here, in the browser; each row is offered as an entry with the payee, category and
 * kind it likely is, to be checked. Rows imported before are left out.
 */
const { t, locale } = useI18n()
const { apiFetch } = useAuth()
const { notify } = useNotice()
const { settings, payees, expenseCategories, incomeCategories, load, changed } = useMoney()

type Item = {
  row: StatementRow
  kind: MoneyKind
  selected: boolean
  /** Imported before, from this file or another holding the same row. */
  known: boolean
  payeeName: string
  payeeKind: PayeeKind
  categoryId: string
}

const statement = ref<Statement>()
const items = ref<Item[]>([])
const fileName = ref('')
const error = ref('')
const reading = ref(false)
const importing = ref(false)
/** Another bank's CSV, while its columns are being named. */
const csvFile = ref<CsvFile>()
const layout = ref<CsvLayout>()

const fresh = computed(() => items.value.filter(item => !item.known))
const chosen = computed(() => fresh.value.filter(item => item.selected))
const currency = computed(() => statement.value?.currency ?? settings.value.currency)
const money = (amount: number) => formatMoney(amount, currency.value, locale.value)
const dateOrders: DateOrder[] = ['DMY', 'MDY', 'YMD']
const fields = ['day', 'amount', 'debit', 'credit', 'payee', 'purpose'] as const
/** A column's name with what its first booking holds, to tell the columns apart. */
const columns = computed(() => {
  const file = csvFile.value
  if (!file || !layout.value) return []
  const sample = file.rows[layout.value.headerRow + 1] ?? []
  return file.header.map((name, index) => ({ index, label: sample[index]?.trim() ? `${name || index + 1} (${sample[index]!.trim().slice(0, 24)})` : name || String(index + 1) }))
})

/** The kinds a row may be: money out is spent or put aside, money in received or taken back. */
const kindsFor = (row: StatementRow): MoneyKind[] => row.amount < 0 ? ['EXPENSE', 'SAVING'] : ['INCOME', 'WITHDRAWAL']

async function choose(event: Event) {
  const input = event.target as HTMLInputElement
  const file = input.files?.[0]
  if (!file) return
  error.value = ''
  statement.value = undefined
  items.value = []
  csvFile.value = undefined
  layout.value = undefined
  fileName.value = file.name
  reading.value = true
  try {
    await load()
    const text = decodeStatement(await file.arrayBuffer())
    const read = isCamt(text) ? await parseCamt(text) : await parseDkb(text)
    if (read) {
      await offer(read)
      return
    }
    const sniffed = isCamt(text) ? undefined : sniffCsv(text)
    if (!sniffed) {
      error.value = t('money.import.unknownFile')
      return
    }
    csvFile.value = sniffed
    layout.value = { ...sniffed.layout }
  } catch (caught) {
    error.value = caught instanceof Error ? caught.message : t('requestFailed')
  } finally {
    reading.value = false
    input.value = ''
  }
}

/** Reads another bank's CSV as its columns were named. */
async function readColumns() {
  if (!csvFile.value || !layout.value) return
  reading.value = true
  error.value = ''
  try {
    const read = await readCsv(csvFile.value, layout.value)
    if (!read.rows.length) {
      error.value = t('money.import.noRows')
      return
    }
    csvFile.value = undefined
    await offer(read)
  } catch (caught) {
    error.value = caught instanceof Error ? caught.message : t('requestFailed')
  } finally {
    reading.value = false
  }
}

/** Offers a statement's rows, those imported before marked so. */
async function offer(read: Statement) {
  const { refs } = read.rows.length
    ? await apiFetch<{ refs: string[] }>('/api/money/entries/import/known', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ refs: read.rows.map(row => row.ref) }),
    })
    : { refs: [] }
  const known = new Set(refs)
  statement.value = read
  items.value = read.rows.map(row => {
    const [spending, saving] = kindsFor(row)
    const kind = row.saving ? saving! : spending!
    const suggestion = suggestPayee(row, payees.value)
    const categories = kind === 'EXPENSE' ? expenseCategories.value : incomeCategories.value
    const categoryId = categorized(kind) && categories.some(category => category.id === suggestion.payee?.categoryId) ? suggestion.payee!.categoryId! : ''
    return { row, kind, selected: !row.transfer, known: known.has(row.ref), payeeName: suggestion.name, payeeKind: suggestion.kind, categoryId }
  })
}

function selectAll(selected: boolean) {
  fresh.value.forEach(item => { item.selected = selected })
}

async function importChosen() {
  importing.value = true
  error.value = ''
  try {
    const rows = chosen.value.map(item => ({
      ref: item.row.ref,
      entry: {
        kind: item.kind,
        day: item.row.day,
        amount: Math.abs(item.row.amount),
        payeeName: item.payeeName.trim() || null,
        payeeKind: item.payeeKind,
        categoryId: categorized(item.kind) ? item.categoryId || null : null,
        payment: item.row.payment,
        note: item.row.purpose.slice(0, 2000) || null,
      },
    }))
    const result = await apiFetch<{ imported: number; known: number }>('/api/money/entries/import', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ rows }),
    })
    chosen.value.forEach(item => { item.known = true })
    notify(t('money.import.done', { count: result.imported }, result.imported))
    await changed()
  } catch (caught) {
    error.value = caught instanceof Error ? caught.message : t('requestFailed')
  } finally {
    importing.value = false
  }
}

void load().catch(() => undefined)

const select = 'h-9 rounded-md border border-input bg-background px-2 text-sm font-normal'
</script>

<template>
  <main class="mx-auto max-w-5xl px-4 py-10 sm:px-6" data-import-page>
    <ManageTabs current="import" />
    <p class="mb-2 text-xs font-black tracking-[.16em] text-primary uppercase">{{ t('money.manage') }}</p>
    <h1 class="m-0 text-4xl font-black tracking-tight">{{ t('money.import.title') }}</h1>
    <p class="mt-2 mb-0 max-w-prose text-muted-foreground">{{ t('money.import.hint') }}</p>

    <section class="mt-8 rounded-3xl border bg-card p-5 shadow-sm sm:p-6">
      <label class="grid gap-2 text-sm font-bold">{{ t('money.import.file') }}
        <input type="file" accept=".csv,.txt,.xml,text/csv,application/xml,text/xml" class="text-sm font-normal file:mr-3 file:border file:border-border file:bg-background file:px-3 file:py-2 file:font-bold" :disabled="reading || importing" data-import-file @change="choose" />
      </label>
      <p class="mt-3 mb-0 text-sm text-muted-foreground">{{ t('money.import.howTo') }}</p>
      <FormMessage class="mt-3" :error="error" />
    </section>

    <!-- Another bank's CSV: which column holds what, guessed, to be checked. -->
    <section v-if="csvFile && layout" class="mt-8 rounded-3xl border bg-card p-5 shadow-sm sm:p-6" data-import-columns>
      <h2 class="mt-0 mb-1 text-xl font-black">{{ fileName }}</h2>
      <p class="mt-0 mb-4 text-sm text-muted-foreground">{{ t('money.import.columnsHint') }}</p>
      <div class="grid gap-4 sm:grid-cols-2">
        <label v-for="field in fields" :key="field" class="grid gap-1.5 text-sm font-bold">{{ t(`money.import.column.${field}`) }}
          <select v-model.number="layout[field]" :class="select" :data-column="field">
            <option :value="-1">{{ t('money.import.noColumn') }}</option>
            <option v-for="column in columns" :key="column.index" :value="column.index">{{ column.label }}</option>
          </select>
        </label>
        <label class="grid gap-1.5 text-sm font-bold">{{ t('money.import.dateOrder') }}
          <select v-model="layout.dateOrder" :class="select" data-column="dateOrder">
            <option v-for="order in dateOrders" :key="order" :value="order">{{ t(`money.import.order.${order}`) }}</option>
          </select>
        </label>
      </div>
      <p v-if="!layoutComplete(layout)" class="mt-4 mb-0 text-sm font-bold text-destructive" data-columns-missing>{{ t('money.import.columnsMissing') }}</p>
      <Button class="mt-4" :disabled="!layoutComplete(layout) || reading" data-read-columns @click="readColumns">{{ t('money.import.readColumns') }}</Button>
    </section>

    <section v-if="statement" class="mt-8" data-import-review>
      <div class="flex flex-wrap items-baseline justify-between gap-3 border-b pb-2">
        <h2 class="m-0 text-xl font-black">{{ fileName }}</h2>
        <span class="text-sm text-muted-foreground" data-import-summary>
          {{ t('money.import.summary', { rows: items.length, fresh: fresh.length }) }}<template v-if="statement.pending"> · {{ t('money.import.pending', { count: statement.pending }, statement.pending) }}</template>
        </span>
      </div>
      <p v-if="statement.currency && statement.currency !== settings.currency" class="mt-3 mb-0 text-sm font-bold text-destructive" data-import-currency>
        {{ t('money.import.currency', { file: statement.currency, currency: settings.currency }) }}
      </p>
      <p v-if="!fresh.length" class="mt-3 text-sm text-muted-foreground" data-import-nothing>{{ t('money.import.nothingNew') }}</p>
      <template v-else>
        <div class="mt-3 flex flex-wrap items-center gap-2">
          <Button variant="ghost" size="sm" data-import-all @click="selectAll(true)">{{ t('money.import.selectAll') }}</Button>
          <Button variant="ghost" size="sm" data-import-none @click="selectAll(false)">{{ t('money.import.selectNone') }}</Button>
        </div>
        <ul class="m-0 mt-2 grid list-none gap-1 p-0">
          <li
            v-for="item in fresh"
            :key="item.row.ref"
            class="grid grid-cols-[auto_1fr_auto] items-center gap-x-3 gap-y-2 px-2 py-2 sm:grid-cols-[auto_6rem_1fr_8rem_11rem_auto]"
            :class="item.selected ? '' : 'opacity-60'"
            :data-import-row="item.row.ref"
          >
            <input v-model="item.selected" type="checkbox" class="size-4 accent-(--primary)" :aria-label="t('money.import.choose')" data-import-select />
            <span class="text-sm text-muted-foreground tabular-nums">{{ formatDate(item.row.day, 'DAY', locale) }}</span>
            <span class="order-last col-span-3 grid min-w-0 gap-1 sm:order-none sm:col-span-1">
              <Input v-model="item.payeeName" list="import-payees" class="h-9" :aria-label="t('money.entry.payee')" data-import-payee />
              <small class="truncate text-muted-foreground" :title="`${item.row.counterparty} · ${item.row.purpose}`">
                <template v-if="item.row.transfer">{{ t('money.import.transfer') }} · </template>{{ item.row.counterparty }}<template v-if="item.row.purpose"> · {{ item.row.purpose }}</template>
              </small>
            </span>
            <select v-model="item.kind" :class="[select, 'order-last col-span-3 sm:order-none sm:col-span-1']" :aria-label="t('money.entry.kind')" data-import-kind>
              <option v-for="kind in kindsFor(item.row)" :key="kind" :value="kind">{{ t(`money.kind.${kind}`) }}</option>
            </select>
            <select v-if="categorized(item.kind)" v-model="item.categoryId" :class="[select, 'order-last col-span-3 sm:order-none sm:col-span-1']" :aria-label="t('money.entry.category')" data-import-category>
              <option value="">{{ t('money.uncategorized') }}</option>
              <option v-for="category in (item.kind === 'EXPENSE' ? expenseCategories : incomeCategories)" :key="category.id" :value="category.id">{{ categoryName(category, t) }}</option>
            </select>
            <span v-else class="order-last col-span-3 text-sm text-muted-foreground sm:order-none sm:col-span-1">{{ t('money.import.noCategory') }}</span>
            <span class="text-right font-bold tabular-nums" :class="amountTone(item.kind)">{{ amountSign(item.kind) }} {{ money(Math.abs(item.row.amount)) }}</span>
          </li>
        </ul>
        <datalist id="import-payees"><option v-for="payee in payees" :key="payee.id" :value="payee.name" /></datalist>
        <div class="sticky bottom-[calc(var(--mobile-navigation-height,0px)+1rem)] mt-6 flex justify-end">
          <Button :disabled="!chosen.length || importing" class="shadow-lg" data-import-submit @click="importChosen">{{ t('money.import.submit', { count: chosen.length }, chosen.length) }}</Button>
        </div>
      </template>
    </section>
  </main>
</template>
