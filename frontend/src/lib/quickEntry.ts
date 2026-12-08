import { addDays, parseAmount, type MoneyKind, type Payee } from './money'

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
