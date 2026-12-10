import { useI18n } from 'vue-i18n'
import { useAuth } from './useAuth'
import { useMoney } from './useMoney'
import { buzz, useUndo } from './useUndo'
import { todayIso } from '../lib/dateFormat'
import { formatMoney, outgoing, type Entry, type MoneyKind, type Payment } from '../lib/money'

/** What logging needs of an entry. */
export interface NewEntry {
  kind: MoneyKind
  day: string
  amount: number
  payeeId?: string | null
  payeeName?: string
  categoryId?: string | null
  payment?: Payment | null
  note?: string | null
}

/**
 * Logging and deleting in one tap, each with a way back: a logged entry is removed again by the bar
 * at the bottom, a deleted one waits a few seconds before it goes.
 */
export function useEntryActions() {
  const { t, locale } = useI18n()
  const { apiFetch } = useAuth()
  const { settings, changed } = useMoney()
  const { offer, deleteLater } = useUndo()

  const json = (body: unknown) => ({ method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body) })

  /** Logs [entry] and offers to take it back; [what] names it in the bar. */
  async function log(entry: NewEntry, what?: string) {
    const created = await apiFetch<Entry>('/api/money/entries', json({
      ...entry,
      payeeId: entry.payeeId ?? undefined,
      categoryId: entry.categoryId ?? undefined,
      payment: entry.payment ?? undefined,
      note: entry.note ?? undefined,
    }))
    buzz()
    const amount = formatMoney(entry.amount, settings.value.currency, locale.value)
    offer(
      t(outgoing(entry.kind) ? 'money.loggedWhat' : 'money.receivedWhat', { what: what ?? created.payee?.name ?? '', amount }).trim(),
      async () => {
        await apiFetch(`/api/money/entries/${created.id}`, { method: 'DELETE' }).catch(() => undefined)
        await changed()
      },
    )
    await changed()
    return created
  }

  /** Logs [entry] once more, for today. */
  function logAgain(entry: Entry) {
    return log({
      kind: entry.kind,
      day: todayIso(),
      amount: entry.amount,
      payeeId: entry.payee?.id,
      categoryId: entry.categoryId,
      payment: entry.payment,
      note: entry.note,
    }, entry.payee?.name)
  }

  /** Deletes [entry] once the bar's few seconds have passed without it being taken back. */
  function remove(entry: Entry) {
    buzz()
    deleteLater(entry.id, t('money.entry.deleted'), async () => {
      await apiFetch(`/api/money/entries/${entry.id}`, { method: 'DELETE' }).catch(() => undefined)
      await changed()
    })
  }

  return { log, logAgain, remove }
}
