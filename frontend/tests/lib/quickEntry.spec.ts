import { parseQuickEntry, usualEntries } from '@/lib/quickEntry'
import type { Entry, Payee } from '@/lib/money'

const payee = (id: string, name: string): Payee => ({ id, name, kind: 'STORE', entries: 1, spent: 1 })
const payees = [payee('corner', 'Corner Market'), payee('cafe', 'Café Blau'), payee('cafe2', 'Café Rot')]

describe('parseQuickEntry', () => {
  it('reads an amount and a payee the account has, whole or by its only beginning', () => {
    expect(parseQuickEntry('12,50 corner', 'EUR', payees, '2026-12-08')).toEqual({ kind: 'EXPENSE', amount: 12.5, day: '2026-12-08', payee: payees[0] })
    expect(parseQuickEntry('café blau 3.20', 'EUR', payees, '2026-12-08')?.payee?.id).toBe('cafe')
  })

  it('takes an unknown or unclear payee as a new name', () => {
    expect(parseQuickEntry('4 café', 'EUR', payees, '2026-12-08')).toEqual({ kind: 'EXPENSE', amount: 4, day: '2026-12-08', payeeName: 'café' })
  })

  it('reads income, yesterday and a currency sign, and nothing without an amount', () => {
    expect(parseQuickEntry('+2500 salary gestern', 'EUR', [], '2026-12-01')).toEqual({ kind: 'INCOME', amount: 2500, day: '2026-11-30', payeeName: 'salary' })
    expect(parseQuickEntry('9€', 'EUR', [], '2026-12-08')).toEqual({ kind: 'EXPENSE', amount: 9, day: '2026-12-08' })
    expect(parseQuickEntry('bakery', 'EUR', [], '2026-12-08')).toBeNull()
    expect(parseQuickEntry('', 'EUR', [], '2026-12-08')).toBeNull()
  })
})

describe('usualEntries', () => {
  const entry = (id: string, payeeId: string, amount: number, day: string, extra: Partial<Entry> = {}): Entry =>
    ({ id, kind: 'EXPENSE', day, amount, payee: { id: payeeId, name: payeeId, kind: 'STORE' }, ...extra })

  it('offers what is spent at the same payee again and again, at its most frequent amount', () => {
    const usual = usualEntries([
      entry('1', 'bakery', 4.2, '2026-12-08'),
      entry('2', 'bakery', 3.5, '2026-12-07'),
      entry('3', 'bakery', 4.2, '2026-12-06'),
      entry('4', 'cafe', 3, '2026-12-05'),
      entry('5', 'cafe', 3.2, '2026-12-04'),
      entry('6', 'once', 99, '2026-12-03'),
      entry('7', 'rent', 800, '2026-12-01', { recurrenceId: 'r' }),
      entry('8', 'rent', 800, '2026-11-01', { recurrenceId: 'r' }),
      entry('9', 'job', 3000, '2026-12-01', { kind: 'INCOME' }),
      entry('10', 'job', 3000, '2026-11-01', { kind: 'INCOME' }),
    ])
    expect(usual.map(item => [item.entry.payee!.id, item.times, item.amount])).toEqual([['bakery', 3, 4.2], ['cafe', 2, 3]])
  })
})
