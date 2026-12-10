import { guessDateOrder, layoutComplete, readAmount, readCsv, readDay, sniffCsv } from '@/lib/csvImport'

describe('any bank\'s CSV', () => {
  beforeEach(() => localStorage.clear())

  it('reads amounts and days as banks write them', () => {
    expect(readAmount('-1.234,56 €')).toBe(-1234.56)
    expect(readAmount('1,234.56')).toBe(1234.56)
    expect(readAmount('12,50-')).toBe(-12.5)
    expect(readAmount('(8.00)')).toBe(-8)
    expect(readAmount('EUR -3,1')).toBe(-3.1)
    expect(readAmount('1,299')).toBe(1299)
    expect(readAmount('')).toBeNaN()
    expect(readDay('19.10.2018', 'DMY')).toBe('2018-10-19')
    expect(readDay('10/19/18', 'MDY')).toBe('2018-10-19')
    expect(readDay('2018-10-19', 'YMD')).toBe('2018-10-19')
    expect(readDay('31.02.2018', 'DMY')).toBeUndefined()
    expect(readDay('yesterday', 'DMY')).toBeUndefined()
    expect(guessDateOrder(['01.02.2026', '13.02.2026'])).toBe('DMY')
    expect(guessDateOrder(['02/13/2026'])).toBe('MDY')
    expect(guessDateOrder(['2026-02-13'])).toBe('YMD')
  })

  it('finds the header and its columns, a signed amount in one', async () => {
    const text = [
      'Umsätze Girokonto;Zeitraum: 01.11.2026 - 30.11.2026',
      '',
      'Buchungstag;Valuta;Auftraggeber/Empfänger;Buchungstext;Verwendungszweck;Saldo;Betrag;Währung',
      '27.11.2026;27.11.2026;Bakery;Lastschrift;Brötchen;1.000,00;-3,10;EUR',
      '26.11.2026;26.11.2026;Employer AG;Gutschrift;Gehalt;1.003,10;3.100,00;EUR',
      '25.11.2026;25.11.2026;Broker;Überweisung;Sparplan ETF;-2.096,90;-250,00;EUR',
    ].join('\n')
    const file = sniffCsv(text)!
    expect(file.layout).toMatchObject({ delimiter: ';', headerRow: 2, day: 0, amount: 6, payee: 2, purpose: 4, dateOrder: 'DMY' })
    expect(layoutComplete(file.layout)).toBe(true)
    const statement = await readCsv(file, file.layout)
    expect(statement.rows.map(({ ref: _ref, ...row }) => row)).toEqual([
      { day: '2026-11-27', amount: -3.1, counterparty: 'Bakery', purpose: 'Brötchen', payment: 'DIRECT_DEBIT', saving: false, transfer: false },
      { day: '2026-11-26', amount: 3100, counterparty: 'Employer AG', purpose: 'Gehalt', payment: 'TRANSFER', saving: false, transfer: false },
      { day: '2026-11-25', amount: -250, counterparty: 'Broker', purpose: 'Sparplan ETF', payment: 'TRANSFER', saving: true, transfer: false },
    ])
  })

  it('reads spending and income from a column each, and remembers a layout corrected by hand', async () => {
    const text = 'Date,Description,Debit,Credit\n11/27/2026,"Coffee, large",4.20,\n11/26/2026,Salary,,"3,100.00"\n'
    const file = sniffCsv(text)!
    expect(file.layout).toMatchObject({ delimiter: ',', day: 0, amount: -1, debit: 2, credit: 3, payee: 1, dateOrder: 'MDY' })
    const statement = await readCsv(file, { ...file.layout, purpose: -1 })
    expect(statement.rows.map(row => [row.day, row.amount, row.counterparty])).toEqual([['2026-11-27', -4.2, 'Coffee, large'], ['2026-11-26', 3100, 'Salary']])
    // The next file with this header takes the layout as it was read.
    expect(sniffCsv(text)!.layout.purpose).toBe(-1)
  })

  it('takes "Debit Amount" and "Credit Amount" for a column each, not for one signed amount', async () => {
    const text = 'Transaction Date,Transaction Description,Debit Amount,Credit Amount,Balance\n27/11/2026,Coffee,4.20,,95.80\n26/11/2026,Salary,,100.00,100.00\n'
    const file = sniffCsv(text)!
    expect(file.layout).toMatchObject({ day: 0, amount: -1, debit: 2, credit: 3, dateOrder: 'DMY' })
    const statement = await readCsv(file, file.layout)
    expect(statement.rows.map(row => row.amount)).toEqual([-4.2, 100])
  })

  it('turns away a file without columns', () => {
    expect(sniffCsv('just some text\nwithout columns')).toBeUndefined()
  })
})
