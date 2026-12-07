<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { useAuth } from '../composables/useAuth'
import { Button } from '../components/ui/button'
import LoadingWave from '../components/ui/LoadingWave.vue'

/**
 * Where the link in the email about a new address leads: it confirms the address for [account]
 * with [code] right away, signed in or not, and says how that went. It signs nobody in.
 */
const props = defineProps<{ account: string; code: string }>()
const { t } = useI18n()
const { apiFetch, isAuthenticated } = useAuth()
const confirmed = ref<string>()
const error = ref('')

onMounted(async () => {
  try {
    const result = await apiFetch<{ email: string }>('/auth/confirm-email', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ username: props.account, code: props.code }),
    })
    confirmed.value = result.email
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : t('requestFailed')
  }
})
</script>

<template>
  <main class="mx-auto grid max-w-xl gap-4 px-4 py-10 sm:px-6" data-confirm-email-page>
    <p class="m-0 text-xs font-black tracking-[.16em] text-primary uppercase">{{ t('account') }}</p>
    <h1 class="m-0 text-3xl font-black tracking-tight sm:text-4xl">{{ t(confirmed ? 'emailConfirmedTitle' : 'confirmEmailTitle') }}</h1>
    <LoadingWave v-if="!confirmed && !error" :label="t('confirmingEmail')" show-label />
    <template v-else-if="confirmed">
      <p class="m-0 text-muted-foreground" data-email-confirmed>{{ t('emailConfirmedText', { email: confirmed }) }}</p>
      <Button as="a" :href="isAuthenticated ? '/settings' : '/'" class="w-full sm:w-fit">{{ t(isAuthenticated ? 'toSettings' : 'toSignIn') }}</Button>
    </template>
    <template v-else>
      <p class="m-0 rounded-xl bg-red-50 p-3 text-sm text-red-700 dark:bg-red-950/40 dark:text-red-300" role="alert">{{ error }}</p>
      <p class="m-0 text-sm text-muted-foreground">{{ t('confirmEmailFailedHint') }}</p>
      <Button as="a" :href="isAuthenticated ? '/settings' : '/'" variant="outline" class="w-full sm:w-fit">{{ t(isAuthenticated ? 'toSettings' : 'toSignIn') }}</Button>
    </template>
  </main>
</template>
