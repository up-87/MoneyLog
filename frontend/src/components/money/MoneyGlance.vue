<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRouter } from 'vue-router'
import { useAuth } from '../../composables/useAuth'
import { useMoney } from '../../composables/useMoney'
import { formatDate, todayIso } from '../../lib/dateFormat'
import { addDays, categoryName, chartColor, chartDays, formatMoney, monthEnd, monthName, monthStart, weekdayName, type Entry, type Overview, type Timeline } from '../../lib/money'
import { Button } from '../ui/button'
import CategoryDonut from './CategoryDonut.vue'
import SpendingBars, { type Bar } from './SpendingBars.vue'
import QuickEntry from './QuickEntry.vue'
import type { Forecast, Insights } from '../../lib/insights'

/**
 * The start page's look at the account's money: this month's spending against what it has, by
 * category, where the month is heading, the last seven days, budgets run over, and the latest entries,
 * each a way into the page that shows more. Logging is one line or one tap away.
 */
const { t, locale } = useI18n()
const { apiFetch } = useAuth()
const router = useRouter()
const { categoryById, settings, version, load, openEntry } = useMoney()

const today = todayIso()
const overview = ref<Overview>()
const recent = ref<Entry[]>([])
/** The last 60 days' entries, for what is often spent. */
const latestEntries = ref<Entry[]>([])
const week = ref<Bar[]>([])
const forecast = ref<Forecast>()
const loaded = ref(false)

const currency = computed(() => overview.value?.currency ?? settings.value.currency)
const money = (amount: number) => formatMoney(amount, currency.value, locale.value)
const share = computed(() => overview.value?.available ? overview.value.spent / overview.value.available : undefined)
const overBudget = computed(() => (overview.value?.expenses ?? []).filter(total => total.budget && total.amount > total.budget))

async function loadGlance() {
  try {
    const weekStart = addDays(today, -6)
    const [month, latest] = await Promise.all([
      apiFetch<Overview>(`/api/money/overview?from=${monthStart(today)}&to=${monthEnd(today)}`),
      apiFetch<Timeline>(`/api/money/timeline?from=${addDays(today, -60)}&to=${today}`),
    ])
    overview.value = month
    // The forecast is a bonus: the glance shows without it.
    apiFetch<Insights>('/api/money/insights').then(insights => { forecast.value = insights.forecast }).catch(() => undefined)
    recent.value = latest.entries.slice(0, 6)
    latestEntries.value = latest.entries
    week.value = chartDays(weekStart, today, latest.entries).map(day => ({
      key: day.day,
      label: `${weekdayName(day.day, locale.value, 'long')}, ${formatDate(day.day, 'DAY', locale.value)}`,
      tick: weekdayName(day.day, locale.value),
      totals: day.totals,
      total: day.total,
      current: day.day === today,
    }))
  } catch {
    // The start page stays without its glance; the pages behind it say what failed.
  } finally {
    loaded.value = true
  }
}

/** A category of the ring leads to this month's entries of it. */
function showCategory(categoryId: string | null | undefined) {
  if (categoryId !== undefined) void router.push({ path: '/timeline', query: { span: 'month', kind: 'EXPENSE', category: categoryId ?? 'none' } })
}

function entryTitle(entry: Entry) {
  return entry.payee?.name ?? categoryName(entry.categoryId ? categoryById.value.get(entry.categoryId) : undefined, t)
}

watch(version, () => void loadGlance(), { immediate: true })
void load().catch(() => undefined)
</script>

<template>
  <div class="grid gap-6" data-money-glance>
    <div class="flex flex-wrap items-center justify-between gap-3">
      <h2 class="m-0 text-2xl font-black">{{ monthName(today, locale) }}</h2>
      <div class="flex gap-2">
        <Button variant="outline" data-log-income @click="openEntry({ kind: 'INCOME' })">+ {{ t('money.logIncome') }}</Button>
        <Button class="shadow-[3px_3px_0_var(--hard-shadow)]" data-log-expense @click="openEntry({ kind: 'EXPENSE' })">+ {{ t('money.logExpense') }}</Button>
      </div>
    </div>

    <QuickEntry :recent="latestEntries" />

    <div class="grid gap-6 lg:grid-cols-[3fr_2fr]">
      <section class="grid gap-5 rounded-3xl border bg-card p-5 shadow-sm sm:p-6" data-glance-month>
        <div class="flex flex-wrap items-baseline justify-between gap-x-6 gap-y-1">
          <div>
            <span class="text-sm font-bold text-muted-foreground">{{ t('money.spentThisMonth') }}</span>
            <strong class="block text-4xl font-black tabular-nums sm:text-5xl" data-glance-spent>{{ overview ? money(overview.spent) : '–' }}</strong>
          </div>
          <span v-if="overview?.available != null" class="text-sm text-muted-foreground tabular-nums">
            {{ t(overview.income > 0 ? 'money.ofIncome' : 'money.ofBudget', { amount: money(overview.available) }) }}
          </span>
        </div>
        <div v-if="share != null" class="h-2 w-full overflow-hidden bg-muted" aria-hidden="true">
          <div class="h-full" :class="share > 1 ? 'bg-destructive' : 'bg-primary'" :style="{ width: `${Math.min(share, 1) * 100}%` }" />
        </div>
        <CategoryDonut v-if="overview" :totals="overview.expenses" :currency="currency" :available="overview.available" @select="showCategory" />
        <a href="/overview" class="justify-self-end text-sm font-bold">{{ t('money.toOverview') }} →</a>
      </section>

      <div class="grid content-start gap-6">
        <a v-if="forecast" href="/insights" class="grid gap-1 rounded-3xl border bg-card p-5 text-foreground no-underline shadow-sm transition hover:-translate-y-1 hover:shadow-lg" data-glance-forecast>
          <span class="text-sm font-bold text-muted-foreground">{{ t('money.glanceForecast', { amount: money(forecast.projected) }) }}</span>
          <strong v-if="forecast.safePerDay != null && forecast.safePerDay >= 0" class="text-2xl font-black text-primary tabular-nums">{{ t('money.glanceSafe', { amount: money(forecast.safePerDay) }) }}</strong>
          <strong v-else-if="forecast.available != null && forecast.projected > forecast.available" class="text-2xl font-black text-destructive tabular-nums">{{ t('money.glanceOver', { amount: money(forecast.projected - forecast.available) }) }}</strong>
          <span class="text-sm font-bold text-primary">{{ t('money.toInsights') }} →</span>
        </a>
        <a href="/timeline?span=week" class="grid gap-3 rounded-3xl border bg-card p-5 text-foreground no-underline shadow-sm transition hover:-translate-y-1 hover:shadow-lg" data-glance-week>
          <span class="text-sm font-bold text-muted-foreground">{{ t('money.lastSevenDays') }}</span>
          <SpendingBars :bars="week" :currency="currency" compact />
        </a>

        <ul v-if="overBudget.length" class="m-0 grid list-none gap-2 p-0" data-glance-over-budget>
          <li v-for="total in overBudget" :key="total.categoryId!" class="rounded-xl border border-warning-border bg-warning p-3 text-sm text-warning-foreground" role="status">
            {{ t('money.overBudget', { category: categoryName(categoryById.get(total.categoryId!), t), amount: money(total.amount - total.budget!) }) }}
          </li>
        </ul>

        <section class="rounded-3xl border bg-card p-5 shadow-sm" data-glance-recent>
          <div class="mb-2 flex items-baseline justify-between gap-3">
            <h3 class="m-0 text-sm font-bold text-muted-foreground">{{ t('money.latest') }}</h3>
            <a href="/timeline" class="text-sm font-bold">{{ t('money.toTimeline') }} →</a>
          </div>
          <p v-if="loaded && !recent.length" class="m-0 py-4 text-sm text-muted-foreground" data-glance-empty>{{ t('money.firstEntry') }}</p>
          <ol class="m-0 grid list-none gap-0.5 p-0">
            <li v-for="entry in recent" :key="entry.id">
              <button type="button" class="flex w-full items-center gap-3 px-1 py-1.5 text-left hover:bg-muted/60" :data-recent="entry.id" @click="openEntry({ entry })">
                <span class="size-2.5 shrink-0 rounded-[2px]" :style="{ background: chartColor(entry.categoryId ? categoryById.get(entry.categoryId)?.color : 'gray') }" aria-hidden="true" />
                <span class="min-w-0 flex-1 truncate text-sm"><strong>{{ entryTitle(entry) }}</strong> <small class="text-muted-foreground">· {{ formatDate(entry.day, 'DAY', locale) }}</small></span>
                <span class="shrink-0 text-sm font-bold tabular-nums" :class="entry.kind === 'INCOME' ? 'text-primary' : ''">{{ entry.kind === 'INCOME' ? '+' : '−' }} {{ money(entry.amount) }}</span>
              </button>
            </li>
          </ol>
        </section>
      </div>
    </div>
  </div>
</template>
