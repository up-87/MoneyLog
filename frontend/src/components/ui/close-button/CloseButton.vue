<script setup lang="ts">
import type { HTMLAttributes } from 'vue'
import { useI18n } from 'vue-i18n'
import { cn } from '@/lib/utils'
import CloseIcon from '../icons/CloseIcon.vue'

/** The × that closes a banner or an overlay, named "Close" for screen readers; a size given wins over its own. */
const props = defineProps<{ class?: HTMLAttributes['class'] }>()
const { t } = useI18n()
</script>

<template>
  <button
    type="button"
    :class="cn('grid size-9 shrink-0 place-items-center text-muted-foreground transition hover:bg-foreground hover:text-background focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-ring', props.class)"
    :aria-label="t('close')"
    data-close
  >
    <CloseIcon class="size-5" />
  </button>
</template>
