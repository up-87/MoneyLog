<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { useAuth } from '../../composables/useAuth'
import { Button } from '../ui/button'
import { FormMessage } from '../ui/form-message'
import { Input } from '../ui/input'

/**
 * Setting a new password for a forgotten one in an overlay above the sign-in form: a code goes to
 * the account's address, as when confirming it after registering, and together with the new
 * password it signs in. [login] fills in what was already typed into the sign-in form; with a
 * [code] from the email's link it opens at choosing the new password.
 */
const props = defineProps<{ login?: string; code?: string }>()
const emit = defineEmits<{ close: [] }>()
const { t } = useI18n()
const { requestPasswordReset, resetPassword } = useAuth()
const account = ref(props.login ?? '')
/** Whether the code was asked for, or came with the link, so it can be typed in. */
const requested = ref(Boolean(props.code))
const shownCode = ref<string>()
const code = ref(props.code ?? '')
const password = ref('')
const busy = ref(false)
const error = ref('')
const dialog = ref<HTMLElement>()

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

function submitRequest() {
  return run(async () => {
    shownCode.value = (await requestPasswordReset(account.value.trim())).verificationCode
    code.value = ''
    requested.value = true
  })
}

function submitPassword() {
  return run(async () => {
    // Signing in replaces the public page, and this dialog with it.
    await resetPassword(account.value.trim(), code.value.trim(), password.value)
    emit('close')
  })
}

function askAgain() {
  error.value = ''
  password.value = ''
  requested.value = false
}

function keydown(event: KeyboardEvent) {
  if (event.key === 'Escape' && !busy.value) emit('close')
}

onMounted(() => {
  window.addEventListener('keydown', keydown)
  dialog.value?.focus()
})
onBeforeUnmount(() => window.removeEventListener('keydown', keydown))
</script>

<template>
  <div class="fixed inset-0 z-50 grid place-items-center overflow-y-auto bg-black/60 p-4 backdrop-blur-sm" @mousedown.self="!busy && emit('close')">
    <section
      ref="dialog"
      role="dialog"
      aria-modal="true"
      aria-labelledby="reset-dialog-title"
      tabindex="-1"
      class="w-full max-w-md rounded-3xl border bg-card p-6 text-left text-card-foreground shadow-2xl outline-none sm:p-8"
      data-password-reset
    >
      <h2 id="reset-dialog-title" class="mt-0 mb-1 text-2xl font-black">{{ t('resetPasswordTitle') }}</h2>
      <template v-if="!requested">
        <p class="mt-0 mb-6 text-sm text-muted-foreground">{{ t('resetPasswordIntro') }}</p>
        <form class="grid gap-4" data-reset-request-form @submit.prevent="submitRequest">
          <label class="grid gap-2 text-sm font-bold">{{ t('usernameOrEmail') }}<Input v-model="account" autocomplete="username" maxlength="255" required :placeholder="t('usernameOrEmailPlaceholder')" /></label>
          <FormMessage :error="error" />
          <div class="mt-2 flex justify-end gap-3">
            <Button type="button" variant="outline" :disabled="busy" @click="emit('close')">{{ t('cancel') }}</Button>
            <Button type="submit" :disabled="busy">{{ busy ? t('waiting') : t('sendResetCode') }}</Button>
          </div>
        </form>
      </template>

      <template v-else>
        <p class="mt-0 mb-4 text-sm text-muted-foreground">{{ props.code ? t('resetPasswordIntroLink') : t('resetPasswordSent') }}</p>
        <p v-if="shownCode" class="mt-0 mb-4 rounded-xl border border-warning-border bg-warning p-3 text-sm text-warning-foreground" data-shown-code>
          {{ t('verificationCodeShown') }}
          <strong class="ml-1 font-mono text-base tracking-widest">{{ shownCode }}</strong>
        </p>
        <form class="grid gap-4" data-reset-form @submit.prevent="submitPassword">
          <label class="grid gap-2 text-sm font-bold">{{ t('verificationCode') }}<Input v-model="code" autocomplete="one-time-code" maxlength="20" required class="font-mono tracking-widest uppercase" placeholder="ABCD-EFGH" /></label>
          <label class="grid gap-2 text-sm font-bold">{{ t('newPassword') }}<Input v-model="password" type="password" autocomplete="new-password" minlength="8" required :placeholder="t('passwordPlaceholder')" /></label>
          <FormMessage :error="error" />
          <p class="m-0 text-xs text-muted-foreground">
            {{ t('resetCodeMissing') }}
            <button type="button" class="font-bold text-primary hover:underline" data-reset-again @click="askAgain">{{ t('resetCodeAgain') }}</button>
          </p>
          <div class="mt-2 flex justify-end gap-3">
            <Button type="button" variant="outline" :disabled="busy" @click="emit('close')">{{ t('cancel') }}</Button>
            <Button type="submit" :disabled="busy">{{ busy ? t('waiting') : t('saveAndSignIn') }}</Button>
          </div>
        </form>
      </template>
    </section>
  </div>
</template>
