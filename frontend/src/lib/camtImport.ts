import { toStatement, type ReadRow, type Statement } from './bankImport'
import type { Payment } from './money'

/**
 * Reading a CAMT.053 account statement (ISO 20022 XML), which many banks offer besides their CSV:
 * any version of it, by the elements' local names. A booking that collects several transactions
 * (a batch of transfers) becomes one row per transaction where each has its amount.
 */

/** Whether [text] is a CAMT.053 statement. */
export function isCamt(text: string): boolean {
  return /^\s*(<\?xml[^>]*>\s*)?<([\w-]+:)?Document\b/.test(text) && /BkToCstmrStmt/.test(text)
}

const children = (parent: Element | undefined, name: string) =>
  parent ? Array.from(parent.children).filter(child => child.localName === name) : []
const child = (parent: Element | undefined, name: string) => children(parent, name)[0]
/** The element at a path of local names below [parent]. */
const at = (parent: Element | undefined, ...path: string[]) => path.reduce<Element | undefined>((element, name) => child(element, name), parent)
const text = (element: Element | undefined) => element?.textContent?.replace(/\s+/g, ' ').trim() ?? ''

/** A party's name: in the older versions right in it, from version 8 in its Pty. */
function partyName(party: Element | undefined): string {
  return text(at(party, 'Nm')) || text(at(party, 'Pty', 'Nm'))
}

/** How a booking was paid, by its ISO bank transaction code, else by its words. */
function paymentOf(entry: Element, purpose: string): Payment {
  const family = text(at(entry, 'BkTxCd', 'Domn', 'Fmly', 'Cd'))
  if (family === 'CCRD' || /kartenzahlung|debitk|girocard|visa debit/i.test(purpose)) return 'CARD'
  if (family === 'RDDT' || family === 'IDDT') return 'DIRECT_DEBIT'
  if (family === 'CNTR' || family === 'CWDL') return 'CASH'
  return 'TRANSFER'
}

/** Reads a CAMT.053 statement; undefined for a file that is not one. */
export async function parseCamt(xml: string): Promise<Statement | undefined> {
  if (!isCamt(xml)) return undefined
  const document = new DOMParser().parseFromString(xml, 'application/xml')
  if (document.getElementsByTagName('parsererror').length) return undefined
  // By local name, whatever the version's namespace.
  const statements = Array.from(document.querySelectorAll('*')).filter(element => element.localName === 'Stmt')
  if (!statements.length) return undefined

  let pending = 0
  const read: ReadRow[] = []
  let account = ''
  let currency: string | undefined
  for (const statement of statements) {
    account ||= text(at(statement, 'Acct', 'Id', 'IBAN')) || text(at(statement, 'Acct', 'Id', 'Othr', 'Id'))
    currency ||= text(at(statement, 'Acct', 'Ccy')) || undefined
    for (const entry of children(statement, 'Ntry')) {
      // The status is the element's text up to version 2, its Cd from version 9.
      const status = text(at(entry, 'Sts', 'Cd')) || text(at(entry, 'Sts'))
      if (status && status !== 'BOOK') { pending++; continue }
      const day = (text(at(entry, 'BookgDt', 'Dt')) || text(at(entry, 'BookgDt', 'DtTm')) || text(at(entry, 'ValDt', 'Dt'))).slice(0, 10)
      if (!/^\d{4}-\d{2}-\d{2}$/.test(day)) continue
      const debit = text(at(entry, 'CdtDbtInd')) === 'DBIT'
      currency ||= at(entry, 'Amt')?.getAttribute('Ccy') ?? undefined
      const details = children(at(entry, 'NtryDtls'), 'TxDtls')
      // A batch whose transactions each tell their amount is read transaction by transaction.
      const own = details.length > 1 && details.every(detail => text(at(detail, 'Amt')) || text(at(detail, 'AmtDtls', 'TxAmt', 'Amt')))
      for (const detail of own ? details : [details[0]]) {
        const amount = Number(own ? text(at(detail, 'Amt')) || text(at(detail, 'AmtDtls', 'TxAmt', 'Amt')) : text(at(entry, 'Amt')))
        if (!Number.isFinite(amount) || amount === 0) continue
        const parties = at(detail, 'RltdPties')
        const counterparty = debit
          ? partyName(at(parties, 'Cdtr')) || partyName(at(parties, 'UltmtCdtr'))
          : partyName(at(parties, 'Dbtr')) || partyName(at(parties, 'UltmtDbtr'))
        const purpose = children(at(detail, 'RmtInf'), 'Ustrd').map(text).join(' ').trim() || text(at(entry, 'AddtlNtryInf'))
        const bankRef = text(at(entry, 'AcctSvcrRef')) || text(at(entry, 'NtryRef'))
        read.push({
          day,
          amount: debit ? -amount : amount,
          counterparty,
          purpose,
          payment: paymentOf(entry, purpose),
          words: text(at(entry, 'AddtlNtryInf')),
          // Several transactions of one booking share its reference: their own end-to-end id tells them apart.
          ...(bankRef ? { bankRef: own ? `${bankRef}/${text(at(detail, 'Refs', 'EndToEndId'))}` : bankRef } : {}),
        })
      }
    }
  }
  return toStatement('camt', 'ACCOUNT', account, read, pending, currency)
}
