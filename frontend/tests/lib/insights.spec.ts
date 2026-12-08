import { fixedCosts, heatmapWeeks, monthlyEquivalent, noSpendStreaks, notableTrends, weekdayAverages } from '@/lib/insights'
import type { Recurrence } from '@/lib/money'

describe('insights', () => {
  it('counts the runs of days without spending since the first entry', () => {
    const days = [{ day: '2026-12-01', spent: 5 }, { day: '2026-12-02', spent: 3 }, { day: '2026-12-06', spent: 9 }]
    // 3rd to 5th without spending; 7th and 8th go on today.
    expect(noSpendStreaks(days, '2026-11-30', '2026-12-08')).toEqual({ current: 2, longest: 3 })
    expect(noSpendStreaks(days, '2026-12-01', '2026-12-06')).toEqual({ current: 0, longest: 3 })
    expect(noSpendStreaks([], null, '2026-12-08')).toEqual({ current: 0, longest: 0 })
  })

  it('lays the year out as weeks from Monday, shaded by spending, the days to come left out', () => {
    const weeks = heatmapWeeks([{ day: '2026-12-07', spent: 10 }, { day: '2026-12-08', spent: 100 }], '2026-12-08', 2)
    expect(weeks).toHaveLength(2)
    expect(weeks[0]![0]!.day).toBe('2026-11-30')
    expect(weeks[1]![0]).toMatchObject({ day: '2026-12-07', spent: 10, level: 1 })
    expect(weeks[1]![1]).toMatchObject({ day: '2026-12-08', level: 4 })
    expect(weeks[1]![2]!.future).toBe(true)
    expect(weeks[0]![3]!.level).toBe(0)
  })

  it('averages each weekday, Monday first', () => {
    // 2026-12-07 is a Monday.
    const averages = weekdayAverages([{ day: '2026-11-30', spent: 10 }, { day: '2026-12-05', spent: 30 }], '2026-11-30', '2026-12-13')
    expect(averages).toEqual([5, 0, 0, 0, 0, 15, 0])
  })

  it('names the categories that changed markedly, largest change first', () => {
    const trends = notableTrends([
      { categoryId: 'food', recent: 300, usual: 300 },
      { categoryId: 'fun', recent: 200, usual: 100 },
      { categoryId: 'cafe', recent: 13, usual: 10 },
      { categoryId: 'trip', recent: 0, usual: 400 },
      { categoryId: 'new', recent: 90, usual: 0 },
    ])
    expect(trends.map(trend => trend.categoryId)).toEqual(['trip', 'fun', 'new'])
    expect(trends[1]!.change).toBe(1)
    expect(notableTrends([{ categoryId: 'x', recent: 50, usual: 0 }])).toEqual([])
  })

  it('sums the recurring spending still running a month and a year', () => {
    const recurrence = (id: string, interval: Recurrence['interval'], amount: number, extra: Partial<Recurrence> = {}): Recurrence =>
      ({ id, interval, amount, kind: 'EXPENSE', firstDay: '2026-01-01', nextDay: '2027-01-01', ...extra })
    expect(monthlyEquivalent({ interval: 'WEEKLY', amount: 12 })).toBe(52)
    const costs = fixedCosts([
      recurrence('rent', 'MONTHLY', 800),
      recurrence('insurance', 'YEARLY', 120),
      recurrence('ended', 'MONTHLY', 50, { nextDay: null }),
      recurrence('salary', 'MONTHLY', 3000, { kind: 'INCOME' }),
    ])
    expect(costs.running.map(cost => cost.recurrence.id)).toEqual(['rent', 'insurance'])
    expect(costs.monthly).toBe(810)
    expect(costs.yearly).toBe(9720)
  })
})
