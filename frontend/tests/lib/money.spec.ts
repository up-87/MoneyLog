import {
  addMonths, chartDays, entriesCsv, foldParts, formatMoney, moveSpan, parseAmount, spanEnd, spanStart, sum, totalsByCategory,
  type Category, type Entry,
} from '@/lib/money'

const entry = (day: string, amount: number, categoryId?: string, extra: Partial<Entry> = {}): Entry =>
  ({ id: `${day}-${amount}`, kind: 'EXPENSE', day, amount, categoryId, ...extra })

describe('money', () => {
  it('reads amounts as people type them', () => {
    expect(parseAmount('12,50', 'EUR')).toBe(12.5)
    expect(parseAmount('12.50', 'EUR')).toBe(12.5)
    expect(parseAmount('1.299,00', 'EUR')).toBe(1299)
    expect(parseAmount('1,299.00', 'USD')).toBe(1299)
    expect(parseAmount('1.299.000', 'EUR')).toBe(1299000)
    expect(parseAmount(' 7 ', 'EUR')).toBe(7)
    // More decimals than the currency has, signs and words are no amounts.
    expect(parseAmount('1.299', 'EUR')).toBeNull()
    expect(parseAmount('12,5', 'JPY')).toBeNull()
    expect(parseAmount('-3', 'EUR')).toBeNull()
    expect(parseAmount('ten', 'EUR')).toBeNull()
  })

  it('writes amounts in the reader’s way, with the currency', () => {
    expect(formatMoney(1234.5, 'EUR', 'de')).toBe('1.234,50 €')
    expect(formatMoney(1234.5, 'USD', 'en')).toBe('$1,234.50')
  })

  it('sums in cents', () => {
    expect(sum([0.1, 0.2])).toBe(0.3)
  })

  it('folds the smallest categories into one part, so no colour stands for two', () => {
    const totals = Array.from({ length: 9 }, (_, index) => ({ categoryId: `c${index}`, amount: 90 - index * 10, entries: 1 }))
    const parts = foldParts(totals)
    expect(parts).toHaveLength(7)
    expect(parts.slice(0, 6).map(part => part.key)).toEqual(['c0', 'c1', 'c2', 'c3', 'c4', 'c5'])
    expect(parts[6]).toEqual({ key: 'rest', amount: 30 + 20 + 10 })
    // Few enough, nothing is folded; empty ones are left out.
    expect(foldParts([{ categoryId: null, amount: 5, entries: 1 }, { categoryId: 'a', amount: 0, entries: 0 }])).toEqual([{ key: 'none', categoryId: null, amount: 5 }])
  })

  it('sums entries per category and per day, spending only', () => {
    const entries = [entry('2026-03-02', 10, 'food'), entry('2026-03-02', 5.5, 'food'), entry('2026-03-03', 3), entry('2026-03-03', 100, 'salary', { kind: 'INCOME' })]
    expect(totalsByCategory(entries.slice(0, 3))).toEqual([
      { categoryId: 'food', amount: 15.5, entries: 2 },
      { categoryId: null, amount: 3, entries: 1 },
    ])
    const days = chartDays('2026-03-01', '2026-03-03', entries)
    expect(days.map(day => day.total)).toEqual([0, 15.5, 3])
  })

  it('moves through weeks, months and years', () => {
    expect(spanStart('week', '2026-03-05')).toBe('2026-03-02')
    expect(spanEnd('week', '2026-03-02')).toBe('2026-03-08')
    expect(spanStart('month', '2026-03-05')).toBe('2026-03-01')
    expect(spanEnd('month', '2026-02-01')).toBe('2026-02-28')
    expect(spanEnd('year', '2026-01-01')).toBe('2026-12-31')
    expect(moveSpan('month', '2026-01-01', -1)).toBe('2025-12-01')
    expect(moveSpan('year', '2026-01-01', 1)).toBe('2027-01-01')
    expect(addMonths('2026-01-31', 1)).toBe('2026-02-01')
  })

  it('writes entries as CSV, spending negative, with their kind', () => {
    const categories: Category[] = [{ id: 'food', kind: 'EXPENSE', preset: 'GROCERIES', color: 'blue', entries: 1 }]
    const t = (key: string) => ({ 'money.preset.GROCERIES': 'Groceries', 'money.payment.CARD': 'Card' } as Record<string, string>)[key] ?? key.split('.').pop()!
    const csv = entriesCsv([entry('2026-03-02', 12.5, 'food', { payee: { id: 'p', name: 'Market; corner', kind: 'STORE' }, payment: 'CARD', note: 'said "hi"' })], categories, t)
    expect(csv).toBe('day;amount;payee;category;payment;note;kind\n2026-03-02;-12.50;"Market; corner";Groceries;Card;"said ""hi""";EXPENSE\n')
  })
})
