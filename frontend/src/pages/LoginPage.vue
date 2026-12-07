<script setup lang="ts">
import { defineAsyncComponent, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { EmailVerificationRequired, useAuth, type EmailVerification } from '../composables/useAuth'
// Both open on request only, so a first visit does not load their forms.
const RegisterDialog = defineAsyncComponent(() => import('../components/account/RegisterDialog.vue'))
const PasswordResetDialog = defineAsyncComponent(() => import('../components/account/PasswordResetDialog.vue'))

/**
 * [verifyLink] comes from the link in a confirmation email and confirms that account right away;
 * [resetLink] comes from the link in a password reset email and opens at choosing the new password.
 * [compact]: only the form and the way to a new account, in the header's menu, which gives the frame.
 */
const props = defineProps<{ verifyLink?: { account: string; code: string }; resetLink?: { account: string; code: string }; compact?: boolean }>()
const username = ref('')
const { t } = useI18n()
const password = ref('')
const loading = ref(false)
const message = ref('')
const { login } = useAuth()

/** The registration overlay: open, and at which confirmation if any. */
const dialog = ref<{ verification?: EmailVerification; code?: string }>()
// The router may resolve the link's address only after the page first rendered.
watch(() => props.verifyLink, link => {
  if (link) dialog.value = { verification: { username: link.account, email: '' }, code: link.code }
}, { immediate: true })

/** The overlay for a forgotten password: open, for which account and with which code if any. */
const reset = ref<{ login: string; code?: string }>()
watch(() => props.resetLink, link => {
  if (link) reset.value = { login: link.account, code: link.code }
}, { immediate: true })

async function submit() {
  message.value = ''
  loading.value = true
  try {
    await login({ username: username.value.trim(), password: password.value })
    password.value = ''
  } catch (error) {
    if (error instanceof EmailVerificationRequired) {
      password.value = ''
      dialog.value = { verification: error.verification }
    } else {
      message.value = error instanceof Error ? error.message : t('loginFailed')
    }
  } finally {
    loading.value = false
  }
}
</script>

<template>
  <div class="grid w-full place-items-center">
    <section
      class="w-full text-center text-card-foreground"
      :class="compact ? '' : 'max-w-107.5 rounded-3xl border border-border bg-card/85 px-6 py-9 shadow-2xl backdrop-blur-xl sm:px-10.5 sm:pt-11 sm:pb-9.5'"
      aria-live="polite"
    >
        <template v-if="!compact">
          <div class="mx-auto mb-6 text-lg font-black tracking-[.16em] text-foreground" aria-label="MoneyLog"><span class="text-primary">MONEY</span>LOG</div>
          <p class="mb-1.5 text-xs font-extrabold tracking-[.15em] text-primary uppercase">{{ t('tagline') }}</p>
          <h1 class="m-0 text-[clamp(1.8rem,6vw,2.25rem)] leading-tight font-bold tracking-[-.045em] text-foreground">{{ t('welcomeTitle') }}</h1>
          <p class="mt-3 mb-7 text-sm text-muted-foreground">{{ t('welcomeIntro') }}</p>
        </template>

        <form class="grid gap-4 text-left" data-login-form @submit.prevent="submit">
          <label class="grid gap-2 text-sm font-bold text-foreground">{{ t('usernameOrEmail') }}<Input v-model="username" autocomplete="username" maxlength="255" required :placeholder="t('usernameOrEmailPlaceholder')" /></label>
          <!-- Beside the password's label, outside it, so the label still names the field. -->
          <div class="relative grid">
            <label class="grid gap-2 text-sm font-bold text-foreground">{{ t('password') }}<Input v-model="password" type="password" autocomplete="current-password" minlength="8" required :placeholder="t('passwordPlaceholder')" /></label>
            <button type="button" class="absolute top-0 right-0 text-xs font-bold text-primary hover:underline" data-open-reset @click="reset = { login: username.trim() }">{{ t('forgotPassword') }}</button>
          </div>
          <p v-if="message" class="m-0 rounded-xl bg-red-50 p-3 text-center text-sm text-red-700 dark:bg-red-950/40 dark:text-red-300" role="alert">{{ message }}</p>
          <Button class="mt-1 w-full" type="submit" :disabled="loading">{{ loading ? t('waiting') : t('signIn') }}</Button>
        </form>
        <div class="mt-6 border-t pt-5">
          <p class="mt-0 mb-3 text-sm text-muted-foreground">{{ t('newHere') }}</p>
          <Button type="button" variant="outline" class="w-full border-primary/40 font-bold text-primary hover:text-primary" data-open-register @click="dialog = {}">{{ t('createAccount') }}</Button>
        </div>
    </section>
    <!-- In the header, whose blur would keep the overlays within its own height, they cover the window from the page's end. -->
    <Teleport to="body" :disabled="!compact">
      <RegisterDialog v-if="dialog" :verification="dialog.verification" :code="dialog.code" @close="dialog = undefined" />
      <PasswordResetDialog v-if="reset" :login="reset.login" :code="reset.code" @close="reset = undefined" />
    </Teleport>
  </div>
</template>
