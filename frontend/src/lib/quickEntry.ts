import { addDays, parseAmount, type Entry, type MoneyKind, type Payee } from './money'

/** What a line typed in a hurry says: an amount, maybe a payee and a day. */
export interface QuickEntry {
  kind: MoneyKind
  amount: number
  day: string
  /** A payee the account has; else [payeeName] is a new one, if any was typed. */
  payee?: Payee
  payeeName?: string
}

const YESTERDAY = ['yesterday', 'gestern']

/**
 * Reads a line such as "12,50 corner market", "corner 12.50 yesterday" or "+2500 salary": the first
 * word that is an amount is the amount, a "+" before it makes it income, "yesterday" (or "gestern")
 * the day before [today], and the rest the payee: one of the account's own if its name is the rest
 * or, as the only one, begins with it. Null without an amount.
 */
export function parseQuickEntry(text: string, currency: string, payees: Payee[], today: string): QuickEntry | null {
  const words = text.trim().split(/\s+/).filter(Boolean)
  let amount: number | null = null
  let kind: MoneyKind = 'EXPENSE'
  let day = today
  const rest: string[] = []
  for (const word of words) {
    if (amount == null) {
      const income = word.startsWith('+')
      const parsed = parseAmount(word.replace(/^[+-]/, '').replace(/[€$£]/g, ''), currency)
      if (parsed) {
        amount = parsed
        if (income) kind = 'INCOME'
        continue
      }
    }
    if (YESTERDAY.includes(word.toLowerCase())) {
      day = addDays(today, -1)
      continue
    }
    rest.push(word)
  }
  if (amount == null) return null
  const name = rest.join(' ')
  if (!name) return { kind, amount, day }
  const lower = name.toLowerCase()
  const starting = payees.filter(payee => payee.name.toLowerCase().startsWith(lower))
  const payee = payees.find(payee => payee.name.toLowerCase() === lower) ?? (starting.length === 1 ? starting[0] : undefined)
  return payee ? { kind, amount, day, payee } : { kind, amount, day, payeeName: name }
}

/** Something logged often: its latest entry, how often, and the amount it usually comes to. */
export interface UsualEntry { entry: Entry; times: number; amount: number }

/**
 * What is spent at the same payee again and again, most often first: the amount it came to most
 * often (the latest of equally frequent ones), for logging it again in one tap. [entries] are
 * newest first, as the timeline gives them.
 */
export function usualEntries(entries: Entry[], max = 6): UsualEntry[] {
  const byPayee = new Map<string, Entry[]>()
  for (const entry of entries) {
    if (entry.kind !== 'EXPENSE' || !entry.payee || entry.recurrenceId) continue
    byPayee.set(entry.payee.id, [...byPayee.get(entry.payee.id) ?? [], entry])
  }
  return [...byPayee.values()]
    .filter(group => group.length >= 2)
    .map(group => {
      const counts = new Map<number, number>()
      for (const entry of group) counts.set(entry.amount, (counts.get(entry.amount) ?? 0) + 1)
      const most = Math.max(...counts.values())
      const amount = group.find(entry => counts.get(entry.amount) === most)!.amount
      return { entry: group[0]!, times: group.length, amount }
    })
    .sort((a, b) => b.times - a.times || b.entry.day.localeCompare(a.entry.day))
    .slice(0, max)
}
