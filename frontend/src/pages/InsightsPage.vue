<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRouter } from 'vue-router'
import { useAuth } from '../composables/useAuth'
import { useMoney } from '../composables/useMoney'
import { formatDate } from '../lib/dateFormat'
import { addDays, categoryName, chartColor, dayCount, formatMoney, monthName, type Recurrence } from '../lib/money'
import { fixedCosts, heatmapWeeks, noSpendStreaks, notableTrends, weekdayAverages, type Insights } from '../lib/insights'
import { vTooltip } from '../directives/tooltip'
import { FormMessage } from '../components/ui/form-message'
import LoadingWave from '../components/ui/LoadingWave.vue'

/**
 * Looks ahead and around: where the month is heading and what may still be spent a day, the year day
 * by day with the runs of days without spending, which weekdays cost most, which categories changed,
 * and what the recurring spending comes to a month and a year.
 */
const { t, locale } = useI18n()
const router = useRouter()
const { apiFetch } = useAuth()
const { categoryById, settings, version, load } = useMoney()

const insights = ref<Insights>()
const recurrences = ref<Recurrence[]>([])
const error = ref('')

const currency = computed(() => insights.value?.currency ?? settings.value.currency)
const money = (amount: number) => formatMoney(amount, currency.value, locale.value)
const percent = (share: number) => new Intl.NumberFormat(locale.value, { style: 'percent', maximumFractionDigits: 0, signDisplay: 'exceptZero' }).format(share)

const forecast = computed(() => insights.value?.forecast)
const daysLeft = computed(() => insights.value && forecast.value ? dayCount(insights.value.today, forecast.value.to) : 0)
/** The bar's whole: what the month had, or what it is heading for if that is more. */
const scale = computed(() => forecast.value ? Math.max(forecast.value.available ?? 0, forecast.value.projected, 1) : 1)
const width = (amount: number) => `${Math.max(0, Math.min(1, amount / scale.value)) * 100}%`
const heading = computed(() => {
  const f = forecast.value
  if (!f || f.available == null) return 'none'
  return f.projected > f.available ? 'over' : f.projected > f.available * 0.9 ? 'tight' : 'fine'
})

const weeks = computed(() => insights.value ? heatmapWeeks(insights.value.days, insights.value.today) : [])
const streaks = computed(() => insights.value ? noSpendStreaks(insights.value.days, insights.value.firstDay, insights.value.today) : { current: 0, longest: 0 })
const spendingDays = computed(() => insights.value?.days.filter(day => day.spent > 0).length ?? 0)
/** Month names above the calendar, at the week each month begins in. */
const monthTicks = computed(() => weeks.value.map(week => {
  const first = week.find(cell => cell.day.endsWith('-01') && !cell.future)
  return first ? monthName(first.day, locale.value, 'short', false) : ''
}))

const weekdays = computed(() => {
  const data = insights.value
  if (!data?.firstDay) return []
  const from = [data.firstDay, addDays(data.today, -364)].sort().at(-1)!
  const averages = weekdayAverages(data.days, from, data.today)
  const max = Math.max(...averages, 0)
  // 2024-01-01 was a Monday.
  return averages.map((average, index) => ({
    name: new Intl.DateTimeFormat(locale.value, { weekday: 'short' }).format(new Date(2024, 0, 1 + index)),
    long: new Intl.DateTimeFormat(locale.value, { weekday: 'long' }).format(new Date(2024, 0, 1 + index)),
    average,
    share: max ? average / max : 0,
    top: max > 0 && average === max,
  }))
})
const priciestDay = computed(() => weekdays.value.find(day => day.top))

const trends = computed(() => notableTrends(insights.value?.trends ?? []))
const costs = computed(() => fixedCosts(recurrences.value))

function cellTitle(cell: { day: string; spent: number }) {
  return `${formatDate(cell.day, 'DAY', locale.value)}: ${cell.spent ? money(cell.spent) : t('money.insights.nothingSpent')}`
}

function showDay(day: string) {
  void router.push({ path: '/timeline', query: { span: 'week', day } })
}

function trendName(categoryId: string | null | undefined) {
  return categoryId ? categoryName(categoryById.value.get(categoryId), t) : t('money.uncategorized')
}

async function loadInsights() {
  error.value = ''
  try {
    const [loaded, running] = await Promise.all([
      apiFetch<Insights>('/api/money/insights'),
      apiFetch<Recurrence[]>('/api/money/recurrences'),
    ])
    insights.value = loaded
    recurrences.value = running
  } catch (caught) {
    error.value = caught instanceof Error ? caught.message : t('requestFailed')
  }
}

watch(version, () => void loadInsights(), { immediate: true })
void load().catch(() => undefined)
</script>

<template>
  <main class="mx-auto max-w-5xl px-4 py-10 sm:px-6" data-insights-page>
    <p class="mb-2 text-xs font-black tracking-[.16em] text-primary uppercase">{{ t('money.insights.eyebrow') }}</p>
    <h1 class="m-0 text-4xl font-black tracking-tight">{{ t('money.insights.title') }}</h1>
    <p class="mt-2 mb-0 max-w-prose text-muted-foreground">{{ t('money.insights.hint') }}</p>

    <FormMessage v-if="error" class="mt-6" :error="error" />
    <div v-else-if="!insights" class="grid place-items-center py-20"><LoadingWave :label="t('loading')" /></div>

    <div v-if="insights && forecast" class="mt-8 grid gap-6">
      <!-- Where the month is heading. -->
      <section class="grid gap-5 rounded-3xl border bg-card p-5 shadow-sm sm:p-6" data-forecast>
        <div class="flex flex-wrap items-end justify-between gap-x-8 gap-y-4">
          <div>
            <span class="text-sm font-bold text-muted-foreground">{{ t('money.insights.headingFor', { month: monthName(forecast.from, locale, 'long', false) }) }}</span>
            <strong class="block text-4xl font-black tabular-nums sm:text-5xl" data-projected>{{ money(forecast.projected) }}</strong>
          </div>
          <div v-if="forecast.safePerDay != null" class="text-right" data-safe-per-day>
            <span class="text-sm font-bold text-muted-foreground">{{ t('money.insights.safePerDay') }}</span>
            <strong class="block text-3xl font-black tabular-nums" :class="forecast.safePerDay < 0 ? 'text-destructive' : 'text-primary'">
              {{ forecast.safePerDay < 0 ? '–' : money(forecast.safePerDay) }}
            </strong>
            <span class="text-xs text-muted-foreground">{{ t('money.insights.forDays', { count: daysLeft }, daysLeft) }}</span>
            <!-- Against income, what the month puts aside is kept out of it. -->
            <span v-if="forecast.fromIncome && forecast.saving && forecast.saving > 0" class="block text-xs text-muted-foreground" data-safe-after-saving>{{ t('money.insights.afterSaving', { amount: money(forecast.saving) }) }}</span>
          </div>
        </div>

        <!-- Spent, then what recurring entries still take, then the usual days ahead; the line is what the month has. -->
        <div class="relative pt-1" aria-hidden="true">
          <div class="flex h-4 w-full overflow-hidden rounded-full bg-muted">
            <div class="h-full bg-primary" :style="{ width: width(forecast.spent) }" />
            <div class="h-full bg-primary/55" :style="{ width: width(forecast.upcoming) }" />
            <div class="h-full bg-primary/20" :style="{ width: width(forecast.projected - forecast.spent - forecast.upcoming) }" />
          </div>
          <div v-if="forecast.available != null" class="absolute -top-0.5 h-6 w-0.5 bg-foreground" :style="{ left: width(forecast.available) }" />
        </div>
        <dl class="m-0 grid grid-cols-2 gap-4 text-sm sm:grid-cols-4">
          <div><dt class="flex items-center gap-1.5 text-muted-foreground"><span class="size-2.5 rounded-full bg-primary" />{{ t('money.insights.spentSoFar') }}</dt><dd class="m-0 font-bold tabular-nums">{{ money(forecast.spent) }}</dd></div>
          <div><dt class="flex items-center gap-1.5 text-muted-foreground"><span class="size-2.5 rounded-full bg-primary/55" />{{ t('money.insights.stillDue') }}</dt><dd class="m-0 font-bold tabular-nums" data-upcoming>{{ money(forecast.upcoming) }}</dd></div>
          <div><dt class="flex items-center gap-1.5 text-muted-foreground"><span class="size-2.5 rounded-full bg-primary/20" />{{ t('money.insights.usualDay') }}</dt><dd class="m-0 font-bold tabular-nums">{{ money(forecast.dailyPace) }}</dd></div>
          <div v-if="forecast.available != null"><dt class="flex items-center gap-1.5 text-muted-foreground"><span class="h-3 w-0.5 bg-foreground" />{{ t('money.insights.available') }}</dt><dd class="m-0 font-bold tabular-nums">{{ money(forecast.available) }}</dd></div>
        </dl>
        <p class="m-0 rounded-xl p-3 text-sm" :class="heading === 'over' ? 'bg-destructive/10 text-destructive' : heading === 'tight' ? 'border border-warning-border bg-warning text-warning-foreground' : 'bg-muted text-muted-foreground'" data-verdict>
          <template v-if="heading === 'none'">{{ t('money.insights.verdictNone') }} <a href="/categories" class="font-bold">{{ t('money.insights.setBudget') }}</a></template>
          <template v-else-if="heading === 'over'">{{ t('money.insights.verdictOver', { amount: money(forecast.projected - forecast.available!) }) }}</template>
          <template v-else-if="heading === 'tight'">{{ t('money.insights.verdictTight') }}</template>
          <template v-else>{{ t('money.insights.verdictFine', { amount: money(forecast.available! - forecast.projected) }) }}</template>
        </p>
      </section>

      <!-- The year, day by day. -->
      <section class="grid gap-4 rounded-3xl border bg-card p-5 shadow-sm sm:p-6" data-heatmap>
        <div class="flex flex-wrap items-baseline justify-between gap-3">
          <h2 class="m-0 text-xl font-black">{{ t('money.insights.yearTitle') }}</h2>
          <div class="flex items-center gap-1 text-xs text-muted-foreground" aria-hidden="true">
            {{ t('money.insights.less') }}
            <span v-for="level in [0, 1, 2, 3, 4]" :key="level" class="size-3 rounded-[3px]" :class="['bg-muted', 'bg-primary/25', 'bg-primary/50', 'bg-primary/75', 'bg-primary'][level]" />
            {{ t('money.insights.more') }}
          </div>
        </div>
        <div class="overflow-x-auto pb-1">
          <div class="inline-grid gap-[3px]" :style="{ gridTemplateColumns: `repeat(${weeks.length}, 0.75rem)` }">
            <span v-for="(tick, index) in monthTicks" :key="`m${index}`" class="h-4 overflow-visible text-[10px] whitespace-nowrap text-muted-foreground">{{ tick }}</span>
            <template v-for="(week, column) in weeks" :key="column">
              <button
                v-for="(cell, row) in week"
                :key="cell.day"
                type="button"
                class="size-3 rounded-[3px] transition hover:outline-2 hover:outline-foreground disabled:pointer-events-none"
                :class="cell.future ? 'invisible' : ['bg-muted', 'bg-primary/25', 'bg-primary/50', 'bg-primary/75', 'bg-primary'][cell.level]"
                :style="{ gridColumn: column + 1, gridRow: row + 2 }"
                :disabled="cell.future"
                :aria-label="cellTitle(cell)"
                v-tooltip="cellTitle(cell)"
                :data-day="cell.day"
                :data-level="cell.level"
                @click="showDay(cell.day)"
              />
            </template>
          </div>
        </div>
        <dl class="m-0 grid grid-cols-3 gap-4">
          <div data-streak-current>
            <dt class="text-xs font-bold text-muted-foreground">{{ t('money.insights.currentStreak') }}</dt>
            <dd class="m-0 text-2xl font-black tabular-nums">{{ t('money.insights.days', { count: streaks.current }, streaks.current) }}<span v-if="streaks.current >= 3" aria-hidden="true"> 🔥</span></dd>
          </div>
          <div data-streak-longest>
            <dt class="text-xs font-bold text-muted-foreground">{{ t('money.insights.longestStreak') }}</dt>
            <dd class="m-0 text-2xl font-black tabular-nums">{{ t('money.insights.days', { count: streaks.longest }, streaks.longest) }}</dd>
          </div>
          <div>
            <dt class="text-xs font-bold text-muted-foreground">{{ t('money.insights.spendingDays') }}</dt>
            <dd class="m-0 text-2xl font-black tabular-nums">{{ spendingDays }}</dd>
          </div>
        </dl>
      </section>

      <div class="grid gap-6 lg:grid-cols-2">
        <!-- Which weekdays cost most. -->
        <section class="grid content-start gap-4 rounded-3xl border bg-card p-5 shadow-sm sm:p-6" data-weekdays>
          <h2 class="m-0 text-xl font-black">{{ t('money.insights.weekdayTitle') }}</h2>
          <p v-if="priciestDay" class="m-0 text-sm text-muted-foreground">{{ t('money.insights.weekdayHint', { day: priciestDay.long, amount: money(priciestDay.average) }) }}</p>
          <div class="grid h-36 grid-cols-7 items-end gap-2">
            <div v-for="day in weekdays" :key="day.name" class="grid h-full grid-rows-[1fr_auto] gap-1 text-center" :data-weekday="day.name">
              <div class="flex items-end" v-tooltip="money(day.average)">
                <div class="w-full rounded-t-md" :class="day.top ? 'bg-primary' : 'bg-primary/35'" :style="{ height: `${Math.max(day.share * 100, 2)}%` }" />
              </div>
              <span class="text-xs" :class="day.top ? 'font-black' : 'text-muted-foreground'">{{ day.name }}</span>
            </div>
          </div>
        </section>

        <!-- Which categories changed. -->
        <section class="grid content-start gap-4 rounded-3xl border bg-card p-5 shadow-sm sm:p-6" data-trends>
          <h2 class="m-0 text-xl font-black">{{ t('money.insights.trendsTitle') }}</h2>
          <p v-if="!trends.length" class="m-0 text-sm text-muted-foreground">{{ t('money.insights.noTrends') }}</p>
          <ul v-else class="m-0 grid list-none gap-3 p-0">
            <li v-for="trend in trends.slice(0, 5)" :key="trend.categoryId ?? 'none'" class="grid grid-cols-[auto_1fr_auto] items-center gap-3" :data-trend="trend.categoryId ?? 'none'">
              <span class="size-3 rounded-[2px]" :style="{ background: chartColor(trend.categoryId ? categoryById.get(trend.categoryId)?.color : 'gray') }" aria-hidden="true" />
              <span class="min-w-0">
                <strong class="block truncate">{{ trendName(trend.categoryId) }}</strong>
                <small class="text-muted-foreground">{{ t('money.insights.trendLine', { recent: money(trend.recent), usual: money(trend.usual) }) }}</small>
              </span>
              <span class="rounded-full px-2 py-0.5 text-sm font-black tabular-nums" :class="trend.recent > trend.usual ? 'bg-destructive/10 text-destructive' : 'bg-primary/10 text-primary'">
                {{ Number.isFinite(trend.change) ? percent(trend.change) : t('money.insights.newTrend') }}
              </span>
            </li>
          </ul>
        </section>
      </div>

      <!-- What the recurring spending comes to. -->
      <section class="grid gap-4 rounded-3xl border bg-card p-5 shadow-sm sm:p-6" data-fixed-costs>
        <div class="flex flex-wrap items-baseline justify-between gap-3">
          <h2 class="m-0 text-xl font-black">{{ t('money.insights.fixedTitle') }}</h2>
          <a href="/categories" class="text-sm font-bold">{{ t('money.insights.manageRecurring') }} →</a>
        </div>
        <p v-if="!costs.running.length" class="m-0 text-sm text-muted-foreground">{{ t('money.insights.noFixed') }}</p>
        <template v-else>
          <div class="flex flex-wrap gap-x-10 gap-y-2">
            <div><span class="text-sm font-bold text-muted-foreground">{{ t('money.insights.perMonth') }}</span><strong class="block text-3xl font-black tabular-nums" data-fixed-monthly>{{ money(costs.monthly) }}</strong></div>
            <div><span class="text-sm font-bold text-muted-foreground">{{ t('money.insights.perYear') }}</span><strong class="block text-3xl font-black tabular-nums" data-fixed-yearly>{{ money(costs.yearly) }}</strong></div>
          </div>
          <ol class="m-0 grid list-none gap-1 p-0">
            <li v-for="cost in costs.running" :key="cost.recurrence.id" class="grid grid-cols-[auto_1fr_auto] items-center gap-3 py-1 text-sm">
              <span class="size-2.5 rounded-[2px]" :style="{ background: chartColor(cost.recurrence.categoryId ? categoryById.get(cost.recurrence.categoryId)?.color : 'gray') }" aria-hidden="true" />
              <span class="min-w-0 truncate">
                <strong>{{ cost.recurrence.payee?.name ?? trendName(cost.recurrence.categoryId) }}</strong>
                <small class="text-muted-foreground"> · {{ t(`money.repeat.${cost.recurrence.interval}`) }} · {{ money(cost.recurrence.amount) }}</small>
              </span>
              <span class="font-bold tabular-nums">{{ t('money.insights.amountPerMonth', { amount: money(cost.monthly) }) }}</span>
            </li>
          </ol>
        </template>
      </section>
    </div>
  </main>
</template>
