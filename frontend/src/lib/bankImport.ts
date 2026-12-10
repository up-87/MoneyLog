import type { Payee, PayeeKind, Payment } from './money'

/**
 * Reading a bank statement: what every format shares, and DKB's CSV files (the current online
 * banking's Girokonto, Tagesgeld and Visa files since 2023, and the old portal's Girokonto and Visa
 * files). CAMT.053 is read in camtImport.ts, any other bank's CSV in csvImport.ts. The file is read in
 * the browser; only the entries chosen for import are sent.
 */

export type StatementKind = 'ACCOUNT' | 'CARD'

export interface StatementRow {
  /** The day the money went, ISO: for a card payment the day of the purchase where the bank tells it. */
  day: string
  /** Below zero for money spent. */
  amount: number
  /** Who was paid or who paid, as the bank names them. */
  counterparty: string
  /** The purpose, without what only repeats the card payment's day. */
  purpose: string
  payment: Payment
  /** Money put aside or taken back: a depot, a savings plan, a savings account. Imported as such. */
  saving: boolean
  /** Money moved between one's own accounts, or taken out as cash: not spending, so not imported unless chosen. */
  transfer: boolean
  /** The row's fingerprint, the same in every file that holds it. */
  ref: string
}

export interface Statement {
  kind: StatementKind
  /** The account's IBAN or the card's name, as the file gives it. */
  account: string
  /** The currency of the amounts, where the file tells it. */
  currency?: string
  rows: StatementRow[]
  /** Rows not yet booked ("Vorgemerkt"), left out: they may still change. */
  pending: number
}

/** The file's text: UTF-8 as the current online banking writes, else Latin-1 as the old portal did. */
export function decodeStatement(bytes: ArrayBuffer): string {
  let text: string
  try {
    text = new TextDecoder('utf-8', { fatal: true }).decode(bytes)
  } catch {
    text = new TextDecoder('iso-8859-1').decode(bytes)
  }
  return text.replace(/^﻿/, '')
}

/** The rows of a CSV separated by [delimiter], with fields in double quotes that may hold it, quotes and line breaks. */
export function csvRows(text: string, delimiter = ';'): string[][] {
  const rows: string[][] = []
  let row: string[] = []
  let field = ''
  let quoted = false
  for (let index = 0; index < text.length; index++) {
    const char = text[index]
    if (quoted) {
      if (char === '"' && text[index + 1] === '"') { field += '"'; index++ }
      else if (char === '"') quoted = false
      else field += char
    } else if (char === '"') quoted = true
    else if (char === delimiter) { row.push(field); field = '' }
    else if (char === '\n' || char === '\r') {
      if (char === '\r' && text[index + 1] === '\n') index++
      row.push(field)
      rows.push(row)
      row = []
      field = ''
    } else field += char
  }
  if (field || row.length) rows.push([...row, field])
  return rows
}

/** An amount as the bank writes it ("-1.234,56 €", "2,49", "-16,78"), or NaN. */
export function bankAmount(text: string): number {
  const cleaned = text.replace(/[^\d,.-]/g, '')
  return Number(cleaned.includes(',') ? cleaned.replace(/\./g, '').replace(',', '.') : cleaned)
}

/** A day as the bank writes it (25.08.23 or 19.10.2018), ISO; undefined for anything else. */
export function bankDay(text: string): string | undefined {
  const match = /^(\d{2})\.(\d{2})\.(\d{2}|\d{4})$/.exec(text.trim())
  if (!match) return undefined
  const [, day, month, year] = match
  return `${year!.length === 2 ? `20${year}` : year}-${month}-${day}`
}

const SAVING = /tagesgeld|festgeld|sparplan|sparkonto|depot|wertpapier|\betf\b|broker|trade republic|scalable capital/i
const TRANSFER = /ausgleich kreditkarte|kreditkartenabrechnung|umbuchung|übertrag|geldautomat|bargeldauszahlung|bargeldabhebung|\bgaa\b/i
/** What starts a card payment's purpose in the current online banking: "2023-08-24 Debitk.99 VISA Debit". */
const CARD_PURPOSE = /^(\d{4}-\d{2}-\d{2})\s+Debitk\.\s*\d+\s*(VISA Debit|Visa Debit)?\s*/i

function column(header: string[], ...names: string[]): number {
  return header.findIndex(cell => names.some(name => cell.trim().toLowerCase().startsWith(name.toLowerCase())))
}

/** Reads a DKB statement; undefined for a file that is not one. */
export async function parseDkb(text: string): Promise<Statement | undefined> {
  // The old portal ends every row with a semicolon: an empty last field that is no column.
  const rows = csvRows(text).map(cells => cells.length > 1 && cells[cells.length - 1] === '' ? cells.slice(0, -1) : cells)
  const first = rows[0] ?? []
  const label = (first[0] ?? '').trim()
  const kind: StatementKind | undefined = /^(Karte|Kreditkarte:)$/.test(label) ? 'CARD'
    : /^(Girokonto|Tagesgeld|Konto|Kontonummer:)$/.test(label) ? 'ACCOUNT' : undefined
  const headerAt = rows.findIndex(row => column(row, 'Wertstellung') >= 0 && column(row, 'Betrag') >= 0)
  if (!kind || headerAt < 0) return undefined
  const header = rows[headerAt]!
  const at = {
    day: kind === 'CARD' ? column(header, 'Belegdatum') : column(header, 'Buchungsdatum', 'Buchungstag'),
    amount: column(header, 'Betrag'),
    status: column(header, 'Status'),
    payer: column(header, 'Zahlungspflichtige'),
    payee: column(header, 'Zahlungsempf'),
    party: column(header, 'Auftraggeber', 'Beschreibung'),
    purpose: column(header, 'Verwendungszweck'),
    type: column(header, 'Umsatztyp', 'Buchungstext'),
  }
  const cell = (row: string[], index: number) => (index >= 0 ? row[index] ?? '' : '').replace(/\s+/g, ' ').trim()
  const account = (first[1] ?? '').trim()

  let pending = 0
  const read: ReadRow[] = []
  for (const row of rows.slice(headerAt + 1)) {
    if (row.every(value => !value.trim())) continue
    if (at.status >= 0 && cell(row, at.status) && cell(row, at.status) !== 'Gebucht') { pending++; continue }
    const booked = bankDay(cell(row, at.day))
    const amount = bankAmount(cell(row, at.amount))
    if (!booked || !Number.isFinite(amount) || amount === 0) continue
    // Money spent went to the payee, money received came from the payer; the old files and the card have one column for both.
    const counterparty = at.payer >= 0 || at.payee >= 0
      ? (amount < 0 ? cell(row, at.payee) || cell(row, at.payer) : cell(row, at.payer) || cell(row, at.payee))
      : cell(row, at.party)
    let purpose = cell(row, at.purpose)
    const type = cell(row, at.type)
    let day = booked
    let payment: Payment = kind === 'CARD' ? 'CARD' : /lastschrift/i.test(type) ? 'DIRECT_DEBIT' : 'TRANSFER'
    const card = CARD_PURPOSE.exec(purpose)
    if (card) {
      payment = 'CARD'
      // The purchase's day, unless it is not a few days before the booking.
      const days = (Date.parse(booked) - Date.parse(card[1]!)) / 86_400_000
      if (days >= 0 && days <= 10) day = card[1]!
      purpose = purpose.slice(card[0].length).trim()
    } else if (/kartenzahlung|debitk/i.test(type)) payment = 'CARD'
    read.push({ day, amount, counterparty, purpose, payment, words: type })
  }
  return toStatement(`dkb${kind === 'CARD' ? '-card' : ''}`, kind, account, read, pending, 'EUR')
}

/** A row as a format reads it, before it is told what it likely is and given its fingerprint. */
export interface ReadRow {
  day: string
  amount: number
  counterparty: string
  purpose: string
  payment: Payment
  /** Further words of the bank's about the row, e.g. its type, to tell savings and transfers. */
  words?: string
  /** The bank's own reference of the booking, where it gives one: the fingerprint then rests on it. */
  bankRef?: string
}

/**
 * The statement of the rows a format read, from [source] (a format and its account): each row told
 * whether it is money put aside or moved between one's own accounts, and given its fingerprint.
 */
export async function toStatement(source: string, kind: StatementKind, account: string, read: ReadRow[], pending: number, currency?: string): Promise<Statement> {

  // The same row twice on a day (two coffees) is two entries: the n-th of its kind is told apart by n.
  const seen = new Map<string, number>()
  const rows: StatementRow[] = []
  for (const { words = '', bankRef, ...row } of read) {
    const key = bankRef
      ? [source, account, 'ref', bankRef, row.amount.toFixed(2)].join('\u001f')
      : [source, account, row.day, row.amount.toFixed(2), row.counterparty, row.purpose].join('\u001f')
    const occurrence = (seen.get(key) ?? 0) + 1
    seen.set(key, occurrence)
    const text = `${row.counterparty} ${row.purpose} ${words}`
    const saving = SAVING.test(text)
    rows.push({ ...row, saving, transfer: !saving && TRANSFER.test(text), ref: await sha256(`${key}\u001f${occurrence}`) })
  }
  return { kind, account, rows, pending, ...(currency ? { currency } : {}) }
}

async function sha256(text: string): Promise<string> {
  const hash = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(text))
  return Array.from(new Uint8Array(hash), byte => byte.toString(16).padStart(2, '0')).join('')
}

/**
 * The payee a row is at: one of the account's whose name the bank's name holds (the longest, so
 * "Rewe" finds "REWE Markt GmbH"), else a name made from the bank's: a card payment's
 * "SHOP NAME/TOWN//DE" is the shop, a PayPal payment is where one bought.
 */
export function suggestPayee(row: Pick<StatementRow, 'counterparty' | 'purpose'>, payees: Payee[]): { payee?: Payee; name: string; kind: PayeeKind } {
  let name = row.counterparty
  let kind: PayeeKind = 'OTHER'
  const paypal = /^paypal/i.test(name) ? /Ihr Einkauf bei ([^,]+)/i.exec(row.purpose) : null
  if (paypal) {
    name = paypal[1]!.trim()
    kind = 'ONLINE'
  } else if (name.includes('/')) {
    name = name.split('/')[0]!.trim()
    kind = 'STORE'
  }
  name = name.slice(0, 120)
  const lower = name.toLowerCase()
  const known = payees
    .filter(payee => payee.name.length >= 3 && (lower === payee.name.toLowerCase() || containsWord(lower, payee.name.toLowerCase())))
    .sort((one, other) => other.name.length - one.name.length)[0]
  return known ? { payee: known, name: known.name, kind: known.kind } : { name, kind }
}

function containsWord(text: string, word: string): boolean {
  const index = text.indexOf(word)
  if (index < 0) return false
  const before = text[index - 1]
  const after = text[index + word.length]
  return (!before || !/[\p{L}\d]/u.test(before)) && (!after || !/[\p{L}\d]/u.test(after))
}
