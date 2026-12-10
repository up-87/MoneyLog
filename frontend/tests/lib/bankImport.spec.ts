import { bankAmount, bankDay, csvRows, decodeStatement, parseDkb, suggestPayee } from '@/lib/bankImport'
import type { Payee } from '@/lib/money'

const giro = [
  '"Girokonto";"DE00120300000000000001"',
  '""',
  '"Kontostand vom 30.11.2026:";"2.345,67 €"',
  '""',
  '"Buchungsdatum";"Wertstellung";"Status";"Zahlungspflichtige*r";"Zahlungsempfänger*in";"Verwendungszweck";"Umsatztyp";"IBAN";"Betrag (€)";"Gläubiger-ID";"Mandatsreferenz";"Kundenreferenz"',
  '"28.11.26";"28.11.26";"Vorgemerkt";"Jane Doe";"BAKERY/BERLIN//DE";"2026-11-27 Debitk.12 VISA Debit";"Ausgang";"DE00120300000000000001";"-3,10 €";"";"";""',
  '"27.11.26";"27.11.26";"Gebucht";"Jane Doe";"REWE Markt GmbH/Berlin//DE";"2026-11-25 Debitk.12 VISA Debit";"Ausgang";"DE00120300000000000001";"-42,17 €";"";"";""',
  '"27.11.26";"27.11.26";"Gebucht";"Jane Doe";"REWE Markt GmbH/Berlin//DE";"2026-11-25 Debitk.12 VISA Debit";"Ausgang";"DE00120300000000000001";"-42,17 €";"";"";""',
  '"26.11.26";"26.11.26";"Gebucht";"Employer AG";"Jane Doe";"Gehalt November; danke";"Eingang";"DE00500000000000000002";"3.100,00 €";"";"";""',
  '"25.11.26";"25.11.26";"Gebucht";"Jane Doe";"Stadtwerke";"Abschlag Strom";"Lastschrift";"DE00500000000000000003";"-80,00 €";"DE00ZZZ";"M-1";""',
  '"24.11.26";"24.11.26";"Gebucht";"Jane Doe";"DKB";"Ausgleich Kreditkarte";"Ausgang";"DE00120300000000000001";"-120,00 €";"";"";""',
  '"23.11.26";"23.11.26";"Gebucht";"Jane Doe";"Broker Bank";"Sparplan ETF World";"Ausgang";"DE00700000000000000004";"-250,00 €";"";"";""',
  '',
].join('\n')

const oldGiro = [
  '"Kontonummer:";"DE00120300000000000001 / Girokonto";',
  '',
  '"Von:";"01.10.2018";',
  '"Bis:";"31.10.2018";',
  '',
  '"Buchungstag";"Wertstellung";"Buchungstext";"Auftraggeber / Begünstigter";"Verwendungszweck";"Kontonummer";"BLZ";"Betrag (EUR)";"Gläubiger-ID";"Mandatsreferenz";"Kundenreferenz";',
  '"19.10.2018";"19.10.2018";"Lastschrift";"PayPal Europe S.a.r.l. et Cie S.C.A";"1234 . Ihr Einkauf bei Bookshop, Artikel 5";"DE001";"XYZ";"-1.016,78";"";"";"";',
].join('\r\n')

const card = [
  '"Karte";"Visa 1234 •••• •••• 9876"',
  '""',
  '"Saldo vom 30.11.2026:";"-12 EUR"',
  '""',
  '"Belegdatum";"Wertstellung";"Status";"Beschreibung";"Umsatztyp";"Betrag";"Fremdwährungsbetrag"',
  '"20.11.26";"22.11.26";"Gebucht";"Café Central";"Im Geschäft";"-12,40 €";""',
].join('\n')

describe('bank statements', () => {
  it('reads amounts, days and quoted fields as the bank writes them', () => {
    expect(bankAmount('-1.234,56 €')).toBe(-1234.56)
    expect(bankAmount('2,49')).toBe(2.49)
    expect(bankDay('25.08.23')).toBe('2023-08-25')
    expect(bankDay('19.10.2018')).toBe('2018-10-19')
    expect(bankDay('2018-10-19')).toBeUndefined()
    expect(csvRows('"a;b";"say ""hi""";\n"x\ny";z')).toEqual([['a;b', 'say "hi"', ''], ['x\ny', 'z']])
    expect(csvRows('a,"b,c"\n1,2', ',')).toEqual([['a', 'b,c'], ['1', '2']])
  })

  it('decodes the old portal\'s Latin-1 as well as UTF-8', () => {
    expect(decodeStatement(new Uint8Array([0x42, 0x65, 0x67, 0xfc, 0x6e]).buffer)).toBe('Begün')
    expect(decodeStatement(new TextEncoder().encode('﻿Begün').buffer as ArrayBuffer)).toBe('Begün')
  })

  it('reads a Girokonto file of the current online banking', async () => {
    const statement = (await parseDkb(giro))!
    expect(statement.kind).toBe('ACCOUNT')
    expect(statement.account).toBe('DE00120300000000000001')
    expect(statement.pending).toBe(1)
    expect(statement.rows).toHaveLength(6)
    const [rewe, again, salary, power, settle, plan] = statement.rows
    // A card payment counts on the day of the purchase, and its purpose no longer repeats it.
    expect(rewe).toMatchObject({ day: '2026-11-25', amount: -42.17, counterparty: 'REWE Markt GmbH/Berlin//DE', purpose: '', payment: 'CARD', saving: false, transfer: false })
    // Two alike rows are two entries, each with a fingerprint of its own.
    expect(again!.ref).not.toBe(rewe!.ref)
    expect(rewe!.ref).toMatch(/^[0-9a-f]{64}$/)
    expect(salary).toMatchObject({ day: '2026-11-26', amount: 3100, counterparty: 'Employer AG', purpose: 'Gehalt November; danke', payment: 'TRANSFER' })
    expect(power).toMatchObject({ counterparty: 'Stadtwerke', payment: 'DIRECT_DEBIT' })
    expect(settle).toMatchObject({ transfer: true, saving: false })
    // A savings plan is money put aside, not spent and not left out.
    expect(plan).toMatchObject({ amount: -250, saving: true, transfer: false })
    // The same file read again gives the same fingerprints.
    expect((await parseDkb(giro))!.rows.map(row => row.ref)).toEqual(statement.rows.map(row => row.ref))
  })

  it('reads the old portal\'s Girokonto and the card', async () => {
    const old = (await parseDkb(oldGiro))!
    expect(old.rows).toEqual([expect.objectContaining({ day: '2018-10-19', amount: -1016.78, counterparty: 'PayPal Europe S.a.r.l. et Cie S.C.A', payment: 'DIRECT_DEBIT' })])
    const visa = (await parseDkb(card))!
    expect(visa.kind).toBe('CARD')
    expect(visa.rows).toEqual([expect.objectContaining({ day: '2026-11-20', amount: -12.4, counterparty: 'Café Central', payment: 'CARD' })])
  })

  it('turns away a file that is no DKB statement', async () => {
    expect(await parseDkb('Date,Amount\n2026-01-01,5')).toBeUndefined()
  })

  it('finds the payee among the account\'s, else names it from the bank\'s words', () => {
    const payees = [
      { id: 'p1', name: 'Rewe', kind: 'STORE', entries: 3, spent: 50 },
      { id: 'p2', name: 'Re', kind: 'OTHER', entries: 1, spent: 1 },
    ] as Payee[]
    expect(suggestPayee({ counterparty: 'REWE Markt GmbH/Berlin//DE', purpose: '' }, payees)).toEqual({ payee: payees[0], name: 'Rewe', kind: 'STORE' })
    expect(suggestPayee({ counterparty: 'BAKERY/BERLIN//DE', purpose: '' }, payees)).toEqual({ name: 'BAKERY', kind: 'STORE' })
    expect(suggestPayee({ counterparty: 'PayPal Europe S.a.r.l. et Cie S.C.A', purpose: '1234 . Ihr Einkauf bei Bookshop, Artikel 5' }, payees)).toEqual({ name: 'Bookshop', kind: 'ONLINE' })
    // "Rewe" inside another word is not Rewe.
    expect(suggestPayee({ counterparty: 'Brewery', purpose: '' }, payees).payee).toBeUndefined()
  })
})
