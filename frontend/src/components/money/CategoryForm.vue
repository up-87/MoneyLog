<script setup lang="ts">
import { useI18n } from 'vue-i18n'
import { categoryColors, chartColor, type CategoryColor, type MoneyKind } from '../../lib/money'
import { vTooltip } from '../../directives/tooltip'
import { Button } from '../ui/button'
import { Input } from '../ui/input'
import { FormMessage } from '../ui/form-message'

/** What a category form holds; [preset] names a preset category, whose name may stay empty. */
export type CategoryDraft = { id?: string; kind: MoneyKind; name: string; color: CategoryColor; budget: string; preset?: string | null }

/** A category's name, colour and, for spending, its monthly budget. */
const draft = defineModel<CategoryDraft>({ required: true })
defineProps<{ busy?: boolean; error?: string }>()
const emit = defineEmits<{ save: []; cancel: [] }>()
const { t } = useI18n()
const field = 'grid gap-1.5 text-sm font-bold'
</script>

<template>
  <form class="grid gap-4 border bg-card p-4" data-category-form @submit.prevent="emit('save')">
    <label :class="field">{{ t('money.categoryName') }}
      <Input v-model="draft.name" maxlength="100" class="font-normal" :placeholder="draft.preset ? t(`money.preset.${draft.preset}`) : ''" data-field="name" />
    </label>
    <fieldset class="m-0 grid gap-1.5 border-0 p-0">
      <legend class="mb-1.5 p-0 text-sm font-bold">{{ t('money.color') }}</legend>
      <div class="flex flex-wrap gap-2">
        <button
          v-for="color in categoryColors"
          :key="color"
          type="button"
          class="size-8 border-2 transition"
          :class="draft.color === color ? 'border-foreground' : 'border-transparent'"
          :style="{ background: chartColor(color) }"
          :aria-pressed="draft.color === color"
          :aria-label="t(`money.colorName.${color}`)"
          v-tooltip="t(`money.colorName.${color}`)"
          :data-color="color"
          @click="draft.color = color"
        />
      </div>
    </fieldset>
    <label v-if="draft.kind === 'EXPENSE'" :class="field">{{ t('money.categoryBudget') }}
      <Input v-model="draft.budget" inputmode="decimal" :placeholder="t('money.noLimit')" class="font-normal" data-field="budget" />
    </label>
    <FormMessage :error="error" />
    <div class="flex justify-end gap-2">
      <Button type="button" variant="ghost" @click="emit('cancel')">{{ t('cancel') }}</Button>
      <Button type="submit" :disabled="busy" data-save-category>{{ t('save') }}</Button>
    </div>
  </form>
</template>
