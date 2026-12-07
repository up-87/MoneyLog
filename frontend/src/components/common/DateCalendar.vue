<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { todayIso } from '../../lib/dateFormat'
import ChevronDownIcon from '../ui/icons/ChevronDownIcon.vue'

/**
 * MoneyLog's own calendar, a month at a time with Monday first, opened from [anchor] and placed
 * below it (above it near the bottom of the window), above everything else. A day picked emits
 * it as an ISO day; leaving it, by Escape or a click elsewhere, emits close. Days before [min] or
 * after [max] cannot be picked. The arrow keys move between days, Page Up and Down between months,
 * with Shift between years.
 *
 * The double arrows move a year at a time. The month's title opens the twelve months of its year,
 * whose year opens twelve years at a time, for a day far away; picking one goes back a step, and
 * so does Escape.
 *
 * With [partial], a date known only to its month or year can be picked too: the days offer their
 * month as a whole and the months their year, emitted as pickPartial with the first day of either.
 *
 * [marked] days carry a dot, e.g. those something happened on, and so do their months and
 * years, to find them far away.
 */
const props = defineProps<{ anchor?: HTMLElement; modelValue?: string | null; min?: string; max?: string; partial?: boolean; marked?: string[] }>()
const emit = defineEmits<{ pick: [day: string]; pickPartial: [date: string, precision: 'MONTH' | 'YEAR']; close: [] }>()
const { t, locale } = useI18n()
const GAP = 4
const MARGIN = 8
/** Years shown at a time, in rows of three like the months. */
const YEARS = 12

function parse(day: string) {
  const [year, month, date] = day.split('-').map(Number)
  return new Date(year!, month! - 1, date!)
}

const today = todayIso()
const markedDays = computed(() => new Set(props.marked ?? []))
const markedMonths = computed(() => new Set((props.marked ?? []).map(day => day.slice(0, 7))))
const markedYears = computed(() => new Set((props.marked ?? []).map(day => day.slice(0, 4))))
const dot = 'pointer-events-none absolute bottom-0.5 left-1/2 size-1 -translate-x-1/2 rounded-md bg-current opacity-70'
/** The day with the focus, which also sets the month shown; an empty field starts at today. */
const focused = ref(props.modelValue || (props.max && props.max < today ? props.max : today))
const panel = ref<HTMLElement>()
const position = ref({ top: 0, left: 0 })
/** What the calendar shows: the days of a month, the months of a year, or a page of years. */
const view = ref<'days' | 'months' | 'years'>('days')
/** The first year of the page of years shown. */
const firstYear = ref(0)

const month = computed(() => {
  const first = parse(focused.value)
  first.setDate(1)
  return first
})
const year = computed(() => month.value.getFullYear())
const title = computed(() => new Intl.DateTimeFormat(locale.value, { month: 'long', year: 'numeric' }).format(month.value))
/** Monday to Sunday, short, from a week that starts on a Monday. */
const weekdays = computed(() => Array.from({ length: 7 }, (_, index) =>
  new Intl.DateTimeFormat(locale.value, { weekday: 'short' }).format(new Date(2024, 0, 1 + index))))
/** The month's days, with empty places before the first so that it falls on its weekday. */
const days = computed(() => {
  const start = month.value
  const lead = (start.getDay() + 6) % 7
  const count = new Date(start.getFullYear(), start.getMonth() + 1, 0).getDate()
  return [
    ...Array.from({ length: lead }, () => undefined),
    ...Array.from({ length: count }, (_, index) => todayIso(new Date(start.getFullYear(), start.getMonth(), index + 1))),
  ]
})
const months = computed(() => Array.from({ length: 12 }, (_, index) => ({
  index,
  name: new Intl.DateTimeFormat(locale.value, { month: 'short' }).format(new Date(2024, index, 1)),
  full: new Intl.DateTimeFormat(locale.value, { month: 'long', year: 'numeric' }).format(new Date(year.value, index, 1)),
})))
const years = computed(() => Array.from({ length: YEARS }, (_, index) => firstYear.value + index))
const fullDate = (day: string) => new Intl.DateTimeFormat(locale.value, { dateStyle: 'full' }).format(parse(day))
const allowed = (day: string) => (!props.min || day >= props.min) && (!props.max || day <= props.max)
const monthKey = (fullYear: number, index: number) => `${String(fullYear).padStart(4, '0')}-${String(index + 1).padStart(2, '0')}`
/** Whether any day of the month may be picked. */
const monthAllowed = (fullYear: number, index: number) =>
  (!props.min || monthKey(fullYear, index) >= props.min.slice(0, 7)) && (!props.max || monthKey(fullYear, index) <= props.max.slice(0, 7))
const yearAllowed = (fullYear: number) =>
  (!props.min || fullYear >= Number(props.min.slice(0, 4))) && (!props.max || fullYear <= Number(props.max.slice(0, 4)))

function clamp(day: string) {
  if (props.min && day < props.min) return props.min
  if (props.max && day > props.max) return props.max
  return day
}

/** Focuses what [selector] names once shown; named only then, as the month may change meanwhile. */
async function focusIn(selector: () => string) {
  await nextTick()
  panel.value?.querySelector<HTMLElement>(selector())?.focus()
}

async function moveTo(day: string, focus = true) {
  focused.value = clamp(day)
  if (focus) await focusIn(() => `[data-calendar-day="${focused.value}"]`)
}

function shiftDays(count: number) {
  const day = parse(focused.value)
  day.setDate(day.getDate() + count)
  return todayIso(day)
}

/** The same day in another month, or that month's last day if it is shorter. */
function shiftMonths(count: number) {
  const day = parse(focused.value)
  const target = new Date(day.getFullYear(), day.getMonth() + count, 1)
  const last = new Date(target.getFullYear(), target.getMonth() + 1, 0).getDate()
  target.setDate(Math.min(day.getDate(), last))
  return todayIso(target)
}

/** The focused day in the given month, which is where the days of that month open. */
function inMonth(fullYear: number, index: number) {
  return shiftMonths((fullYear - year.value) * 12 + index - month.value.getMonth())
}

function keydown(event: KeyboardEvent) {
  const moves: Record<string, () => string> = {
    ArrowLeft: () => shiftDays(-1),
    ArrowRight: () => shiftDays(1),
    ArrowUp: () => shiftDays(-7),
    ArrowDown: () => shiftDays(7),
    PageUp: () => shiftMonths(event.shiftKey ? -12 : -1),
    PageDown: () => shiftMonths(event.shiftKey ? 12 : 1),
  }
  const move = moves[event.key]
  if (!move) return
  event.preventDefault()
  void moveTo(move())
}

/** The arrow keys in the months and years, three to a row. */
function gridKeydown(event: KeyboardEvent, step: (count: number) => void) {
  const counts: Record<string, number> = { ArrowLeft: -1, ArrowRight: 1, ArrowUp: -3, ArrowDown: 3 }
  const count = counts[event.key]
  if (count == null) return
  event.preventDefault()
  step(count)
}

function pick(day: string) {
  if (allowed(day)) emit('pick', day)
}

async function showMonths() {
  view.value = 'months'
  await focusIn(() => `[data-calendar-pick-month="${month.value.getMonth()}"]`)
}

async function showYears() {
  firstYear.value = year.value - (year.value % YEARS)
  view.value = 'years'
  await focusIn(() => `[data-calendar-pick-year="${year.value}"]`)
}

async function pickMonth(index: number) {
  if (!monthAllowed(year.value, index)) return
  view.value = 'days'
  await moveTo(inMonth(year.value, index))
}

async function pickYear(fullYear: number) {
  if (!yearAllowed(fullYear)) return
  focused.value = clamp(inMonth(fullYear, month.value.getMonth()))
  await showMonths()
}

async function stepMonth(count: number) {
  const target = month.value.getMonth() + count
  focused.value = clamp(inMonth(year.value + Math.floor(target / 12), ((target % 12) + 12) % 12))
  await focusIn(() => `[data-calendar-pick-month="${month.value.getMonth()}"]`)
}

async function stepYear(count: number) {
  const target = year.value + count
  if (!yearAllowed(target)) return
  focused.value = clamp(inMonth(target, month.value.getMonth()))
  if (target < firstYear.value || target >= firstYear.value + YEARS) firstYear.value = target - (target % YEARS)
  await focusIn(() => `[data-calendar-pick-year="${target}"]`)
}

/** The months of another year; the day stays in the same month as far as allowed. */
function shiftYear(count: number) {
  focused.value = clamp(inMonth(year.value + count, month.value.getMonth()))
}

function place() {
  if (!props.anchor || !panel.value) return
  const target = props.anchor.getBoundingClientRect()
  const size = panel.value.getBoundingClientRect()
  const below = target.bottom + GAP
  const top = below + size.height <= window.innerHeight - MARGIN ? below : Math.max(MARGIN, target.top - GAP - size.height)
  const left = Math.min(Math.max(MARGIN, target.right - size.width), window.innerWidth - size.width - MARGIN)
  position.value = { top, left: Math.max(MARGIN, left) }
}

function outside(event: Event) {
  const target = event.target as Node
  if (panel.value?.contains(target) || props.anchor?.contains(target)) return
  emit('close')
}

/** Escape goes back from the years to the months and from the months to the days, then closes. */
function escape(event: KeyboardEvent) {
  if (event.key !== 'Escape') return
  event.stopPropagation()
  if (view.value === 'years') return void showMonths()
  if (view.value === 'months') {
    view.value = 'days'
    return void moveTo(focused.value)
  }
  emit('close')
  props.anchor?.focus()
}

onMounted(async () => {
  document.addEventListener('pointerdown', outside, true)
  window.addEventListener('resize', place)
  window.addEventListener('scroll', place, true)
  await nextTick()
  place()
  await moveTo(focused.value)
})
onBeforeUnmount(() => {
  document.removeEventListener('pointerdown', outside, true)
  window.removeEventListener('resize', place)
  window.removeEventListener('scroll', place, true)
})

const arrow = 'grid size-8 shrink-0 place-items-center text-muted-foreground transition hover:bg-foreground hover:text-background disabled:opacity-40 disabled:hover:bg-transparent disabled:hover:text-muted-foreground [&_svg]:size-4'
const heading = 'min-w-0 flex-1 truncate px-1 py-1 text-center font-bold transition hover:bg-foreground hover:text-background'
const choice = 'relative h-12 transition focus-visible:outline-2 focus-visible:outline-primary disabled:cursor-default disabled:opacity-30'
const chosen = 'bg-primary font-bold text-primary-foreground'
const choosable = 'hover:bg-foreground hover:text-background disabled:hover:bg-transparent disabled:hover:text-current'
</script>

<template>
  <Teleport to="body">
    <div
      ref="panel"
      role="dialog"
      :aria-label="t('calendar')"
      class="fixed z-[90] w-72 border bg-card p-3 text-sm text-card-foreground shadow-xl"
      :style="{ top: `${position.top}px`, left: `${position.left}px` }"
      data-calendar
      @keydown="escape"
    >
      <template v-if="view === 'days'">
        <div class="mb-2 flex items-center gap-0.5">
          <button type="button" :class="arrow" :aria-label="t('calendarPreviousYear')" :disabled="!yearAllowed(year - 1)" data-calendar-previous-year @click="shiftYear(-1)"><span class="flex -space-x-2.5"><ChevronDownIcon class="rotate-90" /><ChevronDownIcon class="rotate-90" /></span></button>
          <button type="button" :class="arrow" :aria-label="t('calendarPreviousMonth')" :disabled="Boolean(min) && shiftMonths(-1).slice(0, 7) < min!.slice(0, 7)" data-calendar-previous @click="moveTo(shiftMonths(-1), false)"><ChevronDownIcon class="rotate-90" /></button>
          <button type="button" :class="heading" :aria-label="t('calendarChooseMonth', { month: title })" aria-live="polite" data-calendar-month @click="showMonths">{{ title }}</button>
          <button type="button" :class="arrow" :aria-label="t('calendarNextMonth')" :disabled="Boolean(max) && shiftMonths(1).slice(0, 7) > max!.slice(0, 7)" data-calendar-next @click="moveTo(shiftMonths(1), false)"><ChevronDownIcon class="-rotate-90" /></button>
          <button type="button" :class="arrow" :aria-label="t('calendarNextYear')" :disabled="!yearAllowed(year + 1)" data-calendar-next-year @click="shiftYear(1)"><span class="flex -space-x-2.5"><ChevronDownIcon class="-rotate-90" /><ChevronDownIcon class="-rotate-90" /></span></button>
        </div>
        <div class="grid grid-cols-7 gap-0.5 text-center" role="grid" @keydown="keydown">
          <span v-for="weekday in weekdays" :key="weekday" class="pb-1 text-xs font-bold text-muted-foreground" role="columnheader" data-calendar-weekday>{{ weekday }}</span>
          <template v-for="(day, index) in days" :key="day ?? `lead-${index}`">
            <span v-if="!day" />
            <button
              v-else
              type="button"
              class="relative h-8 tabular-nums transition focus-visible:outline-2 focus-visible:outline-primary disabled:cursor-default disabled:opacity-30"
              :class="day === modelValue ? chosen : [choosable, { 'font-bold text-primary': day === today }]"
              :tabindex="day === focused ? 0 : -1"
              :aria-label="markedDays.has(day) ? `${fullDate(day)}, ${t('calendarMarked')}` : fullDate(day)"
              :aria-pressed="day === modelValue"
              :disabled="!allowed(day)"
              :data-calendar-day="day"
              @focus="focused = day"
              @click="pick(day)"
            >{{ Number(day.slice(8)) }}<span v-if="markedDays.has(day)" :class="dot" data-calendar-marked /></button>
          </template>
        </div>
      </template>

      <!-- The twelve months of the year, its year opening the years. -->
      <template v-else-if="view === 'months'">
        <div class="mb-2 flex items-center gap-0.5">
          <button type="button" :class="arrow" :aria-label="t('calendarPreviousYear')" :disabled="!yearAllowed(year - 1)" data-calendar-previous-year @click="shiftYear(-1)"><ChevronDownIcon class="rotate-90" /></button>
          <button type="button" :class="heading" class="tabular-nums" :aria-label="t('calendarChooseYear', { year })" aria-live="polite" data-calendar-year @click="showYears">{{ year }}</button>
          <button type="button" :class="arrow" :aria-label="t('calendarNextYear')" :disabled="!yearAllowed(year + 1)" data-calendar-next-year @click="shiftYear(1)"><ChevronDownIcon class="-rotate-90" /></button>
        </div>
        <div class="grid grid-cols-3 gap-1 text-center" role="grid" @keydown="gridKeydown($event, stepMonth)">
          <button
            v-for="option in months"
            :key="option.index"
            type="button"
            :class="[choice, modelValue?.startsWith(monthKey(year, option.index)) ? chosen : [choosable, { 'bg-muted': option.index === month.getMonth(), 'font-bold text-primary': today.startsWith(monthKey(year, option.index)) }]]"
            :tabindex="option.index === month.getMonth() ? 0 : -1"
            :aria-label="markedMonths.has(monthKey(year, option.index)) ? `${option.full}, ${t('calendarMarked')}` : option.full"
            :aria-current="option.index === month.getMonth() ? 'date' : undefined"
            :disabled="!monthAllowed(year, option.index)"
            :data-calendar-pick-month="option.index"
            @click="pickMonth(option.index)"
          >{{ option.name }}<span v-if="markedMonths.has(monthKey(year, option.index))" :class="dot" data-calendar-marked /></button>
        </div>
      </template>

      <!-- Twelve years at a time. -->
      <template v-else>
        <div class="mb-2 flex items-center gap-0.5">
          <button type="button" :class="arrow" :aria-label="t('calendarPreviousYears')" :disabled="!yearAllowed(firstYear - 1)" data-calendar-previous-years @click="firstYear -= YEARS"><ChevronDownIcon class="rotate-90" /></button>
          <span class="min-w-0 flex-1 text-center font-bold tabular-nums" aria-live="polite" data-calendar-years>{{ firstYear }}–{{ firstYear + YEARS - 1 }}</span>
          <button type="button" :class="arrow" :aria-label="t('calendarNextYears')" :disabled="!yearAllowed(firstYear + YEARS)" data-calendar-next-years @click="firstYear += YEARS"><ChevronDownIcon class="-rotate-90" /></button>
        </div>
        <div class="grid grid-cols-3 gap-1 text-center tabular-nums" role="grid" @keydown="gridKeydown($event, stepYear)">
          <button
            v-for="option in years"
            :key="option"
            type="button"
            :class="[choice, modelValue?.startsWith(String(option).padStart(4, '0') + '-') ? chosen : [choosable, { 'bg-muted': option === year, 'font-bold text-primary': String(option) === today.slice(0, 4) }]]"
            :tabindex="option === year || (!years.includes(year) && option === firstYear) ? 0 : -1"
            :aria-current="option === year ? 'date' : undefined"
            :disabled="!yearAllowed(option)"
            :data-calendar-pick-year="option"
            @click="pickYear(option)"
          >{{ option }}<span v-if="markedYears.has(String(option).padStart(4, '0'))" :class="dot" data-calendar-marked /></button>
        </div>
      </template>

      <div class="mt-2 flex items-center justify-end gap-3">
        <button v-if="partial && view === 'days'" type="button" class="mr-auto text-xs font-bold text-primary underline-offset-2 hover:underline" data-calendar-whole-month @click="emit('pickPartial', `${monthKey(year, month.getMonth())}-01`, 'MONTH')">{{ title }}</button>
        <button v-else-if="partial && view === 'months'" type="button" class="mr-auto text-xs font-bold text-primary underline-offset-2 hover:underline" data-calendar-whole-year @click="emit('pickPartial', `${String(year).padStart(4, '0')}-01-01`, 'YEAR')">{{ year }}</button>
        <button v-if="allowed(today)" type="button" class="text-xs font-bold text-primary underline-offset-2 hover:underline" data-calendar-today @click="pick(today)">{{ t('quickDateToday') }}</button>
      </div>
    </div>
  </Teleport>
</template>
