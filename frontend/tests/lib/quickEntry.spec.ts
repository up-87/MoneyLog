import { parseQuickEntry } from '@/lib/quickEntry'
import type { Payee } from '@/lib/money'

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
