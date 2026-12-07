<script setup lang="ts">
import { nextTick } from 'vue'
import { useI18n } from 'vue-i18n'
import { createRatingValues, nextRatingValue } from '@up-87/loglib'

const rating = defineModel<number | null>({ default: null })
const { t } = useI18n()
const ratingValues = createRatingValues(10, 0.5)
const halfStars = ratingValues.slice(1).map((value, index) => ({ value, side: index % 2 === 0 ? 'left' : 'right' }))

function keydown(event: KeyboardEvent, point: number) {
  const next = nextRatingValue(point, event.key, ratingValues)
  if (next !== undefined) {
    event.preventDefault()
    rating.value = next
    const group = (event.currentTarget as HTMLElement).closest('[data-star-rating]')
    void nextTick(() => group?.querySelector<HTMLElement>(`[data-rating="${next}"]`)?.focus())
  }
}
</script>

<template>
  <div class="grid gap-1" role="radiogroup" :aria-label="t('coasters.rating.label')" data-star-rating>
    <div class="flex items-center">
      <button
        type="button"
        role="radio"
        class="mr-1 rounded px-1 text-xs font-bold hover:bg-muted focus-visible:outline-2 focus-visible:outline-primary"
        :aria-label="t('coasters.rating.value', { value: 0 })"
        :aria-checked="rating === 0"
        :tabindex="rating === 0 ? 0 : -1"
        data-rating="0"
        @click="rating = 0"
        @keydown="keydown($event, 0)"
      >0</button>
      <button
        v-for="star in halfStars"
        :key="star.value"
        type="button"
        role="radio"
        class="rating-half focus-visible:z-10 focus-visible:outline-2 focus-visible:outline-primary"
        :class="star.side"
        :aria-label="t('coasters.rating.value', { value: star.value })"
        :aria-checked="rating === star.value"
        :tabindex="rating === star.value || (rating === null && star.value === 0.5) ? 0 : -1"
        :data-rating="star.value"
        @click="rating = star.value"
        @keydown="keydown($event, star.value)"
      >
        <span class="rating-star" :class="{ selected: rating !== null && rating >= star.value }">{{ rating !== null && rating >= star.value ? '★' : '☆' }}</span>
      </button>
    </div>
    <div class="flex items-center justify-between gap-3 text-xs">
      <span class="font-bold tabular-nums" aria-live="polite">{{ rating === null ? t('coasters.rating.notRated') : t('coasters.rating.value', { value: rating }) }}</span>
      <button v-if="rating !== null" type="button" class="font-bold text-primary hover:underline" data-clear-rating @click="rating = null">{{ t('coasters.rating.clear') }}</button>
    </div>
  </div>
</template>

<style scoped>
.rating-half {
  position: relative;
  display: inline-block;
  width: 0.65rem;
  height: 1.8rem;
  overflow: hidden;
  color: #a16207;
}

.rating-star {
  position: absolute;
  top: 0;
  left: 0;
  width: 1.3rem;
  font-size: 1.4rem;
  line-height: 1.8rem;
}

.rating-half.right .rating-star {
  left: -0.65rem;
}

.rating-star.selected {
  color: #eab308;
}
</style>