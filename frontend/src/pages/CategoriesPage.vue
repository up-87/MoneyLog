<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useAuth } from '../composables/useAuth'
import { useMoney } from '../composables/useMoney'
import { useNotice } from '../composables/useNotice'
import { formatDate, todayIso } from '../lib/dateFormat'
import {
  amountText, categoryColors, downloadEntriesCsv, categoryName, chartColor, CURRENCIES, formatMoney, parseAmount, payments,
  type Category, type Entry, type MoneyKind, type Payment, type Recurrence,
} from '../lib/money'
import { vTooltip } from '../directives/tooltip'
import CategoryForm, { type CategoryDraft } from '../components/money/CategoryForm.vue'
import ManageTabs from '../components/money/ManageTabs.vue'
import ConfirmDialog from '../components/common/ConfirmDialog.vue'
import { Button } from '../components/ui/button'
import { Input } from '../components/ui/input'
import { FormMessage } from '../components/ui/form-message'
import PencilIcon from '../components/ui/icons/PencilIcon.vue'
import TrashIcon from '../components/ui/icons/TrashIcon.vue'

/**
 * How the account keeps its money: its currency and what it has a month, its categories of spending
 * and of income with their colours and budgets, and the entries that come again by themselves.
 */
const { t, locale } = useI18n()
const { apiFetch } = useAuth()
const { notify } = useNotice()
const { settings, categories, load, changed } = useMoney()

// --- Settings ---------------------------------------------------------------------------------------

const settingsForm = reactive({ currency: settings.value.currency, budget: '', payment: '' as Payment | '', alerts: true })
const settingsError = ref('')
watch(settings, value => {
  settingsForm.currency = value.currency
  settingsForm.budget = amountText(value.monthlyBudget, value.currency, locale.value)
  settingsForm.payment = value.defaultPayment ?? ''
  settingsForm.alerts = value.budgetAlerts ?? true
}, { immediate: true })

async function saveSettings() {
  settingsError.value = ''
  const budget = settingsForm.budget.trim() ? parseAmount(settingsForm.budget, settingsForm.currency) : null
  if (budget === null && settingsForm.budget.trim()) {
    settingsError.value = t('money.entry.amountInvalid')
    return
  }
  try {
    await apiFetch('/api/money/settings', {
      method: 'PUT',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ currency: settingsForm.currency, monthlyBudget: budget, defaultPayment: settingsForm.payment || null, budgetAlerts: settingsForm.alerts }),
    })
    notify(t('money.settingsSaved'))
    await changed()
  } catch (caught) {
    settingsError.value = caught instanceof Error ? caught.message : t('requestFailed')
  }
}

/** Every entry the account has, as CSV: what the timeline downloads, for all time. */
const exporting = ref(false)
async function downloadAll() {
  exporting.value = true
  settingsError.value = ''
  try {
    downloadEntriesCsv(await apiFetch<Entry[]>('/api/money/entries'), categories.value, t, `moneylog-${todayIso()}.csv`)
  } catch (caught) {
    settingsError.value = caught instanceof Error ? caught.message : t('requestFailed')
  } finally {
    exporting.value = false
  }
}

// --- Categories -------------------------------------------------------------------------------------

const editing = ref<CategoryDraft>()
const error = ref('')
const deleting = ref<Category>()
const busy = ref(false)

function startNew(kind: MoneyKind) {
  // A new category takes the first colour none of its kind has yet.
  const used = new Set(categories.value.filter(category => category.kind === kind).map(category => category.color))
  editing.value = { kind, name: '', color: categoryColors.find(color => color !== 'gray' && !used.has(color)) ?? 'gray', budget: '' }
  error.value = ''
}

function startEdit(category: Category) {
  editing.value = {
    id: category.id,
    kind: category.kind,
    name: category.name ?? '',
    color: category.color,
    budget: amountText(category.monthlyBudget, settings.value.currency, locale.value),
    preset: category.preset,
  }
  error.value = ''
}

async function saveCategory() {
  if (!editing.value) return
  error.value = ''
  const budget = editing.value.budget.trim() ? parseAmount(editing.value.budget, settings.value.currency) : null
  if (budget === null && editing.value.budget.trim()) {
    error.value = t('money.entry.amountInvalid')
    return
  }
  busy.value = true
  try {
    await apiFetch(editing.value.id ? `/api/money/categories/${editing.value.id}` : '/api/money/categories', {
      method: editing.value.id ? 'PUT' : 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ kind: editing.value.kind, name: editing.value.name, color: editing.value.color, monthlyBudget: budget }),
    })
    notify(t('money.categorySaved'))
    editing.value = undefined
    await changed()
  } catch (caught) {
    error.value = caught instanceof Error ? caught.message : t('requestFailed')
  } finally {
    busy.value = false
  }
}

async function deleteCategory() {
  if (!deleting.value) return
  busy.value = true
  try {
    await apiFetch(`/api/money/categories/${deleting.value.id}`, { method: 'DELETE' })
    notify(t('money.categoryDeleted'))
    deleting.value = undefined
    await changed()
  } catch (caught) {
    error.value = caught instanceof Error ? caught.message : t('requestFailed')
  } finally {
    busy.value = false
  }
}

/** Moves a category up or down among those of its kind. */
async function move(category: Category, by: number) {
  const list = categories.value.filter(other => other.kind === category.kind)
  const index = list.indexOf(category)
  const target = index + by
  if (target < 0 || target >= list.length) return
  const ids = list.map(other => other.id)
  ids.splice(index, 1)
  ids.splice(target, 0, category.id)
  try {
    await apiFetch('/api/money/categories/order', { method: 'PUT', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ ids }) })
    await changed()
  } catch (caught) {
    error.value = caught instanceof Error ? caught.message : t('requestFailed')
  }
}

const groups = computed(() => (['EXPENSE', 'INCOME'] as const).map(kind => ({ kind, categories: categories.value.filter(category => category.kind === kind) })))

// --- Recurring entries ------------------------------------------------------------------------------

const recurrences = ref<Recurrence[]>([])
const stopping = ref<Recurrence>()

async function loadRecurrences() {
  try {
    recurrences.value = await apiFetch<Recurrence[]>('/api/money/recurrences')
  } catch {
    recurrences.value = []
  }
}

async function stopRecurrence() {
  if (!stopping.value) return
  busy.value = true
  try {
    await apiFetch(`/api/money/recurrences/${stopping.value.id}`, { method: 'DELETE' })
    notify(t('money.recurrenceStopped'))
    stopping.value = undefined
    await loadRecurrences()
    await changed()
  } catch (caught) {
    error.value = caught instanceof Error ? caught.message : t('requestFailed')
  } finally {
    busy.value = false
  }
}

void load(true).catch(() => undefined)
void loadRecurrences()

const field = 'grid gap-1.5 text-sm font-bold'
const iconButton = 'grid size-8 place-items-center text-muted-foreground transition hover:bg-foreground hover:text-background [&_svg]:size-4 disabled:invisible'
const money = (amount: number) => formatMoney(amount, settings.value.currency, locale.value)
</script>

<template>
  <main class="mx-auto max-w-4xl px-4 py-10 sm:px-6" data-categories-page>
    <ManageTabs current="categories" />
    <p class="mb-2 text-xs font-black tracking-[.16em] text-primary uppercase">{{ t('money.manage') }}</p>
    <h1 class="m-0 text-4xl font-black tracking-tight">{{ t('money.categories') }}</h1>
    <p class="mt-2 mb-0 max-w-prose text-muted-foreground">{{ t('money.categoriesHint') }}</p>

    <section id="settings" class="mt-8 scroll-mt-header rounded-3xl border bg-card p-5 shadow-sm sm:p-6" data-money-settings>
      <h2 class="mt-0 mb-1 text-xl font-black">{{ t('money.settings') }}</h2>
      <p class="mt-0 mb-4 text-sm text-muted-foreground">{{ t('money.settingsHint') }}</p>
      <form class="grid gap-4 sm:grid-cols-[10rem_1fr_1fr_auto] sm:items-end" @submit.prevent="saveSettings">
        <label :class="field">{{ t('money.currency') }}
          <select v-model="settingsForm.currency" class="h-10 rounded-md border border-input bg-background px-3 text-sm font-normal" data-field="currency">
            <option v-for="currency in CURRENCIES" :key="currency" :value="currency">{{ currency }}</option>
          </select>
        </label>
        <label :class="field">{{ t('money.monthlyBudget') }}
          <Input v-model="settingsForm.budget" inputmode="decimal" :placeholder="t('money.noLimit')" class="font-normal" data-field="monthlyBudget" />
        </label>
        <label :class="field">{{ t('money.defaultPayment') }}
          <select v-model="settingsForm.payment" class="h-10 rounded-md border border-input bg-background px-3 text-sm font-normal" data-field="defaultPayment">
            <option value="">{{ t('money.entry.paymentNone') }}</option>
            <option v-for="payment in payments" :key="payment" :value="payment">{{ t(`money.payment.${payment}`) }}</option>
          </select>
        </label>
        <Button type="submit" data-save-settings>{{ t('save') }}</Button>
        <label class="flex items-center gap-2 text-sm font-bold sm:col-span-4">
          <input v-model="settingsForm.alerts" type="checkbox" class="size-4 accent-(--primary)" data-field="budgetAlerts" />
          {{ t('money.budgetAlerts') }}
        </label>
      </form>
      <FormMessage class="mt-3" :error="settingsError" />
      <div class="mt-4 flex flex-wrap items-center justify-between gap-3 border-t pt-4 text-sm text-muted-foreground">
        <span>{{ t('money.exportHint') }}</span>
        <Button type="button" variant="outline" :disabled="exporting" data-download-all @click="downloadAll">{{ t('money.exportAll') }}</Button>
      </div>
    </section>

    <FormMessage class="mt-6" :error="!editing ? error : ''" />

    <section v-for="group in groups" :key="group.kind" class="mt-8" :data-category-group="group.kind">
      <div class="flex items-baseline justify-between gap-3 border-b pb-2">
        <h2 class="m-0 text-xl font-black">{{ t(`money.categoryGroup.${group.kind}`) }}</h2>
        <Button variant="ghost" size="sm" :data-new-category="group.kind" @click="startNew(group.kind)">+ {{ t('money.newCategory') }}</Button>
      </div>
      <ul class="m-0 mt-2 grid list-none gap-1 p-0">
        <li v-for="(category, index) in group.categories" :key="category.id" :data-category-row="category.id">
          <div class="flex items-center gap-3 px-2 py-2 hover:bg-muted/60">
            <span class="size-4 shrink-0 rounded-[2px]" :style="{ background: chartColor(category.color) }" aria-hidden="true" />
            <span class="min-w-0 flex-1">
              <strong class="block truncate">{{ categoryName(category, t) }}</strong>
              <span class="block text-sm text-muted-foreground">
                {{ t('money.entriesCount', { count: category.entries }, category.entries) }}<template v-if="category.monthlyBudget"> · {{ t('money.budgetPerMonth', { amount: money(category.monthlyBudget) }) }}</template>
              </span>
            </span>
            <button type="button" :class="iconButton" :disabled="index === 0" :aria-label="t('money.moveUp')" v-tooltip="t('money.moveUp')" @click="move(category, -1)">↑</button>
            <button type="button" :class="iconButton" :disabled="index === group.categories.length - 1" :aria-label="t('money.moveDown')" v-tooltip="t('money.moveDown')" @click="move(category, 1)">↓</button>
            <button type="button" :class="iconButton" :aria-label="t('money.editCategory')" v-tooltip="t('money.editCategory')" data-edit-category @click="startEdit(category)"><PencilIcon /></button>
            <button type="button" :class="iconButton" :aria-label="t('money.deleteCategory')" v-tooltip="t('money.deleteCategory')" data-delete-category @click="deleting = category"><TrashIcon /></button>
          </div>
          <!-- The category being changed opens beneath it. -->
          <CategoryForm v-if="editing?.id === category.id" v-model="editing" class="mb-3" :busy="busy" :error="error" @save="saveCategory" @cancel="editing = undefined" />
        </li>
      </ul>
      <CategoryForm v-if="editing && !editing.id && editing.kind === group.kind" v-model="editing" class="mt-2" :busy="busy" :error="error" @save="saveCategory" @cancel="editing = undefined" />
    </section>

    <section class="mt-10" data-recurrences>
      <h2 class="m-0 border-b pb-2 text-xl font-black">{{ t('money.recurrences') }}</h2>
      <p v-if="!recurrences.length" class="mt-3 text-sm text-muted-foreground">{{ t('money.noRecurrences') }}</p>
      <ul v-else class="m-0 mt-2 grid list-none gap-1 p-0">
        <li v-for="recurrence in recurrences" :key="recurrence.id" class="flex items-center gap-3 px-2 py-2" :data-recurrence="recurrence.id">
          <span class="min-w-0 flex-1">
            <strong class="block truncate">{{ recurrence.payee?.name ?? categoryName(categories.find(category => category.id === recurrence.categoryId), t) }}</strong>
            <span class="block text-sm text-muted-foreground">
              {{ t(`money.repeat.${recurrence.interval}`) }} ·
              {{ recurrence.nextDay ? t('money.nextOn', { day: formatDate(recurrence.nextDay, 'DAY', locale) }) : t('money.ended') }}<template v-if="recurrence.endsOn && recurrence.nextDay"> · {{ t('money.until', { day: formatDate(recurrence.endsOn, 'DAY', locale) }) }}</template>
            </span>
          </span>
          <span class="shrink-0 font-bold tabular-nums" :class="recurrence.kind === 'INCOME' ? 'text-primary' : ''">{{ recurrence.kind === 'INCOME' ? '+' : '−' }} {{ money(recurrence.amount) }}</span>
          <button type="button" :class="iconButton" :aria-label="t('money.stopRecurrence')" v-tooltip="t('money.stopRecurrence')" data-stop-recurrence @click="stopping = recurrence"><TrashIcon /></button>
        </li>
      </ul>
    </section>
  </main>
  <ConfirmDialog
    v-if="deleting"
    :title="t('money.deleteCategoryTitle', { name: categoryName(deleting, t) })"
    :description="t('money.deleteCategoryDescription', { count: deleting.entries }, deleting.entries)"
    :confirm-label="t('money.deleteCategory')"
    :cancel-label="t('cancel')"
    :busy="busy"
    :error="error"
    @confirm="deleteCategory"
    @cancel="deleting = undefined"
  />
  <ConfirmDialog
    v-if="stopping"
    :title="t('money.stopRecurrenceTitle')"
    :description="t('money.stopRecurrenceDescription')"
    :confirm-label="t('money.stopRecurrence')"
    :cancel-label="t('cancel')"
    :busy="busy"
    :error="error"
    @confirm="stopRecurrence"
    @cancel="stopping = undefined"
  />
</template>
