<script setup lang="ts">
import { CloseButton } from '../close-button'

/** A notice across the page: an accent bar on the left, an optional eyebrow and an × to close it. */
defineProps<{ eyebrow?: string }>()
const emit = defineEmits<{ close: [] }>()
</script>

<template>
  <section class="relative overflow-hidden border border-l-8 border-l-primary bg-card px-6 py-12 pr-14 text-card-foreground sm:px-12" data-banner>
    <CloseButton class="absolute top-3 right-3" data-banner-close @click="emit('close')" />
    <div class="max-w-2xl">
      <p v-if="eyebrow" class="mb-2 text-xs font-black tracking-[.16em] text-primary uppercase">{{ eyebrow }}</p>
      <slot />
    </div>
  </section>
</template>
