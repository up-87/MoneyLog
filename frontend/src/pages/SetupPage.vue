<script setup lang="ts">
import { ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { useAuth, type EmailVerification } from '../composables/useAuth'
import RegisterDialog from '../components/account/RegisterDialog.vue'
import { Button } from '../components/ui/button'
import { FormMessage } from '../components/ui/form-message'
import { Input } from '../components/ui/input'

/**
 * The first visit to a new installation: the built-in administrator gets its password and email
 * address, which is then confirmed like a new account's. Set up, MoneyLog is [done] once the
 * confirmation signed the administrator in, or it was left for later; where MoneyLog cannot send
 * emails yet, setting it up signs in at once.
 */
const emit = defineEmits<{ done: [] }>()
const { t } = useI18n()
const { completeSetup } = useAuth()
const email = ref('')
const password = ref('')
const confirmation = ref('')
const busy = ref(false)
const error = ref('')
/** The administrator waiting for its address to be confirmed. */
const pending = ref<EmailVerification>()

async function submit() {
  error.value = ''
  if (password.value !== confirmation.value) {
    error.value = t('passwordMismatch')
    return
  }
  busy.value = true
  try {
    pending.value = await completeSetup({ password: password.value, email: email.value.trim() })
    password.value = ''
    confirmation.value = ''
    // Nothing to confirm where MoneyLog cannot send emails yet: the administrator is signed in.
    if (!pending.value) emit('done')
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : t('requestFailed')
  } finally {
    busy.value = false
  }
}
</script>

<template>
  <main class="grid min-h-[80vh] place-items-center px-4 py-14">
    <section class="w-full max-w-md rounded-3xl border bg-card p-6 shadow-2xl sm:p-8" data-setup>
      <div class="mb-6 text-lg font-black tracking-[.16em]" aria-label="MoneyLog"><span class="text-primary">MONEY</span>LOG</div>
      <h1 class="mt-0 mb-2 text-3xl font-black">{{ t('setupTitle') }}</h1>
      <p class="mt-0 mb-6 text-sm text-muted-foreground">{{ t('setupIntro') }}</p>
      <form class="grid gap-4" @submit.prevent="submit">
        <label class="grid gap-2 text-sm font-bold">{{ t('username') }}<Input model-value="admin" disabled autocomplete="username" /></label>
        <label class="grid gap-2 text-sm font-bold">{{ t('email') }}<Input v-model="email" type="email" autocomplete="email" maxlength="255" required :placeholder="t('emailPlaceholder')" /></label>
        <label class="grid gap-2 text-sm font-bold">{{ t('password') }}<Input v-model="password" type="password" autocomplete="new-password" minlength="8" required :placeholder="t('passwordPlaceholder')" /></label>
        <label class="grid gap-2 text-sm font-bold">{{ t('confirmPassword') }}<Input v-model="confirmation" type="password" autocomplete="new-password" minlength="8" required /></label>
        <FormMessage :error="error" />
        <Button type="submit" :disabled="busy">{{ busy ? t('waiting') : t('setupSubmit') }}</Button>
      </form>
    </section>
    <!-- Confirming the address signs the administrator in; closed earlier, signing in asks again. -->
    <RegisterDialog v-if="pending" :verification="pending" @close="emit('done')" />
  </main>
</template>
