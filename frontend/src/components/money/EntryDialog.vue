<script setup lang="ts">
import { computed, nextTick, onMounted, reactive, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useAuth } from '../../composables/useAuth'
import { useMoney } from '../../composables/useMoney'
import { useNotice } from '../../composables/useNotice'
import { todayIso } from '../../lib/dateFormat'
import { chooseVisit, receiptNames, type ReceiptReading } from '../../lib/receipt'
import {
  amountText, categoryName, chartColor, parseAmount, payeeKinds, payments, repeatIntervals,
  type Entry, type MoneyKind, type Payee, type PayeeKind, type Payment, type PlaceVisit, type PlaceVisits, type RepeatInterval,
} from '../../lib/money'
import OverlayDialog from '../common/OverlayDialog.vue'
import LocalizedDateInput from '../common/LocalizedDateInput.vue'
import ConfirmDialog from '../common/ConfirmDialog.vue'
import { Button } from '../ui/button'
import { Input } from '../ui/input'
import CloseButton from '../ui/close-button/CloseButton.vue'

/**
 * Logs what was spent or received, or changes an entry: the amount first, then where and on what.
 * The payee is typed: one of the account's is offered as it is typed, and a new name is added with
 * the entry. Choosing a payee chooses its category, until a category is chosen by hand.
 */
const { t, locale } = useI18n()
const { apiFetch } = useAuth()
const { notify } = useNotice()
const { draft, closeEntry, settings, payees, categories, changed, load } = useMoney()

const editing = computed<Entry | undefined>(() => draft.value?.entry)
const form = reactive({
  kind: (editing.value?.kind ?? draft.value?.kind ?? 'EXPENSE') as MoneyKind,
  amount: amountText(editing.value?.amount, settings.value.currency, locale.value),
  day: editing.value?.day ?? draft.value?.day ?? todayIso(),
  payeeName: editing.value?.payee?.name ?? payees.value.find(payee => payee.id === draft.value?.payeeId)?.name ?? '',
  payeeKind: 'STORE' as PayeeKind,
  categoryId: (editing.value ? editing.value.categoryId : draft.value?.categoryId) ?? undefined as string | undefined,
  payment: (editing.value?.payment ?? '') as Payment | '',
  note: editing.value?.note ?? '',
  repeat: '' as RepeatInterval | '',
  repeatUntil: undefined as string | undefined,
  visitId: (editing.value ? editing.value.visitId : draft.value?.visitId) ?? '',
})
/** Whether the category was chosen by hand, so a payee chosen later leaves it. */
const categoryChosen = ref(Boolean(editing.value || draft.value?.categoryId))
const busy = ref(false)
const error = ref('')
const confirmingDelete = ref(false)
const amountInput = ref<InstanceType<typeof Input>>()

// --- The visit in PlaceLog ---------------------------------------------------------------------------

/** The account's visits in PlaceLog on the entry's day; none shown without PlaceLog. */
const placeVisits = ref<PlaceVisits>({ available: false, visits: [] })
/** Whether the visit was chosen by hand, so neither the day nor a receipt changes it. */
const visitChosen = ref(Boolean(editing.value || draft.value?.visitId))
const visitOptions = computed<PlaceVisit[]>(() => placeVisits.value.visits)
const chosenVisit = computed(() => visitOptions.value.find(visit => visit.id === form.visitId))

/**
 * Loads the visits of the entry's day. Unless one was chosen, a new entry takes the visit going on,
 * or the one a scanned receipt points to (chooseVisit). The visit an entry has keeps its place in
 * the list even on another day.
 */
async function loadVisits() {
  const day = form.day
  if (!day) return
  try {
    const found = await apiFetch<PlaceVisits>(`/api/money/visits?day=${day}`)
    if (day !== form.day) return
    const visits = [...found.visits]
    if (form.visitId && !visits.some(visit => visit.id === form.visitId)) {
      const linked = await apiFetch<PlaceVisit>(`/api/money/visits/${form.visitId}`).catch(() => undefined)
      if (linked) visits.push(linked)
    }
    placeVisits.value = { ...found, visits }
    if (!visitChosen.value) form.visitId = chooseVisit(visits, receipt.value)?.id ?? ''
  } catch {
    placeVisits.value = { available: false, visits: [] }
  }
}

function visitLabel(visit: PlaceVisit) {
  return visit.status === 'ACTIVE' ? t('money.visit.going', { place: visit.placeName }) : visit.placeName
}

// --- Reading a receipt ------------------------------------------------------------------------------

/** What the last receipt scanned said, while the dialog is open; also for linking it to a visit. */
const receipt = ref<ReceiptReading>()
/** How far reading it has come, 0 to 1, while it is read. */
const scanning = ref<number>()
const photoInput = ref<HTMLInputElement>()

/**
 * Reads the photo of a receipt on this device and fills in what it found: the amount, the day, and
 * the payee, one of the account's whose name is on the receipt, or else the store's name as a new
 * one. Everything stays to be checked before saving.
 */
async function scan(event: Event) {
  const photo = (event.target as HTMLInputElement).files?.[0]
  ;(event.target as HTMLInputElement).value = ''
  if (!photo) return
  error.value = ''
  scanning.value = 0
  try {
    const { scanReceipt } = await import('../../lib/receiptOcr')
    const reading = await scanReceipt(photo, share => { scanning.value = share })
    receipt.value = reading
    if (reading.total) form.amount = amountText(reading.total, settings.value.currency, locale.value)
    if (reading.day) form.day = reading.day
    const known = [...payees.value].sort((a, b) => b.name.length - a.name.length).find(payee => receiptNames(reading, payee.name))
    if (known) form.payeeName = known.name
    else if (reading.store && !form.payeeName.trim()) form.payeeName = reading.store
    if (!reading.total && !reading.day && !known && !reading.store) error.value = t('money.receipt.nothingFound')
    // The receipt may point to another visit, or speak against the one going on.
    if (!visitChosen.value) form.visitId = chooseVisit(visitOptions.value, reading)?.id ?? ''
  } catch {
    error.value = t('money.receipt.failed')
  } finally {
    scanning.value = undefined
  }
}

const kindCategories = computed(() => categories.value.filter(category => category.kind === form.kind))
const amount = computed(() => parseAmount(form.amount, settings.value.currency))
const knownPayee = computed<Payee | undefined>(() => {
  const name = form.payeeName.trim().toLowerCase()
  return name ? payees.value.find(payee => payee.name.toLowerCase() === name) : undefined
})
/** Payees whose names hold what was typed, those used most first; none once one is chosen. */
const suggestions = computed(() => {
  const typed = form.payeeName.trim().toLowerCase()
  if (!typed || knownPayee.value) return []
  return payees.value.filter(payee => payee.name.toLowerCase().includes(typed))
    .sort((a, b) => Number(b.name.toLowerCase().startsWith(typed)) - Number(a.name.toLowerCase().startsWith(typed)) || b.entries - a.entries)
    .slice(0, 6)
})
const suggesting = ref(false)
/** The payees used most, to choose with one tap before anything is typed. */
const frequent = computed(() => [...payees.value].sort((a, b) => b.entries - a.entries).filter(payee => payee.entries > 0).slice(0, 6))

function choosePayee(payee: Payee) {
  form.payeeName = payee.name
  suggesting.value = false
}

// A payee's category becomes the entry's, until one is chosen by hand.
watch(knownPayee, payee => {
  if (!payee || categoryChosen.value || !payee.categoryId) return
  if (categories.value.find(category => category.id === payee.categoryId)?.kind === form.kind) form.categoryId = payee.categoryId
})
watch(() => form.kind, () => {
  if (form.categoryId && !kindCategories.value.some(category => category.id === form.categoryId)) form.categoryId = undefined
})

function chooseCategory(id: string | undefined) {
  form.categoryId = form.categoryId === id ? undefined : id
  categoryChosen.value = true
}

async function save() {
  error.value = ''
  if (amount.value == null || amount.value <= 0) {
    error.value = t('money.entry.amountInvalid')
    return
  }
  if (!form.day) {
    error.value = t('money.entry.dayMissing')
    return
  }
  busy.value = true
  try {
    const body = {
      kind: form.kind,
      day: form.day,
      amount: amount.value,
      payeeId: knownPayee.value?.id,
      payeeName: knownPayee.value ? undefined : form.payeeName.trim() || undefined,
      payeeKind: knownPayee.value ? undefined : form.payeeKind,
      categoryId: form.categoryId,
      payment: form.payment || undefined,
      note: form.note.trim() || undefined,
      repeat: editing.value ? undefined : form.repeat || undefined,
      repeatUntil: editing.value || !form.repeat ? undefined : form.repeatUntil,
      visitId: form.visitId || undefined,
    }
    await apiFetch(editing.value ? `/api/money/entries/${editing.value.id}` : '/api/money/entries', {
      method: editing.value ? 'PUT' : 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(body),
    })
    notify(t(editing.value ? 'money.entry.saved' : form.kind === 'EXPENSE' ? 'money.entry.loggedExpense' : 'money.entry.loggedIncome'))
    closeEntry()
    await changed()
  } catch (caught) {
    error.value = caught instanceof Error ? caught.message : t('requestFailed')
  } finally {
    busy.value = false
  }
}

async function remove() {
  if (!editing.value) return
  busy.value = true
  try {
    await apiFetch(`/api/money/entries/${editing.value.id}`, { method: 'DELETE' })
    notify(t('money.entry.deleted'))
    confirmingDelete.value = false
    closeEntry()
    await changed()
  } catch (caught) {
    error.value = caught instanceof Error ? caught.message : t('requestFailed')
  } finally {
    busy.value = false
  }
}

watch(() => form.day, () => void loadVisits())

onMounted(async () => {
  void load().catch(() => undefined)
  void loadVisits()
  await nextTick()
  ;(amountInput.value?.$el as HTMLInputElement | undefined)?.focus()
})

const field = 'grid gap-1.5 text-sm font-bold'
const select = 'h-10 rounded-md border border-input bg-background px-3 text-sm font-normal'
const title = computed(() => t(editing.value ? 'money.entry.editTitle' : 'money.entry.newTitle'))
</script>

<template>
  <OverlayDialog :label="title" @close="closeEntry">
    <form class="grid gap-4 border bg-card p-5 shadow-2xl sm:rounded-3xl sm:p-6" novalidate data-entry-form @submit.prevent="save">
      <div class="flex items-start justify-between gap-3">
        <h2 class="m-0 text-2xl font-black">{{ title }}</h2>
        <CloseButton @click="closeEntry" />
      </div>

      <!-- Out or in: what the amount and the categories mean. -->
      <div class="grid grid-cols-2 border" role="radiogroup" :aria-label="t('money.entry.kind')">
        <button
          v-for="kind in (['EXPENSE', 'INCOME'] as const)"
          :key="kind"
          type="button"
          role="radio"
          :aria-checked="form.kind === kind"
          class="h-10 text-sm font-bold transition"
          :class="form.kind === kind ? 'bg-primary text-primary-foreground' : 'text-muted-foreground hover:bg-muted'"
          :data-kind="kind"
          @click="form.kind = kind"
        >{{ t(`money.kind.${kind}`) }}</button>
      </div>

      <!-- A receipt's photo fills in the form; it is read on this device and kept nowhere. -->
      <div v-if="!editing" class="flex flex-wrap items-center gap-3" data-receipt>
        <input ref="photoInput" type="file" accept="image/*" capture="environment" class="hidden" data-receipt-input @change="scan" />
        <Button type="button" variant="outline" :disabled="scanning !== undefined" data-scan-receipt @click="photoInput?.click()">
          {{ scanning !== undefined ? t('money.receipt.reading', { share: Math.round(scanning * 100) }) : t('money.receipt.scan') }}
        </Button>
        <span class="text-xs text-muted-foreground">{{ t(receipt ? 'money.receipt.check' : 'money.receipt.hint') }}</span>
      </div>

      <div class="grid gap-4 sm:grid-cols-[1fr_auto]">
        <label :class="field">{{ t('money.entry.amount') }}
          <span class="relative flex items-center">
            <Input
              ref="amountInput"
              v-model="form.amount"
              inputmode="decimal"
              autocomplete="off"
              class="h-14 pr-16 text-3xl font-black tabular-nums"
              placeholder="0"
              data-field="amount"
            />
            <span class="pointer-events-none absolute right-3 text-sm font-bold text-muted-foreground">{{ settings.currency }}</span>
          </span>
        </label>
        <label :class="field">{{ t('money.entry.day') }}<LocalizedDateInput v-model="form.day" :locale="locale" data-field="day" /></label>
      </div>

      <div :class="field" class="relative">
        <label for="entry-payee">{{ t(form.kind === 'EXPENSE' ? 'money.entry.payee' : 'money.entry.payer') }}</label>
        <Input
          id="entry-payee"
          v-model="form.payeeName"
          autocomplete="off"
          maxlength="200"
          role="combobox"
          :aria-expanded="suggesting && suggestions.length > 0"
          aria-controls="entry-payee-suggestions"
          :placeholder="t('money.entry.payeeHint')"
          class="font-normal"
          data-field="payee"
          @focus="suggesting = true"
          @input="suggesting = true"
          @blur="suggesting = false"
        />
        <ul
          v-if="suggesting && suggestions.length"
          id="entry-payee-suggestions"
          role="listbox"
          class="absolute inset-x-0 top-full z-10 m-0 mt-1 grid list-none border bg-card p-1 shadow-lg"
          data-payee-suggestions
        >
          <li v-for="payee in suggestions" :key="payee.id" role="option" :aria-selected="false">
            <button type="button" class="flex w-full items-center justify-between gap-3 px-3 py-2 text-left font-normal hover:bg-muted" @mousedown.prevent="choosePayee(payee)">
              <span class="truncate font-bold">{{ payee.name }}</span>
              <span class="shrink-0 text-xs text-muted-foreground">{{ t(`money.payeeKind.${payee.kind}`) }}</span>
            </button>
          </li>
        </ul>
        <div v-if="!form.payeeName && frequent.length" class="flex flex-wrap gap-1.5" data-frequent-payees>
          <button v-for="payee in frequent" :key="payee.id" type="button" class="border px-2.5 py-1 text-xs font-bold text-muted-foreground transition hover:border-primary hover:text-foreground" @click="choosePayee(payee)">{{ payee.name }}</button>
        </div>
        <!-- A name the account has not used yet is added with the entry, as what it says. -->
        <label v-if="form.payeeName.trim() && !knownPayee" class="flex flex-wrap items-center gap-2 font-normal text-muted-foreground" data-new-payee>
          {{ t('money.entry.newPayee', { name: form.payeeName.trim() }) }}
          <select v-model="form.payeeKind" :class="select" class="h-8" data-field="payeeKind">
            <option v-for="kind in payeeKinds" :key="kind" :value="kind">{{ t(`money.payeeKind.${kind}`) }}</option>
          </select>
        </label>
      </div>

      <fieldset class="m-0 grid gap-1.5 border-0 p-0">
        <legend class="mb-1.5 p-0 text-sm font-bold">{{ t('money.entry.category') }}</legend>
        <div class="flex flex-wrap gap-1.5" data-categories>
          <button
            v-for="category in kindCategories"
            :key="category.id"
            type="button"
            :aria-pressed="form.categoryId === category.id"
            class="inline-flex items-center gap-2 border px-3 py-1.5 text-sm font-bold transition"
            :class="form.categoryId === category.id ? 'border-foreground bg-foreground text-background' : 'hover:border-foreground'"
            :data-category="category.id"
            @click="chooseCategory(category.id)"
          >
            <span class="size-2.5 shrink-0 rounded-[2px]" :style="{ background: chartColor(category.color) }" aria-hidden="true" />
            {{ categoryName(category, t) }}
          </button>
        </div>
      </fieldset>

      <div class="grid gap-4 sm:grid-cols-2">
        <label :class="field">{{ t('money.entry.payment') }}
          <select v-model="form.payment" :class="select" data-field="payment">
            <option value="">{{ t('money.entry.paymentNone') }}</option>
            <option v-for="payment in payments" :key="payment" :value="payment">{{ t(`money.payment.${payment}`) }}</option>
          </select>
        </label>
        <label v-if="!editing" :class="field">{{ t('money.entry.repeat') }}
          <select v-model="form.repeat" :class="select" data-field="repeat">
            <option value="">{{ t('money.entry.repeatNever') }}</option>
            <option v-for="interval in repeatIntervals" :key="interval" :value="interval">{{ t(`money.repeat.${interval}`) }}</option>
          </select>
        </label>
        <p v-else-if="editing.recurrenceId" class="m-0 self-end text-sm text-muted-foreground">{{ t('money.entry.fromRecurrence') }}</p>
      </div>
      <label v-if="form.repeat" :class="field">{{ t('money.entry.repeatUntil') }}
        <LocalizedDateInput v-model="form.repeatUntil" :locale="locale" :min="form.day" data-field="repeatUntil" />
        <span class="text-xs font-normal text-muted-foreground">{{ t('money.entry.repeatHint') }}</span>
      </label>

      <!-- The visit in PlaceLog it was spent on: chosen for it where one fits, always to be changed. -->
      <div v-if="placeVisits.available && (visitOptions.length || form.visitId)" :class="field" data-visit>
        <label for="entry-visit">{{ t('money.visit.label') }}</label>
        <div class="flex flex-wrap items-center gap-2">
          <select id="entry-visit" v-model="form.visitId" :class="select" class="min-w-0 flex-1" data-field="visit" @change="visitChosen = true">
            <option value="">{{ t('money.visit.none') }}</option>
            <option v-for="visit in visitOptions" :key="visit.id" :value="visit.id">{{ visitLabel(visit) }}</option>
          </select>
          <a v-if="chosenVisit && placeVisits.url" :href="placeVisits.url + chosenVisit.path" target="_blank" rel="noopener" class="text-sm font-bold" data-visit-link>{{ t('money.visit.open') }}</a>
        </div>
        <span v-if="chosenVisit && !visitChosen" class="text-xs font-normal text-muted-foreground" data-visit-suggested>{{ t('money.visit.suggested') }}</span>
      </div>

      <label :class="field">{{ t('money.entry.note') }}<textarea v-model="form.note" rows="2" maxlength="2000" class="rounded-md border border-input bg-background p-3 font-normal" data-field="note" /></label>

      <p v-if="error" class="m-0 text-sm text-destructive" role="alert">{{ error }}</p>
      <div class="flex flex-wrap items-center justify-end gap-2">
        <Button v-if="editing" type="button" variant="ghost" class="mr-auto text-destructive" data-delete-entry @click="confirmingDelete = true">{{ t('money.entry.delete') }}</Button>
        <Button type="button" variant="ghost" @click="closeEntry">{{ t('cancel') }}</Button>
        <Button type="submit" :disabled="busy" data-save-entry>{{ t('save') }}</Button>
      </div>
    </form>
  </OverlayDialog>
  <ConfirmDialog
    v-if="confirmingDelete"
    :title="t('money.entry.deleteTitle')"
    :description="t('money.entry.deleteDescription')"
    :confirm-label="t('money.entry.delete')"
    :cancel-label="t('cancel')"
    :busy="busy"
    :error="error"
    @confirm="remove"
    @cancel="confirmingDelete = false"
  />
</template>
