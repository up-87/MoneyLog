<script setup lang="ts">
import type { HTMLAttributes } from 'vue'
import { AccordionHeader, AccordionTrigger, type AccordionTriggerProps } from 'reka-ui'
import { cn } from '@/lib/utils'

const props = defineProps<AccordionTriggerProps & { class?: HTMLAttributes['class'] }>()
</script>

<template>
  <AccordionHeader as="h2" class="m-0 flex">
    <AccordionTrigger
      v-bind="props"
      :class="cn(
        'group flex flex-1 items-center justify-between gap-4 px-5 py-4 text-left text-lg font-black transition-colors hover:bg-muted/50 focus-visible:outline-2 focus-visible:outline-offset-[-2px] focus-visible:outline-primary sm:px-6',
        props.class,
      )"
    >
      <span class="grid gap-0.5"><slot /></span>
      <svg
        aria-hidden="true"
        viewBox="0 0 24 24"
        class="size-5 shrink-0 text-muted-foreground transition-transform duration-200 group-data-[state=open]:rotate-180"
        fill="none"
        stroke="currentColor"
        stroke-width="2"
        stroke-linecap="round"
        stroke-linejoin="round"
      ><path d="m6 9 6 6 6-6" /></svg>
    </AccordionTrigger>
  </AccordionHeader>
</template>
