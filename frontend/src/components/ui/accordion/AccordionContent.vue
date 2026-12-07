<script setup lang="ts">
import type { HTMLAttributes } from 'vue'
import { AccordionContent, type AccordionContentProps } from 'reka-ui'
import { cn } from '@/lib/utils'

const props = defineProps<AccordionContentProps & { class?: HTMLAttributes['class'] }>()
</script>

<template>
  <AccordionContent v-bind="props" class="accordion-content overflow-hidden">
    <div :class="cn('border-t px-5 py-5 sm:px-6', props.class)"><slot /></div>
  </AccordionContent>
</template>
