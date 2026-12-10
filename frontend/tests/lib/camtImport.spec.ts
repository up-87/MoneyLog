import { isCamt, parseCamt } from '@/lib/camtImport'

const camt = `<?xml version="1.0" encoding="UTF-8"?>
<Document xmlns="urn:iso:std:iso:20022:tech:xsd:camt.053.001.08">
  <BkToCstmrStmt>
    <GrpHdr><MsgId>1</MsgId></GrpHdr>
    <Stmt>
      <Acct><Id><IBAN>DE00500000000000000001</IBAN></Id><Ccy>EUR</Ccy></Acct>
      <Ntry>
        <Amt Ccy="EUR">42.17</Amt><CdtDbtInd>DBIT</CdtDbtInd><Sts><Cd>BOOK</Cd></Sts>
        <BookgDt><Dt>2026-11-27</Dt></BookgDt><ValDt><Dt>2026-11-27</Dt></ValDt>
        <AcctSvcrRef>REF-1</AcctSvcrRef>
        <BkTxCd><Domn><Cd>PMNT</Cd><Fmly><Cd>CCRD</Cd><SubFmlyCd>POSD</SubFmlyCd></Fmly></Domn></BkTxCd>
        <NtryDtls><TxDtls>
          <RltdPties><Cdtr><Pty><Nm>REWE Markt GmbH</Nm></Pty></Cdtr></RltdPties>
          <RmtInf><Ustrd>Einkauf Berlin</Ustrd></RmtInf>
        </TxDtls></NtryDtls>
      </Ntry>
      <Ntry>
        <Amt Ccy="EUR">3100.00</Amt><CdtDbtInd>CRDT</CdtDbtInd><Sts>BOOK</Sts>
        <BookgDt><DtTm>2026-11-26T08:00:00</DtTm></BookgDt>
        <AcctSvcrRef>REF-2</AcctSvcrRef>
        <NtryDtls><TxDtls>
          <RltdPties><Dbtr><Nm>Employer AG</Nm></Dbtr></RltdPties>
          <RmtInf><Ustrd>Gehalt</Ustrd><Ustrd>November</Ustrd></RmtInf>
        </TxDtls></NtryDtls>
      </Ntry>
      <Ntry>
        <Amt Ccy="EUR">90.00</Amt><CdtDbtInd>DBIT</CdtDbtInd><Sts><Cd>BOOK</Cd></Sts>
        <BookgDt><Dt>2026-11-25</Dt></BookgDt>
        <AcctSvcrRef>REF-3</AcctSvcrRef>
        <BkTxCd><Domn><Cd>PMNT</Cd><Fmly><Cd>RDDT</Cd></Fmly></Domn></BkTxCd>
        <NtryDtls>
          <TxDtls><Refs><EndToEndId>A</EndToEndId></Refs><Amt Ccy="EUR">60.00</Amt><RltdPties><Cdtr><Nm>Stadtwerke</Nm></Cdtr></RltdPties></TxDtls>
          <TxDtls><Refs><EndToEndId>B</EndToEndId></Refs><Amt Ccy="EUR">30.00</Amt><RltdPties><Cdtr><Nm>Broker Bank</Nm></Cdtr></RltdPties><RmtInf><Ustrd>Sparplan</Ustrd></RmtInf></TxDtls>
        </NtryDtls>
      </Ntry>
      <Ntry>
        <Amt Ccy="EUR">5.00</Amt><CdtDbtInd>DBIT</CdtDbtInd><Sts><Cd>PDNG</Cd></Sts>
        <BookgDt><Dt>2026-11-28</Dt></BookgDt>
      </Ntry>
    </Stmt>
  </BkToCstmrStmt>
</Document>`

describe('CAMT.053 statements', () => {
  it('knows a CAMT.053 file from another XML', () => {
    expect(isCamt(camt)).toBe(true)
    expect(isCamt('<?xml version="1.0"?><Document><CstmrCdtTrfInitn/></Document>')).toBe(false)
    expect(isCamt('Buchungstag;Betrag')).toBe(false)
  })

  it('reads the booked entries, a batch transaction by transaction', async () => {
    const statement = (await parseCamt(camt))!
    expect(statement).toMatchObject({ kind: 'ACCOUNT', account: 'DE00500000000000000001', currency: 'EUR', pending: 1 })
    expect(statement.rows.map(({ ref: _ref, ...row }) => row)).toEqual([
      { day: '2026-11-27', amount: -42.17, counterparty: 'REWE Markt GmbH', purpose: 'Einkauf Berlin', payment: 'CARD', saving: false, transfer: false },
      { day: '2026-11-26', amount: 3100, counterparty: 'Employer AG', purpose: 'Gehalt November', payment: 'TRANSFER', saving: false, transfer: false },
      { day: '2026-11-25', amount: -60, counterparty: 'Stadtwerke', purpose: '', payment: 'DIRECT_DEBIT', saving: false, transfer: false },
      { day: '2026-11-25', amount: -30, counterparty: 'Broker Bank', purpose: 'Sparplan', payment: 'DIRECT_DEBIT', saving: true, transfer: false },
    ])
    // The bank's references make the fingerprints, each its own.
    expect(new Set(statement.rows.map(row => row.ref)).size).toBe(4)
  })
})
