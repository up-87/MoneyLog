<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useAuth, type EmailVerification } from '../../composables/useAuth'
import { loadPublicPeer, memberNames, type PublicPeer } from '../../composables/usePeer'
import type { Gender } from '../../lib/gender'
import LocalizedDateInput from '../common/LocalizedDateInput.vue'
import { Button } from '../ui/button'
import { FormMessage } from '../ui/form-message'
import { Input } from '../ui/input'

/**
 * Creating an account in an overlay above the sign-in form, followed by confirming its email
 * address. Given a [verification], it opens at that confirmation, e.g. after signing in to an
 * unconfirmed account; with a [code] from the email's link as well, it confirms right away.
 */
const props = defineProps<{ verification?: EmailVerification; code?: string }>()
const emit = defineEmits<{ close: [] }>()
const RESEND_AFTER_SECONDS = 60
const { t, locale } = useI18n()
const { register, verifyEmail, resendVerification } = useAuth()
const username = ref('')
const email = ref('')
const password = ref('')
const birthDate = ref<string>()
const gender = ref<Gender>('UNSPECIFIED')
const genders: Gender[] = ['UNSPECIFIED', 'MALE', 'FEMALE', 'DIVERSE']
const acceptedTerms = ref(false)
// The other Log apps of the same operator, where the account is made as well.
const peer = ref<PublicPeer>({ enabled: false })
const acceptedPeerTerms = ref(false)
const members = () => memberNames(peer.value, (first, last) => t('namesAnd', { first, last }))
const pending = ref<EmailVerification | undefined>(props.verification)
const code = ref(props.code ?? '')
const busy = ref(false)
const error = ref('')
const dialog = ref<HTMLElement>()
// Seconds until another email may be asked for: the last one is hardly there before.
const resendIn = ref(0)
const resent = ref(false)
let countdown: ReturnType<typeof setInterval> | undefined

function waitToResend() {
  clearInterval(countdown)
  resendIn.value = RESEND_AFTER_SECONDS
  countdown = setInterval(() => {
    if (--resendIn.value <= 0) clearInterval(countdown)
  }, 1000)
}
watch(pending, (now, before) => { if (now && !before) waitToResend() }, { immediate: true })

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

function submitRegistration() {
  return run(async () => {
    pending.value = await register({
      username: username.value.trim(),
      email: email.value.trim(),
      password: password.value,
      birthDate: birthDate.value || undefined,
      gender: gender.value,
      acceptedTerms: acceptedTerms.value,
    })
    password.value = ''
  })
}

function submitCode() {
  return run(async () => {
    // Signing in replaces the public page, and this dialog with it.
    await verifyEmail(pending.value!.username, code.value.trim())
    emit('close')
  })
}

function resend() {
  return run(async () => {
    resent.value = false
    const answer = await resendVerification(pending.value!.username)
    // Only a development installation answers with the code.
    if (answer.verificationCode) pending.value = { ...pending.value!, verificationCode: answer.verificationCode }
    resent.value = true
    waitToResend()
  })
}

function keydown(event: KeyboardEvent) {
  if (event.key === 'Escape' && !busy.value) emit('close')
}

onMounted(() => {
  window.addEventListener('keydown', keydown)
  loadPublicPeer().then(found => { peer.value = found })
  dialog.value?.focus()
  if (pending.value && props.code) submitCode()
})
onBeforeUnmount(() => {
  window.removeEventListener('keydown', keydown)
  clearInterval(countdown)
})
</script>

<template>
  <div class="fixed inset-0 z-50 grid place-items-center overflow-y-auto bg-black/60 p-4 backdrop-blur-sm" @mousedown.self="!busy && emit('close')">
    <section
      ref="dialog"
      role="dialog"
      aria-modal="true"
      aria-labelledby="register-dialog-title"
      tabindex="-1"
      class="w-full max-w-md rounded-3xl border bg-card p-6 text-left text-card-foreground shadow-2xl outline-none sm:p-8"
    >
      <template v-if="!pending">
        <h2 id="register-dialog-title" class="mt-0 mb-1 text-2xl font-black">{{ t('createTitle') }}</h2>
        <p class="mt-0 mb-6 text-sm text-muted-foreground">{{ t('createIntro') }}</p>
        <form class="grid gap-4" data-register-form @submit.prevent="submitRegistration">
          <label class="grid gap-2 text-sm font-bold">{{ t('username') }}<Input v-model="username" autocomplete="username" minlength="3" maxlength="50" pattern="[A-Za-z0-9]+" required :placeholder="t('usernamePlaceholder')" /></label>
          <label class="grid gap-2 text-sm font-bold">{{ t('email') }}<Input v-model="email" type="email" autocomplete="email" required :placeholder="t('emailPlaceholder')" /></label>
          <label class="grid gap-2 text-sm font-bold">{{ t('password') }}<Input v-model="password" type="password" autocomplete="new-password" minlength="8" required :placeholder="t('passwordPlaceholder')" /></label>
          <label class="grid gap-2 text-sm font-bold">
            <span>{{ t('birthDate') }} <span class="font-normal text-muted-foreground">({{ t('optional') }})</span></span>
            <LocalizedDateInput v-model="birthDate" :locale="locale" />
            <span class="text-xs font-normal text-muted-foreground">{{ t('registerBirthDateHint') }}</span>
          </label>
          <label class="grid gap-2 text-sm font-bold">
            <span>{{ t('gender') }} <span class="font-normal text-muted-foreground">({{ t('optional') }})</span></span>
            <select v-model="gender" class="h-10 rounded-md border bg-background px-3 font-normal" data-register-gender>
              <option v-for="option in genders" :key="option" :value="option">{{ t(`genderOption.${option}`) }}</option>
            </select>
          </label>
          <label class="flex items-start gap-2 text-sm">
            <input v-model="acceptedTerms" type="checkbox" class="mt-0.5" required data-accept-terms />
            <!-- In a new tab: what was typed here stays. -->
            <span>{{ t('acceptTermsStart') }} <a href="/nutzungsbedingungen" target="_blank" rel="noopener" class="font-bold text-primary hover:underline" data-terms-link>{{ t('acceptTermsLink') }}</a>{{ t('acceptTermsEnd') }}</span>
          </label>
          <!-- One account for every app of the federation. The same terms in force everywhere were agreed
               to above; the other apps' privacy policies are to read, not to agree to. -->
          <template v-if="peer.enabled">
            <p class="m-0 text-sm text-muted-foreground" data-federation-note>
              {{ t('registerFederation', { apps: members() }) }}
              <template v-for="(member, index) in peer.members ?? []" :key="member.name">
                <a :href="member.privacyUrl" target="_blank" rel="noopener" class="font-bold text-primary hover:underline" data-peer-privacy-link>{{ t('registerPrivacyOf', { app: member.name }) }}</a>{{ index < (peer.members?.length ?? 0) - 1 ? ', ' : '.' }}
              </template>
            </p>
            <label v-if="!peer.sharedTerms" class="flex items-start gap-2 text-sm">
              <input v-model="acceptedPeerTerms" type="checkbox" class="mt-0.5" required data-accept-peer-terms />
              <span>{{ t('registerMemberTerms', { apps: members() }) }}
                <template v-for="(member, index) in peer.members ?? []" :key="member.name">
                  <a :href="member.termsUrl" target="_blank" rel="noopener" class="font-bold text-primary hover:underline" data-peer-terms-link>{{ member.name }}</a>{{ index < (peer.members?.length ?? 0) - 1 ? ', ' : '' }}
                </template>)
              </span>
            </label>
          </template>
          <FormMessage :error="error" />
          <div class="mt-2 flex justify-end gap-3">
            <Button type="button" variant="outline" :disabled="busy" @click="emit('close')">{{ t('cancel') }}</Button>
            <Button type="submit" :disabled="busy">{{ busy ? t('waiting') : t('createAccount') }}</Button>
          </div>
        </form>
      </template>

      <template v-else>
        <h2 id="register-dialog-title" class="mt-0 mb-1 text-2xl font-black">{{ t('verifyEmailTitle') }}</h2>
        <p class="mt-0 mb-4 text-sm text-muted-foreground">
          {{ pending.email ? t('verifyEmailIntro', { email: pending.email }) : t('verifyEmailIntroLink') }}
        </p>
        <p v-if="pending.verificationCode" class="mt-0 mb-4 rounded-xl border border-warning-border bg-warning p-3 text-sm text-warning-foreground" data-shown-code>
          {{ t('verificationCodeShown') }}
          <strong class="ml-1 font-mono text-base tracking-widest">{{ pending.verificationCode }}</strong>
        </p>
        <form class="grid gap-4" data-verify-form @submit.prevent="submitCode">
          <label class="grid gap-2 text-sm font-bold">{{ t('verificationCode') }}<Input v-model="code" autocomplete="one-time-code" maxlength="20" required class="font-mono tracking-widest uppercase" placeholder="ABCD-EFGH" /></label>
          <FormMessage :error="error" />
          <p class="m-0 text-xs text-muted-foreground">{{ resent ? t('resendVerificationSent') : t('verificationCodeResendHint') }}</p>
          <Button type="button" variant="outline" class="justify-self-start" :disabled="busy || resendIn > 0" data-resend-verification @click="resend">
            {{ resendIn > 0 ? t('resendVerificationIn', { seconds: resendIn }) : t('resendVerification') }}
          </Button>
          <div class="mt-2 flex justify-end gap-3">
            <Button type="button" variant="outline" :disabled="busy" @click="emit('close')">{{ t('cancel') }}</Button>
            <Button type="submit" :disabled="busy">{{ busy ? t('waiting') : t('confirmAndSignIn') }}</Button>
          </div>
        </form>
      </template>
    </section>
  </div>
</template>
