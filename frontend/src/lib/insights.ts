import { addDays, dayCount, sum, weekStart, type Recurrence, type RepeatInterval } from './money'

export interface DayTotal { day: string; spent: number }
export interface CategoryTrend { categoryId?: string | null; recent: number; usual: number }

export interface Forecast {
  from: string
  to: string
  spent: number
  upcoming: number
  upcomingIncome: number
  dailyPace: number
  projected: number
  /** What the month puts aside, logged and to come, less what it takes back. */
  saving?: number
  available?: number | null
  /** Whether what is available is the month's income, from which what it puts aside is kept out. */
  fromIncome?: boolean
  safePerDay?: number | null
}

export interface Insights {
  today: string
  currency: string
  firstDay?: string | null
  forecast: Forecast
  days: DayTotal[]
  trends: CategoryTrend[]
}

/** The longest run of days without spending, and the one that goes on today, since the first entry. */
export function noSpendStreaks(days: DayTotal[], firstDay: string | null | undefined, today: string): { current: number; longest: number } {
  if (!firstDay || firstDay > today) return { current: 0, longest: 0 }
  // Only a year is known day by day; a streak begins no earlier.
  const start = [firstDay, addDays(today, -365)].sort().at(-1)!
  const spending = new Set(days.filter(day => day.spent > 0).map(day => day.day))
  let run = 0
  let longest = 0
  for (let day = start; day <= today; day = addDays(day, 1)) {
    run = spending.has(day) ? 0 : run + 1
    longest = Math.max(longest, run)
  }
  return { current: run, longest }
}

/** A cell of the year's calendar: a day with its spending, or a gap before the year's first day. */
export interface HeatCell { day: string; spent: number; level: 0 | 1 | 2 | 3 | 4; future?: boolean }

/**
 * The last [weeks] weeks as columns of seven days, Monday first, up to the week of [today]: each day
 * shaded by its spending in four steps: up to the cheapest 40 % of spending days, to 70 %, to 90 %, and above.
 */
export function heatmapWeeks(days: DayTotal[], today: string, weeks = 53): HeatCell[][] {
  const byDay = new Map(days.map(day => [day.day, day.spent]))
  const amounts = days.map(day => day.spent).filter(spent => spent > 0).sort((a, b) => a - b)
  const quantile = (q: number) => amounts[Math.floor(q * (amounts.length - 1))] ?? 0
  const steps = [quantile(0.4), quantile(0.7), quantile(0.9)]
  const level = (spent: number): HeatCell['level'] => !spent ? 0 : spent <= steps[0]! ? 1 : spent <= steps[1]! ? 2 : spent <= steps[2]! ? 3 : 4
  const first = addDays(weekStart(today), -7 * (weeks - 1))
  return Array.from({ length: weeks }, (_, week) => Array.from({ length: 7 }, (_, weekday) => {
    const day = addDays(first, week * 7 + weekday)
    const spent = byDay.get(day) ?? 0
    return { day, spent, level: level(spent), ...(day > today ? { future: true } : {}) }
  }))
}

/** What is spent on average on each weekday, Monday first, over the days from [from] to [today]. */
export function weekdayAverages(days: DayTotal[], from: string, today: string): number[] {
  const totals = Array<number>(7).fill(0)
  const counts = Array<number>(7).fill(0)
  if (from > today) return totals
  const byDay = new Map(days.map(day => [day.day, day.spent]))
  for (let day = from, index = (dayCount(weekStart(from), from) - 1) % 7; day <= today; day = addDays(day, 1), index = (index + 1) % 7) {
    totals[index] = sum([totals[index]!, byDay.get(day) ?? 0])
    counts[index]!++
  }
  return totals.map((total, index) => counts[index] ? Math.round(total / counts[index]! * 100) / 100 : 0)
}

/**
 * The categories whose last 30 days differ markedly from what they usually take: by a quarter and by
 * at least a twentieth of the usual month's spending, largest change first.
 */
export function notableTrends(trends: CategoryTrend[]): (CategoryTrend & { change: number })[] {
  const usualMonth = sum(trends.map(trend => trend.usual))
  if (!usualMonth) return []
  return trends
    .map(trend => ({ ...trend, change: trend.usual ? (trend.recent - trend.usual) / trend.usual : Infinity }))
    .filter(trend => Math.abs(trend.recent - trend.usual) >= usualMonth / 20 && Math.abs(trend.change) >= 0.25)
    .sort((a, b) => Math.abs(b.recent - b.usual) - Math.abs(a.recent - a.usual))
}

const PER_YEAR: Record<RepeatInterval, number> = { WEEKLY: 52, MONTHLY: 12, QUARTERLY: 4, YEARLY: 1 }

/** What a recurring entry comes to in a month, on average over a year. */
export function monthlyEquivalent(recurrence: Pick<Recurrence, 'interval' | 'amount'>): number {
  return Math.round(recurrence.amount * PER_YEAR[recurrence.interval] / 12 * 100) / 100
}

/** The recurring spending still running, largest a month first, with what it comes to a month and a year. */
export function fixedCosts(recurrences: Recurrence[]) {
  const running = recurrences
    .filter(recurrence => recurrence.kind === 'EXPENSE' && recurrence.nextDay)
    .map(recurrence => ({ recurrence, monthly: monthlyEquivalent(recurrence), yearly: Math.round(recurrence.amount * PER_YEAR[recurrence.interval] * 100) / 100 }))
    .sort((a, b) => b.monthly - a.monthly)
  return { running, monthly: sum(running.map(cost => cost.monthly)), yearly: sum(running.map(cost => cost.yearly)) }
}
