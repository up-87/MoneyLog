<script setup lang="ts">
import { computed, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { useMoney } from '../../composables/useMoney'
import { categoryName, chartColor, foldParts, formatMoney, type CategoryTotal, type Part } from '../../lib/money'

/** A bar: a day or a month, with what was spent per category. */
export interface Bar {
  key: string
  /** Its full name, for the tooltip and screen readers, e.g. "Monday, 3 March". */
  label: string
  /** Its name under the bar, e.g. "Mon" or "3"; [hideTickOnPhones] leaves it out there, so they do not crowd. */
  tick: string
  hideTickOnPhones?: boolean
  totals: CategoryTotal[]
  total: number
  /** Today or this month, whose name stands out. */
  current?: boolean
}

/**
 * What was spent per day or month: a bar each, stacked by category in the order of the period's
 * largest categories, on one axis of money. Hovering or focusing a bar names its parts; the period's
 * smaller categories fold into "other", as in the ring. [compact] leaves out the axis, for a glance.
 */
const props = defineProps<{ bars: Bar[]; currency: string; compact?: boolean }>()
const emit = defineEmits<{ select: [key: string] }>()
const { t, locale } = useI18n()
const { categoryById } = useMoney()
const active = ref<string>()

/** The categories of the whole period, largest first; the rest of each bar is "other". */
const order = computed(() => {
  const all = new Map<string, CategoryTotal>()
  for (const bar of props.bars) {
    for (const total of bar.totals) {
      const key = total.categoryId ?? 'none'
      const sum = all.get(key)
      all.set(key, { categoryId: total.categoryId, amount: (sum?.amount ?? 0) + total.amount, entries: 0 })
    }
  }
  return foldParts([...all.values()]).map(part => part.key)
})

function parts(bar: Bar): Part[] {
  const kept: Part[] = []
  let rest = 0
  for (const total of bar.totals) {
    const key = total.categoryId ?? 'none'
    if (total.amount <= 0) continue
    if (order.value.includes(key)) kept.push({ key, categoryId: total.categoryId, amount: total.amount })
    else rest += total.amount
  }
  kept.sort((a, b) => order.value.indexOf(a.key) - order.value.indexOf(b.key))
  return rest > 0 ? [...kept, { key: 'rest', amount: rest }] : kept
}

/** The axis tops out at a round step above the largest bar. */
const top = computed(() => {
  const largest = Math.max(...props.bars.map(bar => bar.total), 0)
  if (!largest) return 10
  const magnitude = 10 ** Math.floor(Math.log10(largest))
  const step = [1, 2, 2.5, 5, 10].map(factor => factor * magnitude).find(step => largest / step <= 4)!
  return Math.ceil(largest / step) * step
})
const ticks = computed(() => [0, 0.25, 0.5, 0.75, 1].map(share => share * top.value))

function name(part: Part) {
  if (part.key === 'rest') return t('money.otherCategories')
  return part.categoryId ? categoryName(categoryById.value.get(part.categoryId), t) : t('money.uncategorized')
}
function color(part: Part) {
  return part.key === 'rest' || !part.categoryId ? chartColor('gray') : chartColor(categoryById.value.get(part.categoryId)?.color)
}
const money = (amount: number) => formatMoney(amount, props.currency, locale.value)
const axisMoney = (amount: number) => formatMoney(amount, props.currency, locale.value, { compact: true })

function summary(bar: Bar) {
  if (!bar.total) return `${bar.label}: ${t('money.nothingSpent')}`
  return `${bar.label}: ${money(bar.total)} (${parts(bar).map(part => `${name(part)} ${money(part.amount)}`).join(', ')})`
}
</script>

<template>
  <figure class="m-0 grid gap-3" :aria-label="t('money.barsLabel')" data-spending-bars>
    <div class="relative grid grid-cols-[auto_1fr] gap-2" :class="compact ? 'h-24' : 'h-56'">
      <!-- The axis: money, recessive. -->
      <div v-if="!compact" class="relative w-12 text-right text-[11px] text-muted-foreground tabular-nums" aria-hidden="true">
        <span v-for="tick in ticks" :key="tick" class="absolute right-0 -translate-y-1/2" :style="{ bottom: `calc(${tick / top} * (100% - 1.5rem) + 1.5rem)` }">{{ axisMoney(tick) }}</span>
      </div>
      <div v-else />
      <div class="relative grid" :class="[compact ? 'pb-4' : 'pb-6', bars.length > 12 ? 'gap-[2px] sm:gap-1' : 'gap-1.5 sm:gap-3']" :style="{ gridTemplateColumns: `repeat(${bars.length}, minmax(0, 1fr))` }">
        <div v-if="!compact" class="pointer-events-none absolute inset-x-0 top-0 bottom-6" aria-hidden="true">
          <div v-for="tick in ticks" :key="tick" class="absolute inset-x-0 border-t" :class="tick ? 'border-border/50' : 'border-border'" :style="{ bottom: `${(tick / top) * 100}%` }" />
        </div>
        <component
          :is="compact ? 'span' : 'button'"
          v-for="bar in bars"
          :key="bar.key"
          :type="compact ? undefined : 'button'"
          class="group relative flex h-full flex-col items-center justify-end outline-none"
          :aria-label="summary(bar)"
          :data-bar="bar.key"
          @mouseenter="active = bar.key"
          @mouseleave="active = undefined"
          @focus="active = bar.key"
          @blur="active = undefined"
          @click="emit('select', bar.key)"
        >
          <!-- The hit target is the whole column; the bar is the stack within it. -->
          <span class="flex w-full max-w-10 flex-col-reverse gap-[2px]" :style="{ height: `${(bar.total / top) * 100}%` }">
            <span
              v-for="(part, index) in parts(bar)"
              :key="part.key"
              class="w-full transition-opacity"
              :class="[index === parts(bar).length - 1 ? 'rounded-t-[4px]' : '', active && active !== bar.key ? 'opacity-40' : '']"
              :style="{ flexGrow: part.amount, flexBasis: 0, minHeight: '3px', background: color(part) }"
              :data-bar-part="part.key"
            />
          </span>
          <span
            class="absolute -bottom-0.5 translate-y-full text-[11px] font-bold whitespace-nowrap"
            :class="[bar.current ? 'text-primary' : 'text-muted-foreground', bar.hideTickOnPhones ? 'max-sm:hidden' : '']"
          >{{ bar.tick }}</span>
          <!-- The bar's parts, named, while it is hovered or focused. -->
          <span
            v-if="active === bar.key && !compact"
            class="pointer-events-none absolute bottom-full z-10 mb-2 grid w-max min-w-40 gap-1 border bg-card px-3 py-2 text-left text-xs text-foreground shadow-lg"
            role="tooltip"
            data-bar-tooltip
          >
            <strong class="text-sm">{{ bar.label }} · {{ bar.total ? money(bar.total) : t('money.nothingSpent') }}</strong>
            <span v-for="part in parts(bar)" :key="part.key" class="flex items-center gap-2">
              <span class="size-2.5 shrink-0 rounded-[2px]" :style="{ background: color(part) }" />
              <span class="flex-1">{{ name(part) }}</span>
              <span class="font-bold tabular-nums">{{ money(part.amount) }}</span>
            </span>
          </span>
        </component>
      </div>
    </div>
  </figure>
</template>
