import { computed, ref, shallowRef } from 'vue'
import { useAuth } from './useAuth'
import type { Category, Entry, MoneyKind, MoneySettings, Payee } from '../lib/money'

/** What the entry dialog starts from: an entry to change, or what a new one begins with. */
export type EntryDraft = { entry?: Entry; kind?: MoneyKind; day?: string; amount?: number; payeeId?: string; payeeName?: string; categoryId?: string; visitId?: string }

const settings = ref<MoneySettings>({ currency: 'EUR' })
const categories = ref<Category[]>([])
const payees = ref<Payee[]>([])
/** Whose money is held, so another account signing in on this device never sees it. */
let loadedFor: string | undefined
let loading: Promise<void> | undefined
/** Counts every change of entries, categories or payees: pages watch it to load anew. */
const version = ref(0)
const draft = shallowRef<EntryDraft>()

/**
 * The account's money settings, categories and payees, held once for all pages, and the dialog that
 * logs an entry, which any page opens. [changed] tells every page that something changed.
 */
export function useMoney() {
  const { apiFetch, currentUser } = useAuth()

  async function fetchAll() {
    const user = currentUser.value
    const [loadedSettings, loadedCategories, loadedPayees] = await Promise.all([
      apiFetch<MoneySettings>('/api/money/settings'),
      apiFetch<Category[]>('/api/money/categories'),
      apiFetch<Payee[]>('/api/money/payees'),
    ])
    if (user !== currentUser.value) return
    settings.value = loadedSettings
    categories.value = loadedCategories
    payees.value = loadedPayees
    loadedFor = user
  }

  /** Loads what is held unless it is there for this account already, or [force]d. */
  function load(force = false): Promise<void> {
    if (!force && loadedFor === currentUser.value) return Promise.resolve()
    if (loadedFor !== currentUser.value) {
      categories.value = []
      payees.value = []
    }
    loading ??= fetchAll().finally(() => { loading = undefined })
    return loading
  }

  /** After a change: loads what is held anew and tells the pages. */
  async function changed() {
    version.value++
    await load(true).catch(() => undefined)
  }

  const categoryById = computed(() => new Map(categories.value.map(category => [category.id, category])))
  const expenseCategories = computed(() => categories.value.filter(category => category.kind === 'EXPENSE'))
  const incomeCategories = computed(() => categories.value.filter(category => category.kind === 'INCOME'))

  return {
    settings,
    categories,
    payees,
    categoryById,
    expenseCategories,
    incomeCategories,
    version,
    load,
    changed,
    /** The entry dialog's start, while it is open. */
    draft,
    openEntry: (start: EntryDraft = {}) => { draft.value = start },
    closeEntry: () => { draft.value = undefined },
  }
}
