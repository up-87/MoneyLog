<script setup lang="ts">
import { flagOf } from '../../i18n'

/** The flag of a language, from its folder; a language without one shows its code. */
defineProps<{ locale: string }>()
</script>

<template>
  <img v-if="flagOf(locale)" :src="flagOf(locale)" alt="" class="h-4 w-6 shrink-0 overflow-hidden rounded-[2px] object-cover shadow-sm" aria-hidden="true" :data-flag="locale">
  <span v-else class="grid h-4 w-6 shrink-0 place-items-center rounded-[2px] bg-muted text-[0.6rem] font-black uppercase shadow-sm" aria-hidden="true" :data-flag="locale">{{ locale }}</span>
</template>
