<script setup lang="ts">
import { computed, nextTick, onMounted, reactive, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useAuth } from '../../composables/useAuth'
import { useMoney } from '../../composables/useMoney'
import { useNotice } from '../../composables/useNotice'
import { formatDate, todayIso } from '../../lib/dateFormat'
import { chooseVisit, receiptNames, type ReceiptReading } from '../../lib/receipt'
import {
  amountText, amountTone, categorized, categoryName, chartColor, moneyKinds, parseAmount, payments, repeatIntervals,
  type Entry, type MoneyKind, type Payee, type Payment, type PlaceVisit, type PlaceVisits, type RepeatInterval,
} from '../../lib/money'
import OverlayDialog from '../common/OverlayDialog.vue'
import DateCalendar from '../common/DateCalendar.vue'
import LocalizedDateInput from '../common/LocalizedDateInput.vue'
import ConfirmDialog from '../common/ConfirmDialog.vue'
import { Button } from '../ui/button'
import { Input } from '../ui/input'
import CloseButton from '../ui/close-button/CloseButton.vue'
import CalendarIcon from '../ui/icons/CalendarIcon.vue'
import CameraIcon from '../ui/icons/CameraIcon.vue'
import NoteIcon from '../ui/icons/NoteIcon.vue'
import PaymentIcon from '../ui/icons/PaymentIcon.vue'
import PinIcon from '../ui/icons/PinIcon.vue'
import RepeatIcon from '../ui/icons/RepeatIcon.vue'
import TagIcon from '../ui/icons/TagIcon.vue'
import TrashIcon from '../ui/icons/TrashIcon.vue'

/**
 * Logs what was spent or received, or changes an entry, with as little as possible in the way: a
 * large amount and where it went. Everything else starts as it usually is (today, the usual way
 * to pay, the payee's category, once) and hides behind an icon in a row, showing what it is.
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
  amount: amountText(editing.value?.amount ?? draft.value?.amount, settings.value.currency, locale.value),
  day: editing.value?.day ?? draft.value?.day ?? todayIso(),
  payeeName: editing.value?.payee?.name ?? payees.value.find(payee => payee.id === draft.value?.payeeId)?.name ?? draft.value?.payeeName ?? '',
  categoryId: (editing.value ? editing.value.categoryId : draft.value?.categoryId) ?? undefined as string | undefined,
  payment: (editing.value ? editing.value.payment ?? '' : settings.value.defaultPayment ?? '') as Payment | '',
  note: editing.value?.note ?? '',
  repeat: '' as RepeatInterval | '',
  repeatUntil: undefined as string | undefined,
  visitId: (editing.value ? editing.value.visitId : draft.value?.visitId) ?? '',
})
/** Whether the category was chosen by hand, so a payee chosen later leaves it. */
const categoryChosen = ref(Boolean(editing.value || draft.value?.categoryId))
/** Whether the way to pay was chosen by hand, so the settings arriving later leave it. */
const paymentChosen = ref(Boolean(editing.value))
const busy = ref(false)
const error = ref('')
const confirmingDelete = ref(false)
const amountInput = ref<InstanceType<typeof Input>>()

/** The one thing behind an icon shown below the row, if any; the day opens its own calendar. */
type Opened = 'payment' | 'category' | 'repeat' | 'note' | 'visit'
const opened = ref<Opened>()
const choosingDay = ref(false)
const dayButton = ref<HTMLButtonElement>()

const noteInput = ref<HTMLTextAreaElement>()

async function toggle(what: Opened) {
  opened.value = opened.value === what ? undefined : what
  await nextTick()
  if (opened.value === 'note') noteInput.value?.focus()
}

// The usual way to pay may arrive after the dialog opened.
watch(() => settings.value.defaultPayment, payment => {
  if (!paymentChosen.value) form.payment = payment ?? ''
})

function choosePayment(payment: Payment | '') {
  form.payment = payment
  paymentChosen.value = true
  opened.value = undefined
}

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
const chosenCategory = computed(() => kindCategories.value.find(category => category.id === form.categoryId))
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
const frequent = computed(() => [...payees.value].sort((a, b) => b.entries - a.entries).filter(payee => payee.entries > 0).slice(0, 4))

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
  opened.value = undefined
}

function chooseRepeat(interval: RepeatInterval | '') {
  form.repeat = interval
  if (!interval) opened.value = undefined
}

const dayLabel = computed(() => form.day === todayIso() ? t('money.entry.today') : formatDate(form.day, 'DAY', locale.value))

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
      categoryId: categorized(form.kind) ? form.categoryId : undefined,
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
    notify(t(editing.value ? 'money.entry.saved' : `money.entry.${loggedKey[form.kind]}`))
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

/** An icon in the row: lit while its panel is open, outlined while it holds something not usual. */
function tool(what: Opened | undefined, set: boolean) {
  return [
    'inline-flex h-9 min-w-9 items-center justify-center gap-1.5 rounded-full border px-2.5 text-xs font-bold transition [&_svg]:size-4.5 [&_svg]:shrink-0',
    what && opened.value === what ? 'border-foreground bg-foreground text-background'
      : set ? 'border-foreground/60 text-foreground hover:border-foreground'
        : 'border-transparent text-muted-foreground hover:border-border hover:text-foreground',
  ]
}
const chip = 'inline-flex items-center gap-2 rounded-full border px-3 py-1.5 text-sm font-bold transition'
const chipOn = 'border-foreground bg-foreground text-background'
const chipOff = 'hover:border-foreground'
/** Whom the money went to or came from, as the kind of entry asks it. */
const payeeLabel = computed(() => ({
  EXPENSE: { label: 'money.entry.payee', hint: 'money.entry.payeeHint' },
  INCOME: { label: 'money.entry.payer', hint: 'money.entry.payerHint' },
  SAVING: { label: 'money.entry.payeeSaving', hint: 'money.entry.payeeSavingHint' },
  WITHDRAWAL: { label: 'money.entry.payeeWithdrawal', hint: 'money.entry.payeeWithdrawalHint' },
})[form.kind])
const loggedKey: Record<MoneyKind, string> = { EXPENSE: 'loggedExpense', INCOME: 'loggedIncome', SAVING: 'loggedSaving', WITHDRAWAL: 'loggedWithdrawal' }
const title = computed(() => t(editing.value ? 'money.entry.editTitle' : 'money.entry.newTitle'))
</script>

<template>
  <OverlayDialog :label="title" narrow @close="closeEntry">
    <form class="grid gap-5 border bg-card p-5 shadow-2xl sm:rounded-3xl sm:p-6" novalidate data-entry-form @submit.prevent="save">
      <div class="flex items-center justify-between gap-3">
        <!-- Out or in: what the amount and the categories mean. -->
        <div class="inline-flex rounded-full bg-muted p-0.5 text-xs" role="radiogroup" :aria-label="t('money.entry.kind')">
          <button
            v-for="kind in moneyKinds"
            :key="kind"
            type="button"
            role="radio"
            :aria-checked="form.kind === kind"
            class="rounded-full px-3 py-1 font-bold transition"
            :class="form.kind === kind ? 'bg-background text-foreground shadow-sm' : 'text-muted-foreground hover:text-foreground'"
            :data-kind="kind"
            @click="form.kind = kind"
          >{{ t(`money.kind.${kind}`) }}</button>
        </div>
        <CloseButton @click="closeEntry" />
      </div>

      <label class="flex items-baseline justify-center gap-2">
        <span class="sr-only">{{ t('money.entry.amount') }}</span>
        <Input
          ref="amountInput"
          v-model="form.amount"
          inputmode="decimal"
          autocomplete="off"
          class="h-20 w-full border-0 bg-transparent text-center text-6xl font-black tabular-nums shadow-none focus-visible:ring-0"
          :class="amountTone(form.kind)"
          placeholder="0"
          data-field="amount"
        />
        <span class="shrink-0 text-lg font-bold text-muted-foreground">{{ settings.currency }}</span>
      </label>

      <div class="relative grid gap-2">
        <label for="entry-payee" class="sr-only">{{ t(payeeLabel.label) }}</label>
        <Input
          id="entry-payee"
          v-model="form.payeeName"
          autocomplete="off"
          maxlength="200"
          role="combobox"
          :aria-expanded="suggesting && suggestions.length > 0"
          aria-controls="entry-payee-suggestions"
          :placeholder="t(payeeLabel.hint)"
          class="h-12 text-base"
          data-field="payee"
          @focus="suggesting = true"
          @input="suggesting = true"
          @blur="suggesting = false"
        />
        <ul
          v-if="suggesting && suggestions.length"
          id="entry-payee-suggestions"
          role="listbox"
          class="absolute inset-x-0 top-12 z-10 m-0 mt-1 grid list-none rounded-md border bg-card p-1 shadow-lg"
          data-payee-suggestions
        >
          <li v-for="payee in suggestions" :key="payee.id" role="option" :aria-selected="false">
            <button type="button" class="w-full truncate rounded px-3 py-2 text-left font-bold hover:bg-muted" @mousedown.prevent="choosePayee(payee)">{{ payee.name }}</button>
          </li>
        </ul>
        <div v-if="!form.payeeName && frequent.length" class="flex flex-wrap gap-1.5" data-frequent-payees>
          <button v-for="payee in frequent" :key="payee.id" type="button" class="rounded-full border px-2.5 py-1 text-xs font-bold text-muted-foreground transition hover:border-primary hover:text-foreground" @click="choosePayee(payee)">{{ payee.name }}</button>
        </div>
      </div>

      <!-- Everything else, as it usually is, behind an icon each. -->
      <div class="flex flex-wrap items-center gap-1" data-entry-tools>
        <button ref="dayButton" type="button" :class="tool(undefined, form.day !== todayIso())" :aria-label="t('money.entry.day')" data-open="day" @click="choosingDay = !choosingDay">
          <CalendarIcon />{{ dayLabel }}
        </button>
        <button type="button" :class="tool('payment', Boolean(form.payment))" :aria-label="t('money.entry.payment')" :aria-expanded="opened === 'payment'" data-open="payment" @click="toggle('payment')">
          <PaymentIcon :payment="form.payment" /><span v-if="form.payment">{{ t(`money.payment.${form.payment}`) }}</span>
        </button>
        <button v-if="categorized(form.kind)" type="button" :class="tool('category', Boolean(chosenCategory))" :aria-label="t('money.entry.category')" :aria-expanded="opened === 'category'" data-open="category" @click="toggle('category')">
          <TagIcon />
          <template v-if="chosenCategory">
            <span class="size-2 shrink-0 rounded-[2px]" :style="{ background: chartColor(chosenCategory.color) }" aria-hidden="true" />{{ categoryName(chosenCategory, t) }}
          </template>
        </button>
        <button
          v-if="!editing || editing.recurrenceId"
          type="button"
          :class="tool('repeat', Boolean(form.repeat || editing?.recurrenceId))"
          :aria-label="t('money.entry.repeat')"
          :aria-expanded="opened === 'repeat'"
          data-open="repeat"
          @click="toggle('repeat')"
        >
          <RepeatIcon /><span v-if="form.repeat">{{ t(`money.repeat.${form.repeat}`) }}</span>
        </button>
        <button type="button" :class="tool('note', Boolean(form.note.trim()))" :aria-label="t('money.entry.note')" :aria-expanded="opened === 'note'" data-open="note" @click="toggle('note')">
          <NoteIcon />
        </button>
        <button
          v-if="placeVisits.available && (visitOptions.length || form.visitId)"
          type="button"
          :class="tool('visit', Boolean(chosenVisit))"
          :aria-label="t('money.visit.label')"
          :aria-expanded="opened === 'visit'"
          data-open="visit"
          @click="toggle('visit')"
        >
          <PinIcon /><span v-if="chosenVisit" class="max-w-32 truncate">{{ chosenVisit.placeName }}</span>
        </button>
        <!-- A receipt's photo fills in the form; it is read on this device and kept nowhere. -->
        <template v-if="!editing">
          <input ref="photoInput" type="file" accept="image/*" capture="environment" class="hidden" data-receipt-input @change="scan" />
          <button type="button" :class="tool(undefined, false)" :aria-label="t('money.receipt.scan')" :title="t('money.receipt.hint')" :disabled="scanning !== undefined" data-scan-receipt @click="photoInput?.click()">
            <CameraIcon /><span v-if="scanning !== undefined">{{ Math.round(scanning * 100) }} %</span>
          </button>
        </template>
      </div>
      <DateCalendar v-if="choosingDay" :anchor="dayButton" :model-value="form.day" @pick="day => { form.day = day; choosingDay = false }" @close="choosingDay = false" />

      <div v-if="opened === 'payment'" class="flex flex-wrap gap-1.5" data-payments>
        <button
          v-for="payment in payments"
          :key="payment"
          type="button"
          :aria-pressed="form.payment === payment"
          :class="[chip, form.payment === payment ? chipOn : chipOff]"
          :data-payment="payment"
          @click="choosePayment(form.payment === payment ? '' : payment)"
        ><PaymentIcon :payment="payment" class="size-4" />{{ t(`money.payment.${payment}`) }}</button>
      </div>

      <div v-if="opened === 'category'" class="flex flex-wrap gap-1.5" data-categories>
        <button
          v-for="category in kindCategories"
          :key="category.id"
          type="button"
          :aria-pressed="form.categoryId === category.id"
          :class="[chip, form.categoryId === category.id ? chipOn : chipOff]"
          :data-category="category.id"
          @click="chooseCategory(category.id)"
        >
          <span class="size-2.5 shrink-0 rounded-[2px]" :style="{ background: chartColor(category.color) }" aria-hidden="true" />
          {{ categoryName(category, t) }}
        </button>
      </div>

      <div v-if="opened === 'repeat'" class="grid gap-3" data-repeat>
        <p v-if="editing" class="m-0 text-sm text-muted-foreground">{{ t('money.entry.fromRecurrence') }}</p>
        <template v-else>
          <div class="flex flex-wrap gap-1.5">
            <button
              v-for="interval in (['', ...repeatIntervals] as const)"
              :key="interval"
              type="button"
              :aria-pressed="form.repeat === interval"
              :class="[chip, form.repeat === interval ? chipOn : chipOff]"
              :data-repeat="interval || 'NEVER'"
              @click="chooseRepeat(interval)"
            >{{ interval ? t(`money.repeat.${interval}`) : t('money.entry.repeatNever') }}</button>
          </div>
          <label v-if="form.repeat" class="grid gap-1.5 text-sm font-bold">{{ t('money.entry.repeatUntil') }}
            <LocalizedDateInput v-model="form.repeatUntil" :locale="locale" :min="form.day" data-field="repeatUntil" />
            <span class="text-xs font-normal text-muted-foreground">{{ t('money.entry.repeatHint') }}</span>
          </label>
        </template>
      </div>

      <textarea
        v-if="opened === 'note'"
        ref="noteInput"
        v-model="form.note"
        rows="2"
        maxlength="2000"
        :aria-label="t('money.entry.note')"
        :placeholder="t('money.entry.note')"
        class="rounded-md border border-input bg-background p-3"
        data-field="note"
      />

      <!-- The visit in PlaceLog it was spent on: chosen for it where one fits, always to be changed. -->
      <div v-if="opened === 'visit'" class="grid gap-1.5" data-visit>
        <div class="flex flex-wrap items-center gap-2">
          <select v-model="form.visitId" :aria-label="t('money.visit.label')" class="h-10 min-w-0 flex-1 rounded-md border border-input bg-background px-3 text-sm" data-field="visit" @change="visitChosen = true">
            <option value="">{{ t('money.visit.none') }}</option>
            <option v-for="visit in visitOptions" :key="visit.id" :value="visit.id">{{ visitLabel(visit) }}</option>
          </select>
          <a v-if="chosenVisit && placeVisits.url" :href="placeVisits.url + chosenVisit.path" target="_blank" rel="noopener" class="text-sm font-bold" data-visit-link>{{ t('money.visit.open') }}</a>
        </div>
        <span v-if="chosenVisit && !visitChosen" class="text-xs text-muted-foreground" data-visit-suggested>{{ t('money.visit.suggested') }}</span>
      </div>

      <p v-if="receipt" class="m-0 text-xs text-muted-foreground">{{ t('money.receipt.check') }}</p>
      <p v-if="error" class="m-0 text-sm text-destructive" role="alert">{{ error }}</p>
      <div class="flex items-center gap-2">
        <Button v-if="editing" type="button" variant="ghost" size="icon" class="text-destructive" :aria-label="t('money.entry.delete')" data-delete-entry @click="confirmingDelete = true">
          <TrashIcon class="size-5" />
        </Button>
        <Button type="submit" size="lg" class="h-12 flex-1 text-base" :disabled="busy" data-save-entry>{{ t('save') }}</Button>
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
