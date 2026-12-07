<script setup lang="ts">
import { LocalizedDateInput } from '@up-87/loglib'
import { useI18n } from 'vue-i18n'
import { vTooltip } from '../../directives/tooltip'
import DateCalendar from './DateCalendar.vue'

defineOptions({ inheritAttrs: false })
const props = defineProps<{ modelValue?: string; locale: string; min?: string; max?: string }>()
defineEmits<{ 'update:modelValue': [value: string | undefined] }>()
const { t } = useI18n()

function translate(key: string, values: Record<string, unknown> = {}, options?: { locale: string }) {
  return t(key, values, { locale: options?.locale ?? props.locale })
}
</script>

<template>
  <LocalizedDateInput v-bind="$attrs" :model-value="modelValue" :locale="locale" :min="min" :max="max" :translate="translate" :tooltip="vTooltip" :calendar="DateCalendar" @update:model-value="$emit('update:modelValue', $event)" />
</template>