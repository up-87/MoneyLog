import { formatDate, formatDateInput, parseDateInput } from '@/lib/dateFormat'

describe('formatDate', () => {
  it('uses the selected UI language', () => {
    expect(formatDate('2026-07-28', 'DAY', 'de')).toBe('28.07.2026')
    expect(formatDate('2026-07-28', 'DAY', 'en')).toBe('Jul 28, 2026')
  })

  it('preserves partial date precision', () => {
    expect(formatDate('2026-01-01', 'YEAR', 'en')).toBe('2026')
    expect(formatDate('2026-07-01', 'MONTH', 'de')).toBe('Juli 2026')
  })

  it('formats and parses date inputs according to the selected UI language', () => {
    expect(formatDateInput('1990-05-12', 'de')).toBe('12.05.1990')
    expect(formatDateInput('1990-05-12', 'en')).toBe('05/12/1990')
    expect(parseDateInput('12.05.1990', 'de')).toBe('1990-05-12')
    expect(parseDateInput('05/12/1990', 'en')).toBe('1990-05-12')
    expect(parseDateInput('31.02.1990', 'de')).toBeNull()
  })
})
