/**
 * What a receipt's recognized text says, as far as it can be read: its total, its day, the store's
 * name, and the postal code and country for linking it to a place. Every part may be missing; what
 * is found only fills the entry dialog for checking.
 */
export interface ReceiptReading {
  total?: number
  day?: string
  store?: string
  postalCode?: string
  /** The town beside the postal code, e.g. "brühl", lowercased. */
  town?: string
  /** An ISO 3166 code, from a country named or a VAT number's prefix. */
  country?: string
  /** The recognized text, lowercased, for matching payees and places. */
  text: string
}

/** Words that stand before a receipt's total, most telling first. */
const TOTAL_WORDS = [
  'zu zahlen', 'zahlbetrag', 'gesamtbetrag', 'endbetrag', 'gesamtsumme', 'summe', 'gesamt', 'total', 'betrag', 'amount due', 'balance due', 'to pay',
]

/** Lines that hold amounts but are not the total: what was handed over, given back, or taxed. */
const NOT_TOTAL = /\b(zwischensumme|subtotal|sub total|rückgeld|rueckgeld|zurück|zuruck|change|gegeben|bar\s*gegeben|mwst|ust|steuer|tax|vat|netto|net|brutto\s*\d|rabatt|discount|pfand)\b/

/** An amount as receipts print it: 12,99 or 12.99, maybe with thousands marks, maybe with a currency. */
const AMOUNT = /(?<![\d.,])(\d{1,3}(?:[ .]\d{3})+|\d+)[.,](\d{2})(?!\d)/g

const COUNTRIES: [RegExp, string][] = [
  [/\b(deutschland|germany)\b/, 'DE'],
  [/\b(österreich|oesterreich|austria)\b/, 'AT'],
  [/\b(schweiz|suisse|svizzera|switzerland)\b/, 'CH'],
  [/\b(nederland|niederlande|netherlands)\b/, 'NL'],
  [/\b(belgique|belgië|belgien|belgium)\b/, 'BE'],
  [/\b(france|frankreich)\b/, 'FR'],
  [/\b(danmark|dänemark|denmark)\b/, 'DK'],
  [/\b(italia|italien|italy)\b/, 'IT'],
  [/\b(españa|spanien|spain)\b/, 'ES'],
  [/\b(united kingdom|england)\b/, 'GB'],
]

function amounts(line: string): number[] {
  return [...line.matchAll(AMOUNT)].map(match => Number(`${match[1]!.replace(/[ .]/g, '')}.${match[2]}`))
}

function findTotal(lines: string[]): number | undefined {
  for (const word of TOTAL_WORDS) {
    for (let index = 0; index < lines.length; index++) {
      const line = lines[index]!
      if (!line.includes(word) || NOT_TOTAL.test(line)) continue
      // The amount stands on the same line, or on the next when the printer broke it.
      const found = amounts(line).at(-1) ?? amounts(lines[index + 1] ?? '').at(-1)
      if (found) return found
    }
  }
  // Without a word for it, the largest amount is most likely the total.
  const all = lines.filter(line => !NOT_TOTAL.test(line)).flatMap(amounts).filter(amount => amount > 0 && amount < 100_000)
  return all.length ? Math.max(...all) : undefined
}

function findDay(text: string, today: Date): string | undefined {
  const candidates: { year: number; month: number; day: number }[] = []
  for (const match of text.matchAll(/(?<!\d)(\d{1,2})[./-](\d{1,2})[./-](\d{4}|\d{2})(?!\d)/g)) {
    const year = match[3]!.length === 2 ? 2000 + Number(match[3]) : Number(match[3])
    candidates.push({ day: Number(match[1]), month: Number(match[2]), year })
  }
  for (const match of text.matchAll(/(?<!\d)(\d{4})-(\d{2})-(\d{2})(?!\d)/g)) {
    candidates.push({ year: Number(match[1]), month: Number(match[2]), day: Number(match[3]) })
  }
  const valid = candidates.filter(({ year, month, day }) => {
    const date = new Date(year, month - 1, day)
    // A real day, not in the future, and not older than a few years: a receipt in hand is recent.
    return date.getMonth() === month - 1 && date.getDate() === day && date <= today && year >= today.getFullYear() - 5
  })
  const first = valid[0]
  return first && `${first.year}-${String(first.month).padStart(2, '0')}-${String(first.day).padStart(2, '0')}`
}

/** The store's name: the first line at the top that is mostly letters, not an address or a number. */
function findStore(lines: string[]): string | undefined {
  for (const line of lines.slice(0, 6)) {
    const letters = line.replace(/[^\p{L}]/gu, '')
    if (letters.length < 3 || letters.length < line.replace(/\s/g, '').length * 0.6) continue
    if (/\b(str\.|straße|strasse|weg|platz|allee|tel|fax|www|http|ust|steuer|beleg|bon|kasse)\b/i.test(line)) continue
    return line.replace(/\s+/g, ' ').trim().replace(/(^|\s)\S/g, start => start.toUpperCase())
  }
  return undefined
}

function findCountry(text: string): string | undefined {
  for (const [pattern, code] of COUNTRIES) if (pattern.test(text)) return code
  // A VAT number names its country: DE123456789, ATU12345678, CHE-123.456.789.
  const vat = text.match(/\b(de|at|nl|be|fr|dk|it|es|ch)(?:u|e-)?[\s.]?\d{8,9}\b/)
  return vat ? vat[1]!.toUpperCase() : undefined
}

/** A German or Austrian or Swiss postal code beside a town, e.g. "50321 Brühl", and the town. */
function findPostalCode(lines: string[]): { postalCode?: string; town?: string } {
  for (const line of lines.slice(0, 10)) {
    const match = line.match(/(?:^|\s)(?:[a-z]{1,2}-)?(\d{4,5})\s+(\p{L}[\p{L}.\- ]+)/u)
    if (match) return { postalCode: match[1], town: match[2]!.trim() }
  }
  return {}
}

/** Reads what it can of a receipt's recognized text. */
export function readReceipt(recognized: string, today: Date = new Date()): ReceiptReading {
  const text = recognized.toLowerCase()
  const lines = text.split(/\r?\n/).map(line => line.trim()).filter(Boolean)
  const originalLines = recognized.split(/\r?\n/).map(line => line.trim()).filter(Boolean)
  return {
    total: findTotal(lines),
    day: findDay(text, today),
    store: findStore(originalLines),
    ...findPostalCode(lines),
    country: findCountry(text),
    text,
  }
}

/** Whether a name, e.g. a payee's or a place's, appears on the receipt, ignoring case and spacing. */
export function receiptNames(reading: ReceiptReading, name: string): boolean {
  const squeeze = (value: string) => value.toLowerCase().replace(/[^\p{L}\p{N}]/gu, '')
  const wanted = squeeze(name)
  return wanted.length >= 3 && squeeze(reading.text).includes(wanted)
}

/** A visit in PlaceLog, as far as linking an entry to it needs. */
export interface VisitCandidate {
  id: string
  placeName: string
  city?: string | null
  country?: string | null
  status: string
}

/** Whether the receipt speaks against the visit's place: another country, or a town that is not the place's. */
function contradicts(reading: ReceiptReading, visit: VisitCandidate): boolean {
  if (reading.country && visit.country && reading.country !== visit.country) return true
  if (reading.town && visit.city) {
    const town = visit.city.split(',')[0]!.trim().toLowerCase()
    if (town && !reading.town.includes(town) && !town.includes(reading.town)) return true
  }
  return false
}

/**
 * The visit an entry of that day most likely belongs to: one whose place the receipt names; else the
 * visit going on, unless the receipt speaks against its place; else, without a visit going on, one
 * whose town the receipt names. None when nothing points to one.
 */
export function chooseVisit(visits: VisitCandidate[], reading?: ReceiptReading): VisitCandidate | undefined {
  if (reading) {
    const named = visits.find(visit => receiptNames(reading, visit.placeName))
    if (named) return named
  }
  const active = visits.find(visit => visit.status === 'ACTIVE')
  if (active) return reading && contradicts(reading, active) ? undefined : active
  if (reading?.town) return visits.find(visit => visit.city && !contradicts(reading, visit))
  return undefined
}
