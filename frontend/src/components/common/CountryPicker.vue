<script setup lang="ts">
import { computed, nextTick, ref, useId, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import ChevronDownIcon from '../ui/icons/ChevronDownIcon.vue'
import { countryName, countryOptions, filterCountries } from '../../lib/countries'

/** A drop-down of every country; typing narrows it down. `noneLabel` names the choice of no country. */
const props = defineProps<{ id?: string; noneLabel: string }>()
const country = defineModel<string | undefined>()
const { t, locale } = useI18n()
const listId = useId()
const input = ref<HTMLInputElement>()
const list = ref<HTMLElement>()
const open = ref(false)
const text = ref('')
/** Whether the text is what the user typed rather than the name of the chosen country. */
const filtering = ref(false)
const active = ref(0)

const options = computed(() => countryOptions(locale.value))
const matches = computed(() => filtering.value ? filterCountries(options.value, text.value) : options.value)
const rows = computed(() => !filtering.value || !text.value.trim()
  ? [{ code: '', name: props.noneLabel }, ...matches.value]
  : matches.value)
const optionId = (code: string) => `${listId}-${code || 'none'}`

function showChosen() {
  filtering.value = false
  text.value = country.value ? countryName(country.value, locale.value) : ''
}

watch([country, locale], () => {
  if (!filtering.value) showChosen()
}, { immediate: true })

function reveal() {
  nextTick(() => list.value?.querySelector('[role="option"].bg-muted')?.scrollIntoView?.({ block: 'nearest' }))
}

function show() {
  if (open.value) return
  open.value = true
  active.value = Math.max(0, rows.value.findIndex(row => row.code === (country.value ?? '')))
  reveal()
  // Typing replaces the chosen name instead of adding to it.
  input.value?.select()
}

function typed(event: Event) {
  text.value = (event.target as HTMLInputElement).value
  filtering.value = true
  open.value = true
  active.value = 0
  reveal()
}

function choose(code: string) {
  country.value = code || undefined
  open.value = false
  showChosen()
}

function move(step: number) {
  if (!open.value) return show()
  if (!rows.value.length) return
  active.value = (active.value + step + rows.value.length) % rows.value.length
  reveal()
}

function enter(event: KeyboardEvent) {
  // With the list closed, Enter saves the form as in any other field.
  if (!open.value) return
  event.preventDefault()
  const row = rows.value[active.value]
  if (row) choose(row.code)
}

function escape(event: KeyboardEvent) {
  if (!open.value) return
  event.preventDefault()
  event.stopPropagation()
  open.value = false
  showChosen()
}

/** Leaving the field takes what can only mean one country, also on the way to the save button. */
function leave() {
  if (filtering.value) {
    if (!text.value.trim()) country.value = undefined
    else if (matches.value.length === 1) country.value = matches.value[0].code
  }
  open.value = false
  showChosen()
}
</script>

<template>
  <div class="relative font-normal" data-country-picker>
    <input
      :id="id"
      ref="input"
      :value="text"
      type="text"
      role="combobox"
      autocomplete="off"
      aria-autocomplete="list"
      :aria-expanded="open"
      :aria-controls="listId"
      :aria-activedescendant="open && rows[active] ? optionId(rows[active].code) : undefined"
      :placeholder="noneLabel"
      class="h-10 w-full rounded-md border bg-background pr-9 pl-3 text-sm text-foreground outline-none placeholder:text-muted-foreground focus-visible:ring-2 focus-visible:ring-ring focus-visible:ring-offset-2 focus-visible:ring-offset-background"
      @focus="show"
      @click="show"
      @input="typed"
      @blur="leave"
      @keydown.down.prevent="move(1)"
      @keydown.up.prevent="move(-1)"
      @keydown.enter="enter"
      @keydown.esc="escape"
    >
    <ChevronDownIcon class="pointer-events-none absolute top-3 right-3 size-4 text-muted-foreground transition-transform" :class="{ 'rotate-180': open }" />
    <div
      v-show="open"
      :id="listId"
      ref="list"
      role="listbox"
      :aria-label="t('country')"
      class="absolute z-30 mt-1 max-h-64 w-full overflow-y-auto rounded-xl border bg-card p-1 text-card-foreground shadow-xl"
    >
      <template v-if="open">
        <button
          v-for="(row, index) in rows"
          :id="optionId(row.code)"
          :key="row.code"
          type="button"
          tabindex="-1"
          role="option"
          class="block w-full rounded-lg px-3 py-2 text-left text-sm hover:bg-muted"
          :class="{ 'bg-muted': index === active, 'font-bold': row.code === (country ?? '') }"
          :aria-selected="row.code === (country ?? '')"
          :data-country="row.code"
          @mousedown.prevent
          @click="choose(row.code)"
        >{{ row.name }}</button>
        <p v-if="!rows.length" class="m-0 px-3 py-2 text-sm text-muted-foreground">{{ t('countryNoMatch') }}</p>
      </template>
    </div>
  </div>
</template>
