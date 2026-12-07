<script setup lang="ts">
import { vTooltip } from '../../directives/tooltip'
import { useI18n } from 'vue-i18n'

/**
 * A thin bar for how far one got. [label] is read out and named on hover; a [muted] bar is an
 * estimate, e.g. the time played against how long a game usually takes.
 */
withDefaults(defineProps<{ percent: number; label?: string; muted?: boolean; size?: 'xs' | 'sm' | 'md' }>(), { size: 'sm' })
const { t } = useI18n()
</script>

<template>
  <span
    class="block overflow-hidden bg-muted"
    :class="{ 'h-1': size === 'xs', 'h-1.5': size === 'sm', 'h-2': size === 'md' }"
    role="progressbar"
    :aria-valuenow="Math.round(percent)"
    aria-valuemin="0"
    aria-valuemax="100"
    :aria-label="t('progressBarLabel')"
    :aria-valuetext="label"
    v-tooltip="label"
    data-progress-bar
  ><span class="block h-full bg-primary transition-[width]" :class="{ 'opacity-50': muted }" :style="{ width: `${Math.min(100, Math.max(0, percent))}%` }" /></span>
</template>
