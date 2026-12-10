import { flushPromises, mount } from '@vue/test-utils'
import { i18n, loadTexts } from '@/i18n'
import ImportPage from '@/pages/ImportPage.vue'

const statement = [
  '"Girokonto";"DE00120300000000000001"',
  '""',
  '"Buchungsdatum";"Wertstellung";"Status";"Zahlungspflichtige*r";"Zahlungsempfänger*in";"Verwendungszweck";"Umsatztyp";"IBAN";"Betrag (€)";"Gläubiger-ID";"Mandatsreferenz";"Kundenreferenz"',
  '"27.11.26";"27.11.26";"Gebucht";"Jane Doe";"REWE Markt GmbH/Berlin//DE";"2026-11-25 Debitk.12 VISA Debit";"Ausgang";"DE001";"-42,17 €";"";"";""',
  '"26.11.26";"26.11.26";"Gebucht";"Employer AG";"Jane Doe";"Gehalt";"Eingang";"DE002";"3.100,00 €";"";"";""',
  '"24.11.26";"24.11.26";"Gebucht";"Jane Doe";"DKB";"Ausgleich Kreditkarte";"Ausgang";"DE001";"-120,00 €";"";"";""',
].join('\n')

const categories = [{ id: 'groceries', kind: 'EXPENSE', preset: 'GROCERIES', color: 'blue', entries: 1 }]
const payees = [{ id: 'rewe', name: 'Rewe', kind: 'STORE', categoryId: 'groceries', entries: 1, spent: 10 }]
let known: string[] = []
const apiFetch = vi.fn(async (url: string, init?: RequestInit) => {
  if (url === '/api/money/settings') return { currency: 'EUR' }
  if (url === '/api/money/categories') return categories
  if (url === '/api/money/payees') return payees
  if (url === '/api/money/entries/import/known') {
    // The salary was imported before.
    const refs = JSON.parse(String(init!.body)).refs as string[]
    known = [refs[1]!]
    return { refs: known }
  }
  if (url === '/api/money/entries/import') return { imported: JSON.parse(String(init!.body)).rows.length, known: 0 }
  return []
})
vi.mock('@/composables/useAuth', () => ({ useAuth: () => ({ apiFetch, currentUser: { __v_isRef: true, value: 'alice' } }) }))

describe('ImportPage', () => {
  it('names the columns of another bank\'s CSV, then offers its rows, a savings plan as money put aside', async () => {
    i18n.global.locale.value = 'en'
    localStorage.clear()
    await loadTexts('money')
    const wrapper = mount(ImportPage, { global: { plugins: [i18n] } })
    await flushPromises()
    const input = wrapper.get('[data-import-file]')
    const csv = 'Date;Text;EUR\n27.11.2026;Broker Sparplan;-250,00\n'
    Object.defineProperty(input.element, 'files', { value: [new File([csv], 'other.csv', { type: 'text/csv' })] })
    await input.trigger('change')
    await vi.waitFor(async () => {
      await flushPromises()
      expect(wrapper.find('[data-import-columns]').exists()).toBe(true)
    })
    // "EUR" is not known as an amount: until it is named, the rows cannot be read.
    expect(wrapper.find('[data-columns-missing]').exists()).toBe(true)
    await wrapper.get('[data-column="amount"]').setValue('2')
    await wrapper.get('[data-read-columns]').trigger('click')
    await vi.waitFor(async () => {
      await flushPromises()
      expect(wrapper.find('[data-import-row]').exists()).toBe(true)
    })
    const row = wrapper.get('[data-import-row]')
    expect((row.get('[data-import-kind]').element as HTMLSelectElement).value).toBe('SAVING')
    expect(row.find('[data-import-category]').exists()).toBe(false)
  })

  it('offers the new rows of a DKB file, with the payee and category they likely are, and imports those chosen', async () => {
    i18n.global.locale.value = 'en'
    await loadTexts('money')
    const wrapper = mount(ImportPage, { global: { plugins: [i18n] } })
    await flushPromises()

    const input = wrapper.get('[data-import-file]')
    const file = new File([statement], 'umsaetze.csv', { type: 'text/csv' })
    Object.defineProperty(input.element, 'files', { value: [file] })
    await input.trigger('change')
    // Reading the file and fingerprinting its rows take a few turns.
    await vi.waitFor(async () => {
      await flushPromises()
      expect(wrapper.find('[data-import-summary]').exists()).toBe(true)
    })

    expect(wrapper.get('[data-import-summary]').text()).toBe('3 rows, 2 new')
    const rows = wrapper.findAll('[data-import-row]')
    expect(rows).toHaveLength(2)
    // The card payment is at Rewe, among groceries; the card's settlement is a transfer, not chosen.
    expect((rows[0]!.get('[data-import-payee]').element as HTMLInputElement).value).toBe('Rewe')
    expect((rows[0]!.get('[data-import-category]').element as HTMLSelectElement).value).toBe('groceries')
    expect((rows[0]!.get('[data-import-kind]').element as HTMLSelectElement).value).toBe('EXPENSE')
    expect((rows[1]!.get('[data-import-select]').element as HTMLInputElement).checked).toBe(false)
    expect(wrapper.get('[data-import-submit]').text()).toBe('Import one entry')

    await wrapper.get('[data-import-submit]').trigger('click')
    await flushPromises()
    const sent = JSON.parse(String(apiFetch.mock.calls.find(([url]) => url === '/api/money/entries/import')![1]!.body))
    expect(sent.rows).toEqual([expect.objectContaining({
      entry: { kind: 'EXPENSE', day: '2026-11-25', amount: 42.17, payeeName: 'Rewe', payeeKind: 'STORE', categoryId: 'groceries', payment: 'CARD', note: null },
    })])
    expect(wrapper.findAll('[data-import-row]')).toHaveLength(1)
  })
})
