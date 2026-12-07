<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { useAuth } from '../../composables/useAuth'
import { useNotice } from '../../composables/useNotice'
import { Button } from '../ui/button'
import { FormMessage } from '../ui/form-message'
import { Input } from '../ui/input'

/** Sending emails as the administrator sets it up; see `MailSettings` on the server. */
type MailSettings = {
  enabled: boolean
  host: string
  port: number
  username: string
  /** Never comes back; `passwordSet` says whether there is one, which an empty field keeps. */
  password: string
  passwordSet: boolean
  startTls: boolean
  from: string
  /** The name mail programs show for the sender; empty for the address alone. */
  fromName: string
  linkBaseUrl: string
}

/**
 * The mail server MoneyLog sends its confirmation codes through. A test email to the
 * administrator tries the values as entered, before they are saved.
 */
const { t } = useI18n()
const { apiFetch } = useAuth()
const { notify } = useNotice()
const settings = ref<MailSettings>()
const busy = ref(false)
const error = ref('')

onMounted(async () => {
  try {
    settings.value = await apiFetch<MailSettings>('/api/admin/settings/mail')
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : t('requestFailed')
  }
})

async function run(action: () => Promise<void>) {
  busy.value = true
  error.value = ''
  try {
    await action()
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : t('requestFailed')
  } finally {
    busy.value = false
  }
}

function save() {
  return run(async () => {
    settings.value = await apiFetch<MailSettings>('/api/admin/settings/mail', {
      method: 'PUT',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(settings.value),
    })
    notify(t('mailSettingsSaved'))
  })
}

function sendTest() {
  return run(async () => {
    await apiFetch('/api/admin/settings/mail/test', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(settings.value),
    })
    notify(t('mailTestSent'))
  })
}
</script>

<template>
  <form v-if="settings" class="grid gap-4" data-testid="mail-settings" @submit.prevent="save">
    <label class="flex gap-3"><input v-model="settings.enabled" type="checkbox" class="mt-1 size-4 accent-primary" data-mail-enabled /><span><strong>{{ t('mailEnabled') }}</strong><small class="block text-muted-foreground">{{ t('mailEnabledHint') }}</small></span></label>
    <div class="grid gap-4 sm:grid-cols-[1fr_8rem]">
      <label class="grid gap-2 text-sm font-bold">{{ t('mailHost') }}<Input v-model="settings.host" maxlength="255" placeholder="smtp.example.com" autocomplete="off" data-mail-host /></label>
      <label class="grid gap-2 text-sm font-bold">{{ t('mailPort') }}<Input v-model.number="settings.port" type="number" min="1" max="65535" data-mail-port /></label>
    </div>
    <div class="grid gap-4 sm:grid-cols-2">
      <label class="grid gap-2 text-sm font-bold">{{ t('mailUsername') }}<Input v-model="settings.username" maxlength="255" autocomplete="off" /></label>
      <label class="grid gap-2 text-sm font-bold">{{ t('mailPassword') }}<Input v-model="settings.password" type="password" autocomplete="new-password" :placeholder="settings.passwordSet ? t('secretSaved') : ''" data-mail-password /></label>
    </div>
    <label class="flex items-center gap-3 text-sm font-bold"><input v-model="settings.startTls" type="checkbox" class="size-4 accent-primary" />{{ t('mailStartTls') }}</label>
    <!-- The sender's name beside its address, as mail programs show them. -->
    <div class="grid gap-4 sm:grid-cols-2">
      <label class="grid gap-2 text-sm font-bold">{{ t('mailFromName') }}<Input v-model="settings.fromName" maxlength="100" placeholder="MoneyLog noreply" autocomplete="off" data-mail-from-name /></label>
      <label class="grid gap-2 text-sm font-bold">{{ t('mailFrom') }}<Input v-model="settings.from" type="email" maxlength="255" placeholder="moneylog@example.com" data-mail-from /></label>
    </div>
    <label class="grid gap-2 text-sm font-bold">
      {{ t('mailLinkBaseUrl') }}
      <Input v-model="settings.linkBaseUrl" type="url" maxlength="255" placeholder="https://moneylog.example.com" data-mail-link />
      <small class="font-normal text-muted-foreground">{{ t('mailLinkBaseUrlHint') }}</small>
    </label>
    <FormMessage :error="error" />
    <div class="flex flex-col gap-3 sm:flex-row">
      <Button type="submit" :disabled="busy">{{ busy ? t('waiting') : t('save') }}</Button>
      <Button type="button" variant="outline" :disabled="busy" data-mail-test @click="sendTest">{{ t('mailSendTest') }}</Button>
    </div>
  </form>
  <FormMessage v-else :error="error" />
</template>
