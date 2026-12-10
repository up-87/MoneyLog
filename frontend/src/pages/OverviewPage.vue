<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRoute, useRouter } from 'vue-router'
import { useAuth } from '../composables/useAuth'
import { useMoney } from '../composables/useMoney'
import { formatDate, todayIso } from '../lib/dateFormat'
import { categoryName, chartColor, formatMoney, monthName, moveSpan, periodLabel, spanEnd, spanStart, sum, type Overview, type Span } from '../lib/money'
import { vTooltip } from '../directives/tooltip'
import CategoryDonut from '../components/money/CategoryDonut.vue'
import { FormMessage } from '../components/ui/form-message'
import LoadingWave from '../components/ui/LoadingWave.vue'
import { useSwipe } from '../composables/useSwipe'

/**
 * Where the money went in a month or a year: the spending by category as a ring, weighed against what
 * the account had (its income, else its monthly budget), how it compares with the period before, the
 * categories' budgets, the payees spent most at and, for a year, month by month.
 */
const { t, locale } = useI18n()
const route = useRoute()
const router = useRouter()
const { apiFetch } = useAuth()
const { categoryById, settings, version, load } = useMoney()

const spans: Span[] = ['month', 'year']
const span = ref<Span>(route.query.span === 'year' ? 'year' : 'month')
const start = ref(spanStart(span.value, typeof route.query.day === 'string' && /^\d{4}-\d{2}-\d{2}$/.test(route.query.day) ? route.query.day : todayIso()))
const end = computed(() => spanEnd(span.value, start.value))
const overview = ref<Overview>()
const loading = ref(false)
const error = ref('')
/** Whether the ring is drawn against what the account had; it can be switched off to see the shares alone. */
const compare = ref(true)
/** On a phone, a swipe across the page goes to the period after or before. */
const page = ref<HTMLElement>()
useSwipe(page, {
  left: () => { if (start.value < spanStart(span.value)) start.value = moveSpan(span.value, start.value, 1) },
  right: () => { start.value = moveSpan(span.value, start.value, -1) },
})

const currency = computed(() => overview.value?.currency ?? settings.value.currency)
const money = (amount: number) => formatMoney(amount, currency.value, locale.value)
const percent = (share: number) => new Intl.NumberFormat(locale.value, { style: 'percent', maximumFractionDigits: 0 }).format(share)
const label = computed(() => periodLabel(span.value, start.value, locale.value, t, day => formatDate(day, 'DAY', locale.value)))
const available = computed(() => overview.value?.available ?? null)
const share = computed(() => overview.value && available.value ? overview.value.spent / available.value : undefined)
/** Against the period before: up or down, and by how much. */
const change = computed(() => {
  if (!overview.value?.previousSpent) return undefined
  return (overview.value.spent - overview.value.previousSpent) / overview.value.previousSpent
})
/** Against the same month a year before, which the month before cannot show: a season, a yearly bill. */
const yearChange = computed(() => {
  if (span.value !== 'month' || !overview.value?.yearAgoSpent) return undefined
  return (overview.value.spent - overview.value.yearAgoSpent) / overview.value.yearAgoSpent
})
const budgets = computed(() => (overview.value?.expenses ?? []).filter(total => total.budget && total.categoryId))
const maxMonth = computed(() => Math.max(...(overview.value?.months ?? []).flatMap(month => [month.spent, month.income]), 0))
const incomeTotal = computed(() => sum((overview.value?.incomes ?? []).map(total => total.amount)))

async function loadOverview() {
  loading.value = true
  error.value = ''
  const asked = `from=${start.value}&to=${end.value}`
  try {
    const loaded = await apiFetch<Overview>(`/api/money/overview?${asked}`)
    if (asked === `from=${start.value}&to=${end.value}`) overview.value = loaded
  } catch (caught) {
    error.value = caught instanceof Error ? caught.message : t('requestFailed')
  } finally {
    loading.value = false
  }
}

function chooseSpan(chosen: Span) {
  span.value = chosen
  start.value = spanStart(chosen, start.value)
}

/** A category of the ring leads to its entries in the timeline. */
function showCategory(categoryId: string | null | undefined) {
  if (categoryId === undefined) return
  void router.push({ path: '/timeline', query: { span: span.value, day: start.value, kind: 'EXPENSE', category: categoryId ?? 'none' } })
}

watch([span, start], () => {
  void router.replace({ query: { span: span.value, day: start.value } })
  void loadOverview()
}, { immediate: true })
watch(version, () => void loadOverview())
void load().catch(() => undefined)
</script>

<template>
  <main ref="page" class="mx-auto max-w-5xl px-4 py-10 sm:px-6" data-overview-page>
    <p class="mb-2 text-xs font-black tracking-[.16em] text-primary uppercase">{{ t('money.overview') }}</p>
    <h1 class="m-0 text-4xl font-black tracking-tight">{{ t('money.whereItWent') }}</h1>
    <p class="mt-2 mb-0 max-w-prose text-muted-foreground">{{ t('money.overviewHint') }}</p>

    <div class="mt-8 flex flex-wrap items-center justify-between gap-3">
      <div class="flex items-center gap-1">
        <button type="button" class="grid size-10 place-items-center text-xl text-muted-foreground transition hover:bg-foreground hover:text-background" :aria-label="t(`money.previous.${span}`)" v-tooltip="t(`money.previous.${span}`)" data-previous @click="start = moveSpan(span, start, -1)">‹</button>
        <h2 class="m-0 min-w-40 text-center text-base font-black" data-period-label>{{ label }}</h2>
        <button type="button" class="grid size-10 place-items-center text-xl text-muted-foreground transition hover:bg-foreground hover:text-background disabled:invisible" :disabled="start >= spanStart(span)" :aria-label="t(`money.next.${span}`)" v-tooltip="t(`money.next.${span}`)" data-next @click="start = moveSpan(span, start, 1)">›</button>
      </div>
      <div class="inline-grid grid-cols-2 border" role="radiogroup" :aria-label="t('money.span')">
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

    <FormMessage class="mt-6" :error="error" />
    <div v-if="loading && !overview" class="grid place-items-center py-16"><LoadingWave :label="t('loading')" size="lg" /></div>
    <template v-else-if="overview">
      <!-- The headline numbers: spent, what there was, and the period before. -->
      <section class="mt-6 grid gap-4 sm:grid-cols-3" data-overview-tiles>
        <div class="grid content-start gap-1 rounded-3xl border bg-primary p-5 text-primary-foreground shadow-sm">
          <span class="text-sm font-bold">{{ t('money.spent') }}</span>
          <strong class="text-3xl font-black tabular-nums" data-overview-spent>{{ money(overview.spent) }}</strong>
          <span v-if="change != null" class="text-sm tabular-nums" data-overview-change>
            {{ t(change > 0 ? 'money.moreThanBefore' : 'money.lessThanBefore', { share: percent(Math.abs(change)) }) }}
          </span>
          <span v-if="yearChange != null" class="text-sm tabular-nums" data-overview-year-change>
            {{ t(yearChange > 0 ? 'money.moreThanYearAgo' : 'money.lessThanYearAgo', { share: percent(Math.abs(yearChange)) }) }}
          </span>
        </div>
        <div class="grid content-start gap-1 rounded-3xl border bg-card p-5 shadow-sm">
          <span class="text-sm font-bold text-muted-foreground">{{ t(overview.income > 0 ? 'money.income' : 'money.budget') }}</span>
          <strong class="text-3xl font-black tabular-nums" data-overview-available>{{ available != null ? money(available) : '–' }}</strong>
          <span v-if="available == null" class="text-sm text-muted-foreground">
            {{ t('money.noAvailable') }} <a href="/categories#settings" class="font-bold">{{ t('money.setBudget') }}</a>
          </span>
          <span v-else-if="share != null" class="text-sm text-muted-foreground tabular-nums">{{ t('money.shareSpent', { share: percent(share) }) }}</span>
        </div>
        <div class="grid content-start gap-1 rounded-3xl border bg-card p-5 shadow-sm">
          <span class="text-sm font-bold text-muted-foreground">{{ t(available != null && available >= overview.spent ? 'money.saved' : 'money.balance') }}</span>
          <strong
            class="text-3xl font-black tabular-nums"
            :class="available != null && available < overview.spent ? 'text-destructive' : ''"
            data-overview-balance
          >{{ available != null ? money(available - overview.spent) : '–' }}</strong>
          <span v-if="overview.saved" class="text-sm text-muted-foreground tabular-nums" data-overview-saved>
            <template v-if="overview.saved < 0">{{ t('money.takenBack', { amount: money(-overview.saved) }) }}</template>
            <template v-else-if="overview.income > 0">{{ t('money.savedShare', { amount: money(overview.saved), share: percent(overview.saved / overview.income) }) }}</template>
            <template v-else>{{ t('money.savedAmount', { amount: money(overview.saved) }) }}</template>
          </span>
        </div>
      </section>

      <!-- Spent against available, as a bar: the share, readable at once. -->
      <div v-if="share != null" class="mt-4 h-3 w-full overflow-hidden bg-muted" role="meter" :aria-valuenow="Math.round(share * 100)" aria-valuemin="0" aria-valuemax="100" :aria-label="t('money.shareSpent', { share: percent(share) })" data-overview-meter>
        <div class="h-full" :class="share > 1 ? 'bg-destructive' : 'bg-primary'" :style="{ width: `${Math.min(share, 1) * 100}%` }" />
      </div>

      <section class="mt-8 rounded-3xl border bg-card p-5 shadow-sm sm:p-6" data-overview-categories>
        <div class="mb-4 flex flex-wrap items-center justify-between gap-3">
          <h2 class="m-0 text-xl font-black">{{ t('money.byCategory') }}</h2>
          <label v-if="available != null" class="flex items-center gap-2 text-sm font-bold">
            <input v-model="compare" type="checkbox" class="size-4 accent-(--primary)" data-compare />
            {{ t(overview.income > 0 ? 'money.compareIncome' : 'money.compareBudget') }}
          </label>
        </div>
        <CategoryDonut :totals="overview.expenses" :currency="currency" :available="compare ? available : null" @select="showCategory" />
      </section>

      <div class="mt-8 grid gap-8 md:grid-cols-2">
        <section v-if="budgets.length" class="rounded-3xl border bg-card p-5 shadow-sm sm:p-6" data-overview-budgets>
          <h2 class="mt-0 mb-4 text-xl font-black">{{ t('money.budgets') }}</h2>
          <ul class="m-0 grid list-none gap-4 p-0">
            <li v-for="total in budgets" :key="total.categoryId!" class="grid gap-1.5" :data-budget="total.categoryId">
              <div class="flex items-baseline justify-between gap-3 text-sm">
                <span class="flex min-w-0 items-center gap-2 font-bold">
                  <span class="size-2.5 shrink-0 rounded-[2px]" :style="{ background: chartColor(categoryById.get(total.categoryId!)?.color) }" aria-hidden="true" />
                  <span class="truncate">{{ categoryName(categoryById.get(total.categoryId!), t) }}</span>
                </span>
                <span class="shrink-0 tabular-nums" :class="total.amount > total.budget! ? 'font-bold text-destructive' : 'text-muted-foreground'">{{ money(total.amount) }} / {{ money(total.budget!) }}</span>
              </div>
              <div class="h-2 overflow-hidden bg-muted">
                <div class="h-full" :class="total.amount > total.budget! ? 'bg-destructive' : 'bg-primary'" :style="{ width: `${Math.min(total.amount / total.budget!, 1) * 100}%` }" />
              </div>
            </li>
          </ul>
        </section>

        <section class="rounded-3xl border bg-card p-5 shadow-sm sm:p-6" data-overview-payees>
          <h2 class="mt-0 mb-4 text-xl font-black">{{ t('money.topPayees') }}</h2>
          <p v-if="!overview.topPayees.length" class="m-0 text-sm text-muted-foreground">{{ t('money.noPayeesYet') }}</p>
          <ol v-else class="m-0 grid list-none gap-1 p-0">
            <li v-for="(top, index) in overview.topPayees" :key="top.payee.id">
              <a
                :href="`/timeline?span=${span}&day=${start}&payee=${top.payee.id}`"
                class="grid grid-cols-[1.5rem_1fr_auto] items-baseline gap-2 px-2 py-1.5 text-sm text-foreground no-underline hover:bg-muted"
                :data-top-payee="top.payee.id"
              >
                <span class="text-muted-foreground tabular-nums">{{ index + 1 }}.</span>
                <span class="min-w-0 truncate"><strong>{{ top.payee.name }}</strong> <small class="text-muted-foreground">· {{ t('money.entriesCount', { count: top.entries }, top.entries) }}</small></span>
                <span class="font-bold tabular-nums">{{ money(top.amount) }}</span>
              </a>
            </li>
          </ol>
        </section>

        <section v-if="overview.incomes.length" class="rounded-3xl border bg-card p-5 shadow-sm sm:p-6" data-overview-incomes>
          <h2 class="mt-0 mb-4 text-xl font-black">{{ t('money.incomeByCategory') }}</h2>
          <ul class="m-0 grid list-none gap-1 p-0">
            <li v-for="total in overview.incomes" :key="total.categoryId ?? 'none'" class="grid grid-cols-[auto_1fr_auto_3rem] items-center gap-3 px-2 py-1.5 text-sm">
              <span class="size-3 rounded-[2px]" :style="{ background: chartColor(total.categoryId ? categoryById.get(total.categoryId)?.color : 'gray') }" aria-hidden="true" />
              <span class="truncate font-bold">{{ categoryName(total.categoryId ? categoryById.get(total.categoryId) : undefined, t) }}</span>
              <span class="font-bold tabular-nums">{{ money(total.amount) }}</span>
              <span class="text-right text-muted-foreground tabular-nums">{{ percent(total.amount / incomeTotal) }}</span>
            </li>
          </ul>
        </section>

        <!-- A year month by month: what went out and what came in, side by side on one scale. -->
        <section v-if="span === 'year'" class="rounded-3xl border bg-card p-5 shadow-sm sm:p-6 md:col-span-2" data-overview-months>
          <h2 class="mt-0 mb-4 text-xl font-black">{{ t('money.byMonth') }}</h2>
          <div class="mb-3 flex gap-4 text-xs text-muted-foreground">
            <span class="flex items-center gap-1.5"><span class="size-2.5 rounded-[2px] bg-foreground" />{{ t('money.spent') }}</span>
            <span class="flex items-center gap-1.5"><span class="size-2.5 rounded-[2px] bg-primary" />{{ t('money.income') }}</span>
          </div>
          <ul class="m-0 grid list-none gap-2 p-0">
            <li v-for="month in overview.months" :key="month.month" class="grid grid-cols-[3rem_1fr_auto] items-center gap-3 text-sm" :data-month="month.month">
              <span class="font-bold text-muted-foreground">{{ monthName(`${month.month}-01`, locale, 'short', false) }}</span>
              <span class="grid gap-[2px]" :aria-label="`${monthName(`${month.month}-01`, locale)}: ${t('money.spent')} ${money(month.spent)}, ${t('money.income')} ${money(month.income)}`">
                <span class="block h-2.5 rounded-r-[4px] bg-foreground" :style="{ width: maxMonth ? `${(month.spent / maxMonth) * 100}%` : '0' }" />
                <span class="block h-2.5 rounded-r-[4px] bg-primary" :style="{ width: maxMonth ? `${(month.income / maxMonth) * 100}%` : '0' }" />
              </span>
              <span class="text-right tabular-nums">{{ money(month.spent) }}<br /><small class="text-primary">+ {{ money(month.income) }}</small></span>
            </li>
          </ul>
        </section>
      </div>
    </template>
  </main>
</template>
