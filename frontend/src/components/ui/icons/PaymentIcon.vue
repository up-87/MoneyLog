<script setup lang="ts">
import type { Payment } from '../../../lib/money'

/** How it was paid, each way its own sign; a wallet while that is not said. */
defineProps<{ payment?: Payment | '' | null }>()
</script>

<template>
  <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
    <!-- A card with its stripe. -->
    <template v-if="payment === 'CARD'">
      <rect x="2.5" y="5.5" width="19" height="13" rx="1.5" />
      <path d="M2.5 10h19M6.5 14.5h3" />
    </template>
    <!-- A bank note and a coin. -->
    <template v-else-if="payment === 'CASH'">
      <rect x="2.5" y="6.5" width="19" height="11" rx="1.5" />
      <circle cx="12" cy="12" r="2.5" />
      <path d="M6 9.5v5M18 9.5v5" />
    </template>
    <!-- Arrows from one account to another. -->
    <template v-else-if="payment === 'TRANSFER'">
      <path d="M16.5 3.5 20 7l-3.5 3.5M20 7H6" />
      <path d="M7.5 13.5 4 17l3.5 3.5M4 17h14" />
    </template>
    <!-- A bank, which takes it by itself. -->
    <template v-else-if="payment === 'DIRECT_DEBIT'">
      <path d="M3.5 9.5 12 4l8.5 5.5Z" />
      <path d="M5.5 10v7M10 10v7M14 10v7M18.5 10v7M3.5 20h17" />
    </template>
    <!-- Some other way: three dots. -->
    <template v-else-if="payment === 'OTHER'">
      <circle cx="6" cy="12" r="1" />
      <circle cx="12" cy="12" r="1" />
      <circle cx="18" cy="12" r="1" />
    </template>
    <!-- A wallet. -->
    <template v-else>
      <path d="M19.5 7.5V6A1.5 1.5 0 0 0 18 4.5H5.5a2 2 0 0 0 0 4h14A1.5 1.5 0 0 1 21 10v8a1.5 1.5 0 0 1-1.5 1.5h-14a2 2 0 0 1-2-2v-11" />
      <path d="M16.5 14h.01" />
    </template>
  </svg>
</template>
