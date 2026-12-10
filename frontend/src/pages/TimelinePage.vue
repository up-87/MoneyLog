<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRoute, useRouter } from 'vue-router'
import { useAuth } from '../composables/useAuth'
import { useMoney } from '../composables/useMoney'
import { formatDate, todayIso } from '../lib/dateFormat'
import {
  addMonths, amountSign, amountTone, categoryName, chartColor, chartDays, downloadEntriesCsv, formatMoney, monthName, moveSpan, periodLabel, spanEnd,
  spanStart, sum, totalsByCategory, weekdayName, type Entry, type Span, type Timeline,
} from '../lib/money'
import { scrollMotion } from '../lib/scrollMotion'
import { vTooltip } from '../directives/tooltip'
import SpendingBars, { type Bar } from '../components/money/SpendingBars.vue'
import DateCalendar from '../components/common/DateCalendar.vue'
import CalendarIcon from '../components/ui/icons/CalendarIcon.vue'
import DownloadIcon from '../components/ui/icons/DownloadIcon.vue'
import { Button } from '../components/ui/button'
import { Input } from '../components/ui/input'
import { FormMessage } from '../components/ui/form-message'
import LoadingWave from '../components/ui/LoadingWave.vue'
import SwipeRow from '../components/money/SwipeRow.vue'
import { useEntryActions } from '../composables/useEntryActions'
import { useSwipe } from '../composables/useSwipe'
import { useUndo } from '../composables/useUndo'

/**
 * The account's money a week, a month or a year at a time: what was spent per day (per month in a
 * year) by category, and below, day by day, every entry, which opens to be changed. The period opens
 * the calendar, its days with entries marked, to go far back at once. Filters narrow the entries to
 * a kind, a category or a payee, or to what a text finds; the period's entries download as CSV.
 * On a phone, swiping the chart goes to the period before or after, and swiping an entry left
 * deletes it, right logs it again today, each with a moment to undo.
 */
const { t, locale } = useI18n()
const route = useRoute()
const router = useRouter()
const { apiFetch } = useAuth()
const { settings, categories, categoryById, payees, version, load, openEntry } = useMoney()

const spans: Span[] = ['week', 'month', 'year']
const span = ref<Span>(spans.includes(route.query.span as Span) ? route.query.span as Span : 'month')
const start = ref(spanStart(span.value, typeof route.query.day === 'string' && /^\d{4}-\d{2}-\d{2}$/.test(route.query.day) ? route.query.day : todayIso()))
const end = computed(() => spanEnd(span.value, start.value))
const current = computed(() => spanStart(span.value))
const filter = ref({
  kind: typeof route.query.kind === 'string' ? route.query.kind : '',
  category: typeof route.query.category === 'string' ? route.query.category : '',
  payee: typeof route.query.payee === 'string' ? route.query.payee : '',
  q: '',
})
const timeline = ref<Timeline>()
const loading = ref(false)
const error = ref('')

const currency = computed(() => timeline.value?.currency ?? settings.value.currency)
const money = (amount: number) => formatMoney(amount, currency.value, locale.value)
const { hidden } = useUndo()
const { logAgain, remove } = useEntryActions()
const entries = computed(() => (timeline.value?.entries ?? []).filter(entry => !hidden.value.has(entry.id)))
const spent = computed(() => sum(entries.value.filter(entry => entry.kind === 'EXPENSE').map(entry => entry.amount)))
const received = computed(() => sum(entries.value.filter(entry => entry.kind === 'INCOME').map(entry => entry.amount)))
/** What was put aside less what was taken back: neither spent nor received. */
const saved = computed(() => sum(entries.value.map(entry => entry.kind === 'SAVING' ? entry.amount : entry.kind === 'WITHDRAWAL' ? -entry.amount : 0)))
/** The days shown so far, for an average that does not count the days to come. */
const daysSoFar = computed(() => {
  const last = end.value < todayIso() ? end.value : todayIso()
  return last < start.value ? 1 : Math.round((Date.parse(last) - Date.parse(start.value)) / 86_400_000) + 1
})
const label = computed(() => periodLabel(span.value, start.value, locale.value, t, day => formatDate(day, 'DAY', locale.value)))

/** A bar a day, or in a year a bar a month. */
const bars = computed<Bar[]>(() => {
  if (span.value === 'year') {
    return Array.from({ length: 12 }, (_, index) => {
      const first = addMonths(start.value, index)
      const inMonth = entries.value.filter(entry => entry.kind === 'EXPENSE' && entry.day.startsWith(first.slice(0, 7)))
      return {
        key: first,
        label: monthName(first, locale.value),
        tick: monthName(first, locale.value, 'short', false),
        hideTickOnPhones: index % 3 !== 0,
        totals: totalsByCategory(inMonth),
        total: sum(inMonth.map(entry => entry.amount)),
        current: first === spanStart('month'),
      }
    })
  }
  return chartDays(start.value, end.value, entries.value).map((day, index) => ({
    key: day.day,
    label: span.value === 'week' ? weekdayName(day.day, locale.value, 'long') : `${weekdayName(day.day, locale.value, 'long')}, ${formatDate(day.day, 'DAY', locale.value)}`,
    tick: span.value === 'week' ? weekdayName(day.day, locale.value) : String(Number(day.day.slice(8))),
    hideTickOnPhones: span.value === 'month' && index % 7 !== 0,
    totals: day.totals,
    total: day.total,
    current: day.day === todayIso(),
  }))
})

/** The entries by day, newest first, only days with something. */
const byDay = computed(() => {
  const groups = new Map<string, Entry[]>()
  for (const entry of entries.value) groups.set(entry.day, [...(groups.get(entry.day) ?? []), entry])
  return [...groups.entries()].map(([day, dayEntries]) => ({
    day,
    entries: dayEntries,
    spent: sum(dayEntries.filter(entry => entry.kind === 'EXPENSE').map(entry => entry.amount)),
  }))
})

/** The days with entries, for the calendar's marks, and the first of them. */
const activeDays = ref<string[]>([])
const firstDay = computed(() => activeDays.value[0])
const atFirst = computed(() => Boolean(firstDay.value) && start.value <= spanStart(span.value, firstDay.value!))
const calendarOpen = ref(false)
const periodButton = ref<HTMLElement>()
const periodSection = ref<HTMLElement>()
useSwipe(periodSection, {
  left: () => { if (start.value < current.value) start.value = moveSpan(span.value, start.value, 1) },
  right: () => { if (!atFirst.value) start.value = moveSpan(span.value, start.value, -1) },
})

function again(entry: Entry) {
  logAgain(entry).catch(caught => { error.value = caught instanceof Error ? caught.message : t('requestFailed') })
}

async function loadDays() {
  try {
    const found = await apiFetch<{ days?: string[] }>('/api/money/timeline/days')
    activeDays.value = Array.isArray(found?.days) ? found.days : []
  } catch {
    // Without them the calendar has no marks, and the way back no end.
  }
}

/** The calendar picks the period: a day its week, a month that month, a year that year. */
function jumpTo(day: string, whole?: 'MONTH' | 'YEAR') {
  calendarOpen.value = false
  span.value = whole === 'YEAR' ? 'year' : whole === 'MONTH' ? 'month' : 'week'
  start.value = spanStart(span.value, day)
}

function chooseSpan(chosen: Span) {
  // The new span holds the day the old one began, or today where that is in it.
  const anchor = start.value <= todayIso() && todayIso() <= end.value ? todayIso() : start.value
  span.value = chosen
  start.value = spanStart(chosen, anchor)
}

async function loadTimeline() {
  loading.value = true
  error.value = ''
  const asked = currentQuery()
  try {
    const loaded = await apiFetch<Timeline>(`/api/money/timeline?${asked}`)
    if (asked === currentQuery()) timeline.value = loaded
  } catch (caught) {
    error.value = caught instanceof Error ? caught.message : t('requestFailed')
  } finally {
    if (asked === currentQuery()) loading.value = false
  }
}

function currentQuery() {
  const query = new URLSearchParams({ from: start.value, to: end.value })
  if (filter.value.kind) query.set('kind', filter.value.kind)
  if (filter.value.category) query.set('category', filter.value.category)
  if (filter.value.payee) query.set('payee', filter.value.payee)
  if (filter.value.q.trim()) query.set('q', filter.value.q.trim())
  return query.toString()
}

function showDay(key: string) {
  if (span.value === 'year') {
    span.value = 'month'
    start.value = key
    return
  }
  document.getElementById(`day-${key}`)?.scrollIntoView?.({ behavior: scrollMotion(), block: 'start' })
}

function download() {
  downloadEntriesCsv(entries.value, categories.value, t, `moneylog-${start.value}-${end.value}.csv`)
}

const filtered = computed(() => Boolean(filter.value.kind || filter.value.category || filter.value.payee || filter.value.q.trim()))
function clearFilter() {
  filter.value = { kind: '', category: '', payee: '', q: '' }
}

// The period and the filters stay in the address, so going back and reloading return to them.
watch([span, start, () => filter.value.kind, () => filter.value.category, () => filter.value.payee], () => {
  const query: Record<string, string> = { span: span.value, day: start.value }
  if (filter.value.kind) query.kind = filter.value.kind
  if (filter.value.category) query.category = filter.value.category
  if (filter.value.payee) query.payee = filter.value.payee
  void router.replace({ query })
})

let typing: ReturnType<typeof setTimeout> | undefined
watch(() => filter.value.q, () => {
  if (typing) clearTimeout(typing)
  typing = setTimeout(() => void loadTimeline(), 300)
})
watch([start, end, () => filter.value.kind, () => filter.value.category, () => filter.value.payee], () => void loadTimeline(), { immediate: true })
// An entry logged or changed anywhere shows at once.
watch(version, () => {
  void loadTimeline()
  void loadDays()
})
void loadDays()
void load().catch(() => undefined)

const select = 'h-9 min-w-0 rounded-md border border-input bg-background px-2 text-sm'
</script>

<template>
  <main class="mx-auto max-w-4xl px-4 py-10 sm:px-6" data-timeline-page>
    <div class="flex flex-wrap items-end justify-between gap-4">
      <div>
        <p class="mb-2 text-xs font-black tracking-[.16em] text-primary uppercase">{{ t('money.timeline') }}</p>
        <h1 class="m-0 text-4xl font-black tracking-tight">{{ t('money.yourTimeline') }}</h1>
        <p class="mt-2 mb-0 max-w-prose text-muted-foreground">{{ t('money.timelineHint') }}</p>
      </div>
      <div class="flex flex-wrap gap-2">
        <Button variant="outline" class="[&_svg]:size-4" :disabled="!entries.length" data-download-csv @click="download"><DownloadIcon />{{ t('money.downloadCsv') }}</Button>
        <Button data-log-entry @click="openEntry({ day: start <= todayIso() && todayIso() <= end ? todayIso() : end })">+ {{ t('logEntry') }}</Button>
      </div>
    </div>

    <section ref="periodSection" class="mt-8 rounded-3xl border bg-card p-5 shadow-sm sm:p-6" data-timeline-period>
      <div class="mb-4 flex justify-center">
        <div class="inline-grid grid-cols-3 border" role="radiogroup" :aria-label="t('money.span')">
          <button
            v-for="choice in spans"
            :key="choice"
            type="button"
            role="radio"
            :aria-checked="span === choice"
            class="h-8 px-4 text-xs font-bold transition"
            :class="span === choice ? 'bg-foreground text-background' : 'text-muted-foreground hover:bg-muted'"
            :data-span="choice"
            @click="chooseSpan(choice)"
          >{{ t(`money.spanName.${choice}`) }}</button>
        </div>
      </div>
      <div class="flex items-center justify-between gap-3">
        <button type="button" class="grid size-10 place-items-center text-xl text-muted-foreground transition hover:bg-foreground hover:text-background disabled:invisible" :disabled="atFirst" :aria-label="t(`money.previous.${span}`)" v-tooltip="t(`money.previous.${span}`)" data-previous @click="start = moveSpan(span, start, -1)">‹</button>
        <!-- The period opens the calendar, its days with entries marked, to go far back at once. -->
        <h2 class="m-0 min-w-0 text-center text-base font-black">
          <button
            ref="periodButton"
            type="button"
            class="inline-flex items-center gap-1.5 px-2 py-1 transition hover:bg-foreground hover:text-background [&_svg]:size-4"
            :aria-expanded="calendarOpen"
            :aria-label="t('money.choosePeriod', { period: label })"
            data-period-label
            @click="calendarOpen = !calendarOpen"
          >{{ label }}<CalendarIcon /></button>
        </h2>
        <DateCalendar
          v-if="calendarOpen"
          :anchor="periodButton"
          :model-value="start"
          :min="firstDay"
          partial
          :marked="activeDays"
          @pick="day => jumpTo(day)"
          @pick-partial="jumpTo"
          @close="calendarOpen = false"
        />
        <button type="button" class="grid size-10 place-items-center text-xl text-muted-foreground transition hover:bg-foreground hover:text-background disabled:invisible" :disabled="start >= current" :aria-label="t(`money.next.${span}`)" v-tooltip="t(`money.next.${span}`)" data-next @click="start = moveSpan(span, start, 1)">›</button>
      </div>
      <!-- The headline: what was spent, then how it spread, and what came in. -->
      <div class="mt-4 flex flex-wrap items-baseline gap-x-6 gap-y-1">
        <p class="m-0 text-4xl font-black tabular-nums sm:text-5xl" data-period-spent>{{ spent ? money(spent) : '–' }}</p>
        <p v-if="spent" class="m-0 text-sm text-muted-foreground">{{ t('money.dailyAverage', { amount: money(spent / daysSoFar) }) }}</p>
        <p v-else-if="!loading" class="m-0 text-sm text-muted-foreground">{{ t('money.nothingSpent') }}</p>
        <p v-if="received" class="m-0 text-sm font-bold text-primary tabular-nums" data-period-income>+ {{ money(received) }}</p>
        <p v-if="saved" class="m-0 text-sm text-muted-foreground tabular-nums" data-period-saved>{{ t(saved > 0 ? 'money.savedAmount' : 'money.takenBack', { amount: money(Math.abs(saved)) }) }}</p>
      </div>
      <SpendingBars class="mt-6" :bars="bars" :currency="currency" @select="showDay" />
    </section>

    <!-- The filters, in one row above the list. -->
    <section class="mt-6 flex flex-wrap items-center gap-2" :aria-label="t('money.filters')" data-timeline-filters>
      <select v-model="filter.kind" :class="select" :aria-label="t('money.entry.kind')" data-filter="kind">
        <option value="">{{ t('money.allKinds') }}</option>
        <option value="EXPENSE">{{ t('money.kind.EXPENSE') }}</option>
        <option value="INCOME">{{ t('money.kind.INCOME') }}</option>
        <option value="SAVING">{{ t('money.kind.SAVING') }}</option>
        <option value="WITHDRAWAL">{{ t('money.kind.WITHDRAWAL') }}</option>
      </select>
      <select v-model="filter.category" :class="select" :aria-label="t('money.entry.category')" data-filter="category">
        <option value="">{{ t('money.allCategories') }}</option>
        <option v-for="category in categories" :key="category.id" :value="category.id">{{ categoryName(category, t) }}</option>
        <option value="none">{{ t('money.uncategorized') }}</option>
      </select>
      <select v-model="filter.payee" :class="select" class="max-w-48" :aria-label="t('money.entry.payee')" data-filter="payee">
        <option value="">{{ t('money.allPayees') }}</option>
        <option v-for="payee in payees" :key="payee.id" :value="payee.id">{{ payee.name }}</option>
      </select>
      <Input v-model="filter.q" type="search" class="h-9 w-auto min-w-0 flex-1 basis-40" :placeholder="t('money.search')" data-filter="q" />
      <Button v-if="filtered" variant="ghost" size="sm" data-clear-filters @click="clearFilter">{{ t('money.clearFilters') }}</Button>
    </section>

    <FormMessage class="mt-6" :error="error" />
    <div v-if="loading && !timeline" class="grid place-items-center py-16"><LoadingWave :label="t('loading')" size="lg" /></div>
    <p v-else-if="!byDay.length && !loading" class="mt-8 rounded-2xl border border-dashed p-8 text-center text-muted-foreground" data-timeline-empty>
      {{ t(filtered ? 'money.emptyFiltered' : 'money.emptyPeriod') }}
    </p>

    <!-- Day by day, the newest first: the chart's numbers as a list. -->
    <section v-for="group in byDay" :id="`day-${group.day}`" :key="group.day" class="mt-8 scroll-mt-header" data-timeline-day>
      <h3 class="m-0 flex items-baseline justify-between gap-3 border-b pb-2">
        <span class="text-lg font-black">{{ weekdayName(group.day, locale, 'long') }} <small class="font-normal text-muted-foreground">{{ formatDate(group.day, 'DAY', locale) }}</small></span>
        <span v-if="group.spent" class="text-sm font-bold text-muted-foreground tabular-nums">{{ money(group.spent) }}</span>
      </h3>
      <ol class="m-0 mt-2 grid list-none gap-1 p-0">
        <li v-for="entry in group.entries" :key="entry.id" data-timeline-entry>
          <SwipeRow :left-label="t('money.swipe.delete')" :right-label="t('money.swipe.again')" @left="remove(entry)" @right="again(entry)">
            <button
              type="button"
              class="flex w-full items-center gap-3 px-2 py-2 text-left transition hover:bg-muted/60"
              :aria-label="t('money.editEntry', { what: entry.payee?.name ?? categoryName(entry.categoryId ? categoryById.get(entry.categoryId) : undefined, t), amount: money(entry.amount) })"
              :data-entry="entry.id"
              @click="openEntry({ entry })"
            >
              <span
                class="grid size-10 shrink-0 place-items-center text-sm font-black text-white"
                :style="{ background: chartColor(entry.categoryId ? categoryById.get(entry.categoryId)?.color : 'gray') }"
                aria-hidden="true"
              >{{ (entry.payee?.name ?? categoryName(entry.categoryId ? categoryById.get(entry.categoryId) : undefined, t)).slice(0, 1).toUpperCase() }}</span>
              <span class="min-w-0 flex-1">
                <strong class="block truncate">{{ entry.payee?.name ?? categoryName(entry.categoryId ? categoryById.get(entry.categoryId) : undefined, t) }}</strong>
                <span class="block truncate text-sm text-muted-foreground">
                  {{ categoryName(entry.categoryId ? categoryById.get(entry.categoryId) : undefined, t) }}<template v-if="entry.payment"> · {{ t(`money.payment.${entry.payment}`) }}</template><template v-if="entry.recurrenceId"> · ↻</template><template v-if="entry.visitId"> · {{ t('money.visit.marker') }}</template><template v-if="entry.note"> · {{ entry.note }}</template>
                </span>
              </span>
              <span class="shrink-0 font-bold tabular-nums" :class="amountTone(entry.kind)" data-entry-amount>
                {{ amountSign(entry.kind) }} {{ money(entry.amount) }}
              </span>
            </button>
          </SwipeRow>
        </li>
      </ol>
    </section>
  </main>
</template>
