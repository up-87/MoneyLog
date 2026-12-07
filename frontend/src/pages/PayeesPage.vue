<script setup lang="ts">
import { computed, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { useAuth } from '../composables/useAuth'
import { useMoney } from '../composables/useMoney'
import { useNotice } from '../composables/useNotice'
import { formatDate } from '../lib/dateFormat'
import { categoryName, chartColor, formatMoney, payeeKinds, type Payee, type PayeeKind } from '../lib/money'
import { vTooltip } from '../directives/tooltip'
import ManageTabs from '../components/money/ManageTabs.vue'
import ConfirmDialog from '../components/common/ConfirmDialog.vue'
import { Button } from '../components/ui/button'
import { Input } from '../components/ui/input'
import { FormMessage } from '../components/ui/form-message'
import PencilIcon from '../components/ui/icons/PencilIcon.vue'
import TrashIcon from '../components/ui/icons/TrashIcon.vue'

/**
 * Where the account spends its money and gets it from: stores, restaurants, shops online, services,
 * people. Each with what it is, the category its entries take, and what was spent there; found by
 * name or narrowed to a kind. A payee is mostly added with an entry; here it is renamed, given its
 * kind and category, or deleted.
 */
const { t, locale } = useI18n()
const { apiFetch } = useAuth()
const { notify } = useNotice()
const { payees, categories, categoryById, settings, load, changed, openEntry } = useMoney()

const search = ref('')
const kind = ref<PayeeKind | ''>('')
const sort = ref<'spent' | 'name' | 'recent'>('spent')
const shown = computed(() => {
  const typed = search.value.trim().toLowerCase()
  const found = payees.value.filter(payee => (!kind.value || payee.kind === kind.value) && (!typed || payee.name.toLowerCase().includes(typed)))
  return found.sort((a, b) => sort.value === 'name'
    ? a.name.localeCompare(b.name, locale.value)
    : sort.value === 'recent'
      ? (b.lastDay ?? '').localeCompare(a.lastDay ?? '')
      : b.spent - a.spent)
})

type Draft = { id?: string; name: string; kind: PayeeKind; categoryId: string; note: string }
const editing = ref<Draft>()
const deleting = ref<Payee>()
const error = ref('')
const busy = ref(false)

function startNew() {
  editing.value = { name: '', kind: 'STORE', categoryId: '', note: '' }
  error.value = ''
}

function startEdit(payee: Payee) {
  editing.value = { id: payee.id, name: payee.name, kind: payee.kind, categoryId: payee.categoryId ?? '', note: payee.note ?? '' }
  error.value = ''
}

async function save() {
  if (!editing.value) return
  busy.value = true
  error.value = ''
  try {
    await apiFetch(editing.value.id ? `/api/money/payees/${editing.value.id}` : '/api/money/payees', {
      method: editing.value.id ? 'PUT' : 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ name: editing.value.name, kind: editing.value.kind, categoryId: editing.value.categoryId || null, note: editing.value.note }),
    })
    notify(t('money.payeeSaved'))
    editing.value = undefined
    await changed()
  } catch (caught) {
    error.value = caught instanceof Error ? caught.message : t('requestFailed')
  } finally {
    busy.value = false
  }
}

async function remove() {
  if (!deleting.value) return
  busy.value = true
  try {
    await apiFetch(`/api/money/payees/${deleting.value.id}`, { method: 'DELETE' })
    notify(t('money.payeeDeleted'))
    deleting.value = undefined
    await changed()
  } catch (caught) {
    error.value = caught instanceof Error ? caught.message : t('requestFailed')
  } finally {
    busy.value = false
  }
}

void load(true).catch(() => undefined)

const field = 'grid gap-1.5 text-sm font-bold'
const select = 'h-10 rounded-md border border-input bg-background px-3 text-sm font-normal'
const iconButton = 'grid size-8 place-items-center text-muted-foreground transition hover:bg-foreground hover:text-background [&_svg]:size-4'
const money = (amount: number) => formatMoney(amount, settings.value.currency, locale.value)
</script>

<template>
  <main class="mx-auto max-w-4xl px-4 py-10 sm:px-6" data-payees-page>
    <ManageTabs current="payees" />
    <div class="flex flex-wrap items-end justify-between gap-4">
      <div>
        <p class="mb-2 text-xs font-black tracking-[.16em] text-primary uppercase">{{ t('money.manage') }}</p>
        <h1 class="m-0 text-4xl font-black tracking-tight">{{ t('money.payees') }}</h1>
        <p class="mt-2 mb-0 max-w-prose text-muted-foreground">{{ t('money.payeesHint') }}</p>
      </div>
      <Button data-new-payee @click="startNew">+ {{ t('money.newPayee') }}</Button>
    </div>

    <form v-if="editing" class="mt-6 grid gap-4 border bg-card p-4 sm:grid-cols-2" data-payee-form @submit.prevent="save">
      <label :class="field">{{ t('money.payeeName') }}<Input v-model="editing.name" maxlength="200" class="font-normal" data-field="name" /></label>
      <label :class="field">{{ t('money.payeeKindLabel') }}
        <select v-model="editing.kind" :class="select" data-field="kind">
          <option v-for="payeeKind in payeeKinds" :key="payeeKind" :value="payeeKind">{{ t(`money.payeeKind.${payeeKind}`) }}</option>
        </select>
      </label>
      <label :class="field">{{ t('money.payeeCategory') }}
        <select v-model="editing.categoryId" :class="select" data-field="category">
          <option value="">{{ t('money.uncategorized') }}</option>
          <option v-for="category in categories" :key="category.id" :value="category.id">{{ categoryName(category, t) }}</option>
        </select>
      </label>
      <label :class="field">{{ t('money.entry.note') }}<Input v-model="editing.note" maxlength="2000" class="font-normal" data-field="note" /></label>
      <FormMessage class="sm:col-span-2" :error="error" />
      <div class="flex justify-end gap-2 sm:col-span-2">
        <Button type="button" variant="ghost" @click="editing = undefined">{{ t('cancel') }}</Button>
        <Button type="submit" :disabled="busy" data-save-payee>{{ t('save') }}</Button>
      </div>
    </form>

    <section class="mt-6 flex flex-wrap items-center gap-2" :aria-label="t('money.filters')">
      <Input v-model="search" type="search" class="h-9 w-auto min-w-0 flex-1 basis-48" :placeholder="t('money.searchPayees')" data-payee-search />
      <select v-model="kind" class="h-9 rounded-md border border-input bg-background px-2 text-sm" :aria-label="t('money.payeeKindLabel')" data-payee-kind-filter>
        <option value="">{{ t('money.allKindsOfPayees') }}</option>
        <option v-for="payeeKind in payeeKinds" :key="payeeKind" :value="payeeKind">{{ t(`money.payeeKind.${payeeKind}`) }}</option>
      </select>
      <select v-model="sort" class="h-9 rounded-md border border-input bg-background px-2 text-sm" :aria-label="t('money.sortBy')" data-payee-sort>
        <option value="spent">{{ t('money.sort.spent') }}</option>
        <option value="recent">{{ t('money.sort.recent') }}</option>
        <option value="name">{{ t('money.sort.name') }}</option>
      </select>
    </section>

    <p v-if="!payees.length" class="mt-8 rounded-2xl border border-dashed p-8 text-center text-muted-foreground" data-payees-empty>{{ t('money.noPayeesYet') }}</p>
    <ul v-else class="m-0 mt-4 grid list-none gap-1 p-0">
      <li v-for="payee in shown" :key="payee.id" class="flex items-center gap-3 px-2 py-2 hover:bg-muted/60" :data-payee="payee.id">
        <span
          class="grid size-10 shrink-0 place-items-center text-sm font-black text-white"
          :style="{ background: chartColor(payee.categoryId ? categoryById.get(payee.categoryId)?.color : 'gray') }"
          aria-hidden="true"
        >{{ payee.name.slice(0, 1).toUpperCase() }}</span>
        <a :href="`/timeline?span=year&payee=${payee.id}`" class="min-w-0 flex-1 text-foreground no-underline">
          <strong class="block truncate hover:text-primary">{{ payee.name }}</strong>
          <span class="block truncate text-sm text-muted-foreground">
            {{ t(`money.payeeKind.${payee.kind}`) }}<template v-if="payee.categoryId"> · {{ categoryName(categoryById.get(payee.categoryId), t) }}</template>
            · {{ t('money.entriesCount', { count: payee.entries }, payee.entries) }}<template v-if="payee.lastDay"> · {{ t('money.lastOn', { day: formatDate(payee.lastDay, 'DAY', locale) }) }}</template>
          </span>
        </a>
        <span v-if="payee.spent" class="shrink-0 font-bold tabular-nums">{{ money(payee.spent) }}</span>
        <button type="button" :class="iconButton" :aria-label="t('money.logAt', { name: payee.name })" v-tooltip="t('money.logAt', { name: payee.name })" data-log-at @click="openEntry({ payeeId: payee.id, categoryId: payee.categoryId ?? undefined })">+</button>
        <button type="button" :class="iconButton" :aria-label="t('money.editPayee')" v-tooltip="t('money.editPayee')" data-edit-payee @click="startEdit(payee)"><PencilIcon /></button>
        <button type="button" :class="iconButton" :aria-label="t('money.deletePayee')" v-tooltip="t('money.deletePayee')" data-delete-payee @click="deleting = payee"><TrashIcon /></button>
      </li>
    </ul>
  </main>
  <ConfirmDialog
    v-if="deleting"
    :title="t('money.deletePayeeTitle', { name: deleting.name })"
    :description="t('money.deletePayeeDescription', { count: deleting.entries }, deleting.entries)"
    :confirm-label="t('money.deletePayee')"
    :cancel-label="t('cancel')"
    :busy="busy"
    :error="error"
    @confirm="remove"
    @cancel="deleting = undefined"
  />
</template>
