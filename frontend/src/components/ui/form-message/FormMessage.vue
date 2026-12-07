<script setup lang="ts">
/**
 * An error shown right next to the form or action it belongs to. Confirmations that something was
 * saved appear elsewhere, all in one place: see useNotice.
 */
defineProps<{ error?: string }>()
</script>

<template>
  <p
    v-if="error"
    role="alert"
    class="m-0 rounded-xl border border-red-200 bg-red-50 px-3 py-2 text-sm text-red-800 dark:border-red-900 dark:bg-red-950/40 dark:text-red-200"
  >{{ error }}</p>
</template>
