import { csvRows, toStatement, type ReadRow, type Statement } from './bankImport'
import type { Payment } from './money'

/**
 * Reading any bank's CSV statement: which column holds what is guessed from the header, shown to be
 * checked, and remembered on this device for the next file with the same header.
 */

export type DateOrder = 'DMY' | 'MDY' | 'YMD'

export interface CsvLayout {
  delimiter: string
  /** The row holding the column names; the rows after it are the bookings. */
  headerRow: number
  day: number
  /** One column with the signed amount, or -1 where spending and income have a column each. */
  amount: number
  debit: number
  credit: number
  payee: number
  purpose: number
  dateOrder: DateOrder
}

export interface CsvFile {
  rows: string[][]
  layout: CsvLayout
  header: string[]
}

const DELIMITERS = [';', ',', '\t', '|']

/** The most common row length of more than one column. */
function usualWidth(rows: string[][]): number {
  const counts = new Map<number, number>()
  for (const row of rows) if (row.length > 1) counts.set(row.length, (counts.get(row.length) ?? 0) + 1)
  return [...counts].sort((one, other) => other[1] - one[1] || other[0] - one[0])[0]?.[0] ?? 0
}

function find(header: string[], ...patterns: RegExp[]): number {
  for (const pattern of patterns) {
    const index = header.findIndex(name => pattern.test(name))
    if (index >= 0) return index
  }
  return -1
}

/** Which order a column's days are written in. */
export function guessDateOrder(values: string[]): DateOrder {
  const parts = values.map(value => value.trim().split(/[./-]/)).filter(part => part.length === 3)
  if (parts.some(([first]) => first!.length === 4)) return 'YMD'
  if (parts.some(([first]) => Number(first) > 12)) return 'DMY'
  if (parts.some(([, second]) => Number(second) > 12)) return 'MDY'
  // Neither tells: as written where the bank most likely is.
  return values.some(value => value.includes('/')) && !values.some(value => value.includes('.')) ? 'MDY' : 'DMY'
}

/** A day written in [order] (19.10.2018, 10/19/18, 2018-10-19), ISO; undefined for anything else. */
export function readDay(text: string, order: DateOrder): string | undefined {
  const parts = text.trim().split(/[./-]/)
  if (parts.length !== 3 || parts.some(part => !/^\d{1,4}$/.test(part))) return undefined
  const [year, month, day] = order === 'YMD' ? parts : order === 'DMY' ? [parts[2], parts[1], parts[0]] : [parts[2], parts[0], parts[1]]
  const fullYear = year!.length === 2 ? `20${year}` : year!
  const iso = `${fullYear}-${month!.padStart(2, '0')}-${day!.padStart(2, '0')}`
  // A day that is in the calendar: 31.02. is not.
  return /^\d{4}-\d{2}-\d{2}$/.test(iso) && new Date(`${iso}T00:00:00Z`).toISOString().startsWith(iso) ? iso : undefined
}

/**
 * An amount as banks write it: with a decimal comma or point and maybe thousands marks, a currency,
 * a minus before or after it, or in brackets. NaN for anything else.
 */
export function readAmount(text: string): number {
  let value = text.trim()
  if (!value) return Number.NaN
  const negative = /^\(.*\)$/.test(value) || /^-|-$|^−|−$/.test(value.replace(/[^\d,.\-−()]/g, ''))
  value = value.replace(/[^\d,.]/g, '')
  // The last mark is the decimal one when one or two digits follow it; otherwise they all mark thousands.
  const decimal = /[.,](\d{1,2})$/.exec(value)
  const number = decimal
    ? Number(`${value.slice(0, decimal.index).replace(/[.,]/g, '')}.${decimal[1]}`)
    : Number(value.replace(/[.,]/g, ''))
  return value && Number.isFinite(number) ? (negative ? -number : number) : Number.NaN
}

/** The file read, and which column likely holds what. */
export function sniffCsv(text: string): CsvFile | undefined {
  const [delimiter, rows] = DELIMITERS
    .map(candidate => [candidate, csvRows(text, candidate)] as const)
    .map(([candidate, parsed]) => [candidate, parsed, usualWidth(parsed)] as const)
    .sort((one, other) => other[2] - one[2])
    .map(([candidate, parsed]) => [candidate, parsed] as const)[0]!
  const width = usualWidth(rows)
  if (width < 2) return undefined
  // The header: the first full row of the usual width that is mostly words, not numbers.
  const headerRow = rows.findIndex(row => row.length >= width && row.filter(cell => /[a-zäöü]/i.test(cell) && !/^[\d\s.,/-]+$/.test(cell)).length >= Math.ceil(width / 2))
  if (headerRow < 0) return undefined
  const header = rows[headerRow]!.map(name => name.trim())
  const remembered = recall(header)
  if (remembered) return { rows, header, layout: { ...remembered, delimiter, headerRow } }

  const debit = find(header, /^soll|^debit|^ausgang|belastung|withdrawal|^out/i)
  const credit = find(header, /^haben|^credit|^eingang|gutschrift|deposit|^in$/i)
  const found = find(header, /^betrag|^amount|^umsatz\b|^value|^summe/i, /betrag|amount/i)
  // "Debit Amount" and "Credit Amount" are a column each, not one signed amount.
  const amount = debit >= 0 && credit >= 0 && (found === debit || found === credit) ? -1 : found
  const layout: CsvLayout = {
    delimiter,
    headerRow,
    day: find(header, /buchungs(tag|datum)|booking date|^datum$|^date$/i, /datum|date|tag/i),
    amount,
    debit: amount >= 0 ? -1 : debit,
    credit: amount >= 0 ? -1 : credit,
    payee: find(header, /empfänger|empfaenger|auftraggeber|begünstigt|beguenstigt|zahlungspflichtig|payee|counterparty|^name|partner|gegen/i, /beschreibung|description/i),
    purpose: find(header, /verwendungszweck|purpose|reference|memo|remittance/i, /buchungstext|^text|details|description/i),
    dateOrder: 'DMY',
  }
  layout.dateOrder = guessDateOrder(rows.slice(headerRow + 1, headerRow + 30).map(row => row[layout.day] ?? ''))
  return { rows, header, layout }
}

/** What a layout still lacks to read the file: the day, and an amount or both its columns. */
export function layoutComplete(layout: CsvLayout): boolean {
  return layout.day >= 0 && (layout.amount >= 0 || (layout.debit >= 0 && layout.credit >= 0))
}

/** Reads the rows below the header as [layout] says, and remembers the layout for the next file like it. */
export async function readCsv(file: CsvFile, layout: CsvLayout): Promise<Statement> {
  remember(file.header, layout)
  const cell = (row: string[], index: number) => (index >= 0 ? row[index] ?? '' : '').replace(/\s+/g, ' ').trim()
  const read: ReadRow[] = []
  for (const row of file.rows.slice(layout.headerRow + 1)) {
    const day = readDay(cell(row, layout.day), layout.dateOrder)
    const amount = layout.amount >= 0
      ? readAmount(cell(row, layout.amount))
      : -Math.abs(readAmount(cell(row, layout.debit)) || 0) + Math.abs(readAmount(cell(row, layout.credit)) || 0)
    if (!day || !Number.isFinite(amount) || amount === 0) continue
    const purpose = cell(row, layout.purpose)
    // How it was paid, from the whole row: banks put the booking's type in a column of its own.
    const words = row.join(' ')
    const payment: Payment = /lastschrift|direct debit|sepa-?basis/i.test(words) ? 'DIRECT_DEBIT' : /kartenzahlung|card payment|debitk|girocard/i.test(words) ? 'CARD' : 'TRANSFER'
    read.push({ day, amount, counterparty: cell(row, layout.payee), purpose: layout.purpose === layout.payee ? '' : purpose, payment, words })
  }
  return toStatement(`csv:${file.header.join('|')}`, 'ACCOUNT', '', read, 0)
}

const STORE = 'moneylog.csvLayouts'

function recall(header: string[]): Omit<CsvLayout, 'delimiter' | 'headerRow'> | undefined {
  try {
    return (JSON.parse(localStorage.getItem(STORE) ?? '{}') as Record<string, CsvLayout>)[header.join('|')]
  } catch {
    return undefined
  }
}

function remember(header: string[], layout: CsvLayout) {
  try {
    const layouts = JSON.parse(localStorage.getItem(STORE) ?? '{}') as Record<string, CsvLayout>
    layouts[header.join('|')] = layout
    localStorage.setItem(STORE, JSON.stringify(layouts))
  } catch {
    // Without storage, the layout is chosen again next time.
  }
}
