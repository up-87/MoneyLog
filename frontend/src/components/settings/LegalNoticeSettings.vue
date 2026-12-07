<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { useAuth } from '../../composables/useAuth'
import { useNotice } from '../../composables/useNotice'
import type { LegalNotice } from '../../pages/LegalPage.vue'
import { Button } from '../ui/button'
import { FormMessage } from '../ui/form-message'
import { Input } from '../ui/input'

/** What the legal notice and the privacy policy say about who runs MoneyLog; the administrator fills it in. */
const { t } = useI18n()
const { apiFetch } = useAuth()
const { notify } = useNotice()
const notice = ref<LegalNotice>({ operatorName: '', address: '', contactEmail: '', hostingProvider: '', mailProvider: '' })
const busy = ref(false)
const error = ref('')

onMounted(async () => {
  try {
    notice.value = (await apiFetch<{ notice: LegalNotice }>('/api/admin/legal-notice')).notice
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : t('requestFailed')
  }
})

async function save() {
  busy.value = true
  error.value = ''
  try {
    notice.value = (await apiFetch<{ notice: LegalNotice }>('/api/admin/legal-notice', {
      method: 'PUT',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(notice.value),
    })).notice
    notify(t('legalNoticeSaved'))
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : t('requestFailed')
  } finally {
    busy.value = false
  }
}
</script>

<template>
  <form class="grid gap-4" data-testid="legal-notice-settings" @submit.prevent="save">
    <p class="m-0 text-sm text-muted-foreground">{{ t('legalNoticeHint') }} <a href="/impressum" class="font-bold text-primary hover:underline">{{ t('legalNoticeView') }}</a></p>
    <label class="grid gap-2 text-sm font-bold">{{ t('legalOperatorName') }}<Input v-model="notice.operatorName" maxlength="200" autocomplete="name" data-legal-operator /></label>
    <label class="grid gap-2 text-sm font-bold">
      {{ t('legalAddress') }}
      <textarea
        v-model="notice.address"
        rows="3"
        maxlength="500"
        autocomplete="street-address"
        class="rounded-md border border-input bg-background px-3 py-2 text-sm font-normal text-foreground shadow-sm outline-none focus-visible:ring-2 focus-visible:ring-ring"
        :placeholder="t('legalAddressPlaceholder')"
        data-legal-address
      />
    </label>
    <label class="grid gap-2 text-sm font-bold">{{ t('legalContactEmail') }}<Input v-model="notice.contactEmail" type="email" maxlength="255" data-legal-email /></label>
    <label class="grid gap-2 text-sm font-bold">
      {{ t('legalHostingProvider') }}
      <Input v-model="notice.hostingProvider" maxlength="500" :placeholder="t('legalProviderPlaceholder')" data-legal-hosting />
    </label>
    <label class="grid gap-2 text-sm font-bold">
      {{ t('legalMailProvider') }}
      <Input v-model="notice.mailProvider" maxlength="500" :placeholder="t('legalProviderPlaceholder')" data-legal-mail />
      <small class="font-normal text-muted-foreground">{{ t('legalMailProviderHint') }}</small>
    </label>
    <FormMessage :error="error" />
    <Button class="sm:w-fit" type="submit" :disabled="busy">{{ busy ? t('waiting') : t('save') }}</Button>
  </form>
</template>
