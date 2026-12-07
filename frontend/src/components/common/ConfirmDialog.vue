<script setup lang="ts">
import { ConfirmDialog } from '@up-87/loglib'
import { Button } from '../ui/button'
import { FormMessage } from '../ui/form-message'

defineProps<{
  title: string
  description: string
  confirmLabel: string
  cancelLabel: string
  busy?: boolean
  /** Why the confirmed action failed, shown inside the dialog. */
  error?: string
}>()
const emit = defineEmits<{ confirm: []; cancel: [] }>()
</script>

<template>
  <ConfirmDialog :title="title" :description="description" :confirm-label="confirmLabel" :cancel-label="cancelLabel"
    :busy="busy" :error="error" :button="Button" :form-message="FormMessage"
    @confirm="emit('confirm')" @cancel="emit('cancel')">
    <slot />
  </ConfirmDialog>
</template>
