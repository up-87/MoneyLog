<script setup lang="ts">
import { computed, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { useMoney } from '../../composables/useMoney'
import { categoryName, chartColor, foldParts, formatMoney, sum, type CategoryTotal, type Part } from '../../lib/money'

/**
 * Where the money went: a ring of the categories, largest first, the smallest folded into "other" so
 * no colour stands for two. Given [available], the whole ring is what the account had, and the
 * spending fills its share of it; what is left stays an empty track. Beside it, the legend names
 * each part with its amount and share, so the colour is never the only cue and the numbers can be read
 * without hovering. [select] tells which part was chosen, e.g. to show its entries.
 */
const props = defineProps<{
  totals: CategoryTotal[]
  currency: string
  available?: number | null
  /** Hides the legend, for a glance. */
  compact?: boolean
}>()
const emit = defineEmits<{ select: [categoryId: string | null | undefined] }>()
const { t, locale } = useI18n()
const { categoryById } = useMoney()
const active = ref<string>()

const parts = computed(() => foldParts(props.totals))
const spent = computed(() => sum(parts.value.map(part => part.amount)))
/** The ring's whole: what was available, or what was spent if that was more, or if nothing is known. */
const whole = computed(() => Math.max(props.available ?? 0, spent.value))
const left = computed(() => props.available != null ? sum([props.available, -spent.value]) : undefined)

const R = 80
const WIDTH = 26
/** The parts as arcs: each from where the last ended, clockwise from the top. */
const arcs = computed(() => {
  let start = 0
  return parts.value.map(part => {
    const share = whole.value ? part.amount / whole.value : 0
    const arc = { part, start, end: start + share }
    start += share
    return arc
  })
})

function point(fraction: number, radius: number) {
  const angle = fraction * 2 * Math.PI - Math.PI / 2
  return `${100 + radius * Math.cos(angle)} ${100 + radius * Math.sin(angle)}`
}

/** A ring segment from [start] to [end], fractions of the whole circle. */
function path(start: number, end: number): string {
  const outer = R + WIDTH / 2
  const inner = R - WIDTH / 2
  // A whole ring has no ends: its outer and inner circle, each of two half arcs, the inner cut out
  // (fill-rule evenodd), so no seams show where halves would meet.
  if (end - start >= 0.9999) {
    const circle = (radius: number) => `M ${point(0, radius)} A ${radius} ${radius} 0 1 1 ${point(0.5, radius)} A ${radius} ${radius} 0 1 1 ${point(0, radius)} Z`
    return `${circle(outer)} ${circle(inner)}`
  }
  const large = end - start > 0.5 ? 1 : 0
  return `M ${point(start, outer)} A ${outer} ${outer} 0 ${large} 1 ${point(end, outer)} L ${point(end, inner)} A ${inner} ${inner} 0 ${large} 0 ${point(start, inner)} Z`
}

function label(part: Part) {
  if (part.key === 'rest') return t('money.otherCategories')
  return part.categoryId ? categoryName(categoryById.value.get(part.categoryId), t) : t('money.uncategorized')
}

function color(part: Part) {
  if (part.key === 'rest' || !part.categoryId) return chartColor('gray')
  return chartColor(categoryById.value.get(part.categoryId)?.color)
}

const money = (amount: number) => formatMoney(amount, props.currency, locale.value)
const percent = (amount: number, of: number) => of ? new Intl.NumberFormat(locale.value, { style: 'percent', maximumFractionDigits: 0 }).format(amount / of) : ''
const activePart = computed(() => parts.value.find(part => part.key === active.value))
</script>

<template>
  <figure class="m-0 grid items-center gap-6" :class="compact ? '' : 'sm:grid-cols-[minmax(0,15rem)_1fr]'" :aria-label="t('money.donutLabel')" data-category-donut>
    <div class="relative mx-auto aspect-square w-full max-w-60">
      <svg viewBox="0 0 200 200" class="block size-full" role="img" :aria-label="t('money.donutSummary', { spent: money(spent) })">
        <!-- The track: what was available and is left, or the empty ring. -->
        <circle cx="100" cy="100" :r="R" fill="none" class="stroke-muted" :stroke-width="WIDTH" />
        <path
          v-for="arc in arcs"
          :key="arc.part.key"
          :d="path(arc.start, arc.end)"
          :fill="color(arc.part)"
          fill-rule="evenodd"
          class="cursor-pointer stroke-card transition-opacity outline-none"
          stroke-width="2"
          :class="active && active !== arc.part.key ? 'opacity-35' : ''"
          tabindex="0"
          :aria-label="`${label(arc.part)}: ${money(arc.part.amount)}`"
          :data-slice="arc.part.key"
          @mouseenter="active = arc.part.key"
          @mouseleave="active = undefined"
          @focus="active = arc.part.key"
          @blur="active = undefined"
          @click="emit('select', arc.part.key === 'rest' ? undefined : arc.part.categoryId ?? null)"
        />
      </svg>
      <!-- The centre: the part hovered, else the total and, against what was available, what is left. -->
      <div class="pointer-events-none absolute inset-0 grid place-content-center px-10 text-center">
        <template v-if="activePart">
          <span class="truncate text-xs font-bold text-muted-foreground">{{ label(activePart) }}</span>
          <strong class="text-xl font-black tabular-nums">{{ money(activePart.amount) }}</strong>
          <span class="text-xs text-muted-foreground tabular-nums">{{ percent(activePart.amount, spent) }}</span>
        </template>
        <template v-else>
          <span class="text-xs font-bold text-muted-foreground">{{ t('money.spent') }}</span>
          <strong class="text-xl font-black tabular-nums" data-donut-total>{{ money(spent) }}</strong>
          <span v-if="left != null" class="text-xs tabular-nums" :class="left < 0 ? 'font-bold text-destructive' : 'text-muted-foreground'" data-donut-left>
            {{ left < 0 ? t('money.over', { amount: money(-left) }) : t('money.left', { amount: money(left) }) }}
          </span>
        </template>
      </div>
    </div>
    <!-- The legend is the table view: every part named, with its amount and share. -->
    <figcaption v-if="!compact">
      <p v-if="!parts.length" class="m-0 text-sm text-muted-foreground">{{ t('money.nothingSpent') }}</p>
      <ol v-else class="m-0 grid list-none gap-0.5 p-0" data-donut-legend>
        <li v-for="part in parts" :key="part.key">
          <button
            type="button"
            class="grid w-full grid-cols-[auto_1fr_auto_3rem] items-center gap-3 px-2 py-1.5 text-left text-sm transition hover:bg-muted"
            :class="active === part.key ? 'bg-muted' : ''"
            :data-legend="part.key"
            @mouseenter="active = part.key"
            @mouseleave="active = undefined"
            @click="emit('select', part.key === 'rest' ? undefined : part.categoryId ?? null)"
          >
            <span class="size-3 rounded-[2px]" :style="{ background: color(part) }" aria-hidden="true" />
            <span class="truncate font-bold">{{ label(part) }}</span>
            <span class="font-bold tabular-nums">{{ money(part.amount) }}</span>
            <span class="text-right text-muted-foreground tabular-nums">{{ percent(part.amount, spent) }}</span>
          </button>
        </li>
      </ol>
    </figcaption>
  </figure>
</template>
