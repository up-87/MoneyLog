import { todayIso } from './dateFormat'

/** Spent, received, put aside (savings, a depot, a savings plan) or taken back from there. */
export type MoneyKind = 'EXPENSE' | 'INCOME' | 'SAVING' | 'WITHDRAWAL'
export type PayeeKind = 'STORE' | 'RESTAURANT' | 'ONLINE' | 'SERVICE' | 'TRAVEL' | 'PERSON' | 'OTHER'
export type Payment = 'CASH' | 'CARD' | 'TRANSFER' | 'DIRECT_DEBIT' | 'OTHER'
export type RepeatInterval = 'WEEKLY' | 'MONTHLY' | 'QUARTERLY' | 'YEARLY'

export const moneyKinds: MoneyKind[] = ['EXPENSE', 'INCOME', 'SAVING', 'WITHDRAWAL']

/** Whether money leaves the account: spent or put aside. */
export function outgoing(kind: MoneyKind): boolean {
  return kind === 'EXPENSE' || kind === 'SAVING'
}

/** Only spending and income have categories; what is put aside is told apart by its payee. */
export function categorized(kind: MoneyKind): boolean {
  return kind === 'EXPENSE' || kind === 'INCOME'
}

/** The sign an amount of [kind] is shown with. */
export function amountSign(kind: MoneyKind): string {
  return outgoing(kind) ? '−' : '+'
}

/** How an amount of [kind] is coloured: income in the brand's colour, what stays one's own muted. */
export function amountTone(kind: MoneyKind): string {
  return kind === 'INCOME' ? 'text-primary' : categorized(kind) ? '' : 'text-muted-foreground'
}

export const payeeKinds: PayeeKind[] = ['STORE', 'RESTAURANT', 'ONLINE', 'SERVICE', 'TRAVEL', 'PERSON', 'OTHER']
export const payments: Payment[] = ['CARD', 'CASH', 'TRANSFER', 'DIRECT_DEBIT', 'OTHER']
export const repeatIntervals: RepeatInterval[] = ['WEEKLY', 'MONTHLY', 'QUARTERLY', 'YEARLY']

/**
 * The slots of the chart palette a category is drawn in, in their fixed order: each has a step for
 * the light and one for the dark theme (style.css, `--chart-<slot>`), validated as a set for colour
 * vision deficiencies. Gray is for "other", never a series of its own.
 */
export const categoryColors = ['blue', 'orange', 'aqua', 'yellow', 'magenta', 'green', 'violet', 'red', 'gray'] as const
export type CategoryColor = typeof categoryColors[number]

export interface MoneySettings { currency: string; monthlyBudget?: number | null; defaultPayment?: Payment | null; budgetAlerts?: boolean }

export interface Category {
  id: string
  kind: MoneyKind
  preset?: string | null
  name?: string | null
  color: CategoryColor
  monthlyBudget?: number | null
  entries: number
}

export interface Payee {
  id: string
  name: string
  kind: PayeeKind
  categoryId?: string | null
  note?: string | null
  entries: number
  spent: number
  lastDay?: string | null
}

export interface PayeeRef { id: string; name: string; kind: PayeeKind }

export interface Entry {
  id: string
  kind: MoneyKind
  day: string
  amount: number
  payee?: PayeeRef | null
  categoryId?: string | null
  payment?: Payment | null
  note?: string | null
  recurrenceId?: string | null
  /** The PlaceLog visit it was spent on, by its id there. */
  visitId?: string | null
}

/** A visit in PlaceLog, to link an entry to it; nothing of it is kept in MoneyLog. */
export interface PlaceVisit {
  id: string
  /** Its page in PlaceLog, e.g. /parks/visits/k7f3q2xm-phantasialand-2026-08-14. */
  path: string
  placeName: string
  city?: string | null
  country?: string | null
  status: string
  startsOn: string
  endsOn?: string | null
}

/** The account's visits of a day in PlaceLog, with PlaceLog's address; [available] false without PlaceLog. */
export interface PlaceVisits { available: boolean; url?: string | null; visits: PlaceVisit[] }

export interface Recurrence {
  id: string
  interval: RepeatInterval
  firstDay: string
  nextDay?: string | null
  endsOn?: string | null
  kind: MoneyKind
  amount: number
  payee?: PayeeRef | null
  categoryId?: string | null
  note?: string | null
}

export interface Timeline { from: string; to: string; currency: string; entries: Entry[] }

export interface CategoryTotal { categoryId?: string | null; amount: number; entries: number; budget?: number | null }

export interface Overview {
  from: string
  to: string
  currency: string
  spent: number
  income: number
  budget?: number | null
  available?: number | null
  previousSpent: number
  /** What was put aside less what was taken back. */
  saved: number
  /** What was spent on the same days a year before; null when nothing was logged that far back. */
  yearAgoSpent?: number | null
  expenses: CategoryTotal[]
  incomes: CategoryTotal[]
  topPayees: { payee: PayeeRef; amount: number; entries: number }[]
  months: { month: string; spent: number; income: number; saved: number }[]
}

/** A category's name: its own, else its preset's in the reader's language. */
export function categoryName(category: Category | undefined, t: (key: string) => string): string {
  if (!category) return t('money.uncategorized')
  return category.name || t(`money.preset.${category.preset}`)
}

/** The CSS colour of a palette slot, in the theme shown. */
export function chartColor(color: CategoryColor | undefined): string {
  return `var(--chart-${color ?? 'gray'})`
}

/** How many decimals a currency has: 2 for EUR, 0 for JPY. */
export function currencyDigits(currency: string): number {
  try {
    return new Intl.NumberFormat('en', { style: 'currency', currency }).resolvedOptions().maximumFractionDigits ?? 2
  } catch {
    return 2
  }
}

/**
 * An amount as people type it, with a decimal comma or point and maybe thousands marks (12,99 or
 * 1.299,00 or 1,299.00): the last mark is the decimal one, unless it comes more than once, as in
 * 1.299.000. Null for anything else, below zero, or with more decimals than the currency has.
 */
export function parseAmount(text: string, currency: string): number | null {
  const plain = text.replace(/[\s  ]/g, '')
  if (!/^\d[\d.,]*$/.test(plain)) return null
  const mark = Math.max(plain.lastIndexOf(','), plain.lastIndexOf('.'))
  const thousands = mark >= 0 && plain.indexOf(plain[mark]!) !== mark
  const whole = mark < 0 || thousands ? plain.replace(/[.,]/g, '') : plain.slice(0, mark).replace(/[.,]/g, '')
  const decimals = mark < 0 || thousands ? '' : plain.slice(mark + 1)
  if (decimals.replace(/0+$/, '').length > currencyDigits(currency)) return null
  const amount = Number(`${whole}.${decimals || '0'}`)
  return Number.isFinite(amount) ? amount : null
}

/** An amount written the way the reader is used to, with its currency's sign. */
export function formatMoney(amount: number, currency: string, locale: string, options: { compact?: boolean } = {}): string {
  try {
    return new Intl.NumberFormat(locale, {
      style: 'currency',
      currency,
      ...(options.compact ? { notation: 'compact', maximumFractionDigits: 1 } : {}),
    }).format(amount)
  } catch {
    return `${amount.toFixed(2)} ${currency}`
  }
}

/** An amount in an input, the way the reader writes it, without the currency. */
export function amountText(amount: number | undefined | null, currency: string, locale: string): string {
  if (amount == null) return ''
  const digits = currencyDigits(currency)
  return new Intl.NumberFormat(locale, { minimumFractionDigits: digits, maximumFractionDigits: digits, useGrouping: false }).format(amount)
}

const FIRST = ['EUR', 'USD', 'GBP', 'CHF']

/** The currencies to choose from: the usual ones first, then every other the browser knows. */
export const CURRENCIES: string[] = [
  ...FIRST,
  ...(typeof Intl.supportedValuesOf === 'function' ? Intl.supportedValuesOf('currency') : []).filter(code => !FIRST.includes(code)),
]

/** Sums amounts without the drift of adding binary fractions: in cents. */
export function sum(amounts: number[]): number {
  return Math.round(amounts.reduce((total, amount) => total + Math.round(amount * 100), 0)) / 100
}

// --- Periods ---------------------------------------------------------------------------------------

export type Span = 'week' | 'month' | 'year'

function parse(iso: string) {
  const [year, month, day] = iso.split('-').map(Number)
  return new Date(year!, month! - 1, day!)
}

export function addDays(iso: string, days: number) {
  const date = parse(iso)
  date.setDate(date.getDate() + days)
  return todayIso(date)
}

/** The Monday of the week [iso] lies in. */
export function weekStart(iso: string = todayIso()) {
  return addDays(iso, -((parse(iso).getDay() + 6) % 7))
}

/** The first day of the month [iso] lies in. */
export function monthStart(iso: string = todayIso()) {
  return `${iso.slice(0, 7)}-01`
}

/** The first day of the year [iso] lies in. */
export function yearStart(iso: string = todayIso()) {
  return `${iso.slice(0, 4)}-01-01`
}

/** The first day of the month [months] after (or before) the one [first] begins. */
export function addMonths(first: string, months: number) {
  const date = parse(monthStart(first))
  date.setMonth(date.getMonth() + months)
  return todayIso(date)
}

/** The last day of the month [iso] lies in. */
export function monthEnd(iso: string) {
  return addDays(addMonths(iso, 1), -1)
}

/** The days from [from] to [to], both included. */
export function dayCount(from: string, to: string) {
  return Math.round((parse(to).getTime() - parse(from).getTime()) / 86_400_000) + 1
}

/** The first day of the [span] that [iso] lies in. */
export function spanStart(span: Span, iso: string = todayIso()) {
  return span === 'week' ? weekStart(iso) : span === 'month' ? monthStart(iso) : yearStart(iso)
}

/** The last day of the [span] beginning on [start]. */
export function spanEnd(span: Span, start: string) {
  return span === 'week' ? addDays(start, 6) : span === 'month' ? monthEnd(start) : `${start.slice(0, 4)}-12-31`
}

/** The start of the [span] [by] spans after (or before) the one beginning on [start]. */
export function moveSpan(span: Span, start: string, by: number) {
  return span === 'week' ? addDays(start, 7 * by) : addMonths(start, span === 'month' ? by : 12 * by)
}

/** The weekday's name, e.g. "Mon", in the reader's language. */
export function weekdayName(iso: string, locale: string, style: 'short' | 'long' = 'short') {
  return new Intl.DateTimeFormat(locale, { weekday: style }).format(parse(iso))
}

/** The name of the month [iso] lies in, e.g. "March 2026". */
export function monthName(iso: string, locale: string, style: 'long' | 'short' = 'long', withYear = true) {
  return new Intl.DateTimeFormat(locale, { month: style, ...(withYear ? { year: 'numeric' } : {}) }).format(parse(monthStart(iso)))
}

/** A period's name: this week or month, a month's name, a year, or its first and last day. */
export function periodLabel(span: Span, start: string, locale: string, t: (key: string) => string, formatDay: (iso: string) => string) {
  const current = spanStart(span)
  if (span === 'year') return start === current ? `${t('money.thisYear')} · ${start.slice(0, 4)}` : start.slice(0, 4)
  if (span === 'month') return start === current ? `${t('money.thisMonth')} · ${monthName(start, locale)}` : monthName(start, locale)
  return start === current ? t('money.thisWeek') : `${formatDay(start)} – ${formatDay(spanEnd(span, start))}`
}

// --- Charts ----------------------------------------------------------------------------------------

/** A slice or a stacked part: a category (or none) with its amount. */
export interface Part { key: string; categoryId?: string | null; amount: number }

/**
 * The parts to draw for the totals, largest first, at most [max]: the smallest beyond fold into
 * "other", so no colour is ever used twice for different series.
 */
export function foldParts(totals: CategoryTotal[], max = 7): Part[] {
  const sorted = totals.filter(total => total.amount > 0).sort((a, b) => b.amount - a.amount)
  const kept = sorted.slice(0, sorted.length > max ? max - 1 : max)
  const rest = sorted.slice(kept.length)
  return [
    ...kept.map(total => ({ key: total.categoryId ?? 'none', categoryId: total.categoryId, amount: total.amount })),
    ...(rest.length ? [{ key: 'rest', amount: sum(rest.map(total => total.amount)) }] : []),
  ]
}

/** The entries' amounts per category, as totals. */
export function totalsByCategory(entries: Entry[]): CategoryTotal[] {
  const totals = new Map<string, CategoryTotal>()
  for (const entry of entries) {
    const key = entry.categoryId ?? 'none'
    const total = totals.get(key) ?? { categoryId: entry.categoryId ?? null, amount: 0, entries: 0 }
    total.amount = sum([total.amount, entry.amount])
    total.entries++
    totals.set(key, total)
  }
  return [...totals.values()]
}

/** A day of a period with what was spent on it per category. */
export interface ChartDay { day: string; totals: CategoryTotal[]; total: number }

/** The days from [from] to [to], each with the expenses of the entries on it. */
export function chartDays(from: string, to: string, entries: Entry[]): ChartDay[] {
  const expenses = entries.filter(entry => entry.kind === 'EXPENSE')
  return Array.from({ length: dayCount(from, to) }, (_, index) => {
    const day = addDays(from, index)
    const totals = totalsByCategory(expenses.filter(entry => entry.day === day))
    return { day, totals, total: sum(totals.map(total => total.amount)) }
  })
}

/** The entries as CSV for a spreadsheet: one row each, with a header, separated by semicolons. */
export function entriesCsv(entries: Entry[], categories: Category[], t: (key: string) => string): string {
  const quote = (value: string) => /[";\n]/.test(value) ? `"${value.replace(/"/g, '""')}"` : value
  const byId = new Map(categories.map(category => [category.id, category]))
  const rows = entries.map(entry => [
    entry.day,
    outgoing(entry.kind) ? (-entry.amount).toFixed(2) : entry.amount.toFixed(2),
    entry.payee?.name ?? '',
    entry.categoryId ? categoryName(byId.get(entry.categoryId), t) : '',
    entry.payment ? t(`money.payment.${entry.payment}`) : '',
    entry.note ?? '',
    t(`money.kind.${entry.kind}`),
  ])
  const header = ['day', 'amount', 'payee', 'category', 'payment', 'note', 'kind'].map(column => t(`money.csv.${column}`))
  return [header, ...rows].map(row => row.map(quote).join(';')).join('\n') + '\n'
}

/** Downloads the entries as a CSV file named [filename], with a byte order mark so spreadsheets read it as UTF-8. */
export function downloadEntriesCsv(entries: Entry[], categories: Category[], t: (key: string) => string, filename: string) {
  const blob = new Blob(['\ufeff', entriesCsv(entries, categories, t)], { type: 'text/csv;charset=utf-8' })
  const link = document.createElement('a')
  link.href = URL.createObjectURL(blob)
  link.download = filename
  link.click()
  URL.revokeObjectURL(link.href)
}
