<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Accordion, AccordionContent, AccordionItem, AccordionTrigger } from '@/components/ui/accordion'
import { FormMessage } from '@/components/ui/form-message'
import { useNotice } from '@/composables/useNotice'
import { useI18n } from 'vue-i18n'
import { useAuth } from '../composables/useAuth'
import LegalNoticeSettings from '../components/settings/LegalNoticeSettings.vue'
import MailSettingsForm from '../components/settings/MailSettingsForm.vue'
import ConfirmDialog from '../components/common/ConfirmDialog.vue'
import PeerSettings from '../components/account/PeerSettings.vue'

const props = defineProps<{
  changePassword: (change: { currentPassword: string; newPassword: string }) => Promise<void>
}>()
const { t } = useI18n()
const { apiFetch, deleteAccount, changeUsername, currentUser, isAdmin } = useAuth()
const newUsername = ref('')
const usernamePassword = ref('')
const currentPassword = ref('')
const newPassword = ref('')
const confirmPassword = ref('')
const deletePassword = ref('')
/** The account is deleted only once asked. */
const confirmingDelete = ref(false)
/** The account's address and the one it is changing to; the code only while mail is switched off. */
const email = ref<{ email?: string; pendingEmail?: string; verificationCode?: string }>({})
const newEmail = ref('')
const emailPassword = ref('')
const emailCode = ref('')
type Section = 'username' | 'email' | 'password' | 'delete'
// Each section shows its own feedback, right under its form.
const { notify } = useNotice()
const feedback = reactive<Record<Section, { error?: string }>>({
  username: {}, email: {}, password: {}, delete: {},
})

function report(section: Section, result: { error?: string }) {
  (Object.keys(feedback) as Section[]).forEach(key => { feedback[key] = {} })
  feedback[section] = result
}

function failure(cause: unknown) {
  return cause instanceof Error ? cause.message : t('requestFailed')
}
const submitting = ref(false)
/** The other apps where the account is kept as well: deleting it deletes it there too. */
const keptIn = ref<string[]>([])

onMounted(() => {
  apiFetch<typeof email.value>('/api/account/email')
    .then(loaded => { email.value = loaded })
    .catch(cause => report('email', { error: failure(cause) }))
  if (!isAdmin.value) {
    apiFetch<{ enabled?: boolean; members?: { name: string; status: string | null }[] }>('/api/peer')
      .then(peer => { keptIn.value = peer.enabled ? (peer.members ?? []).filter(member => member.status === 'ACTIVE').map(member => member.name) : [] })
      .catch(() => { keptIn.value = [] })
  }
})

async function updatePassword() {
  if (newPassword.value.length < 8) {
    report('password', { error: t('passwordTooShort') })
    return
  }
  if (newPassword.value !== confirmPassword.value) {
    report('password', { error: t('passwordMismatch') })
    return
  }
  submitting.value = true
  try {
    await props.changePassword({
      currentPassword: currentPassword.value,
      newPassword: newPassword.value,
    })
    currentPassword.value = ''
    newPassword.value = ''
    confirmPassword.value = ''
    report('password', {})
    notify(t('passwordUpdated'))
  } catch (cause) {
    report('password', { error: failure(cause) })
  } finally {
    submitting.value = false
  }
}

async function renameAccount() {
  submitting.value = true
  try {
    await changeUsername({ username: newUsername.value.trim(), password: usernamePassword.value })
    newUsername.value = ''
    usernamePassword.value = ''
    report('username', {})
    notify(t('usernameUpdated', { username: currentUser.value }))
  } catch (cause) {
    report('username', { error: failure(cause) })
  } finally {
    submitting.value = false
  }
}

/** Runs one step of changing the address; the answer is the address as it is now. */
async function emailStep(url: string, options: RequestInit, success?: () => string) {
  submitting.value = true
  try {
    email.value = await apiFetch<typeof email.value>(url, { headers: { 'Content-Type': 'application/json' }, ...options })
    newEmail.value = ''
    emailPassword.value = ''
    emailCode.value = ''
    report('email', {})
    if (success) notify(success())
  } catch (cause) {
    report('email', { error: failure(cause) })
  } finally {
    submitting.value = false
  }
}

/** The new address only replaces the old one once the code sent to it is confirmed. */
function requestEmailChange() {
  return emailStep('/api/account/email', {
    method: 'PUT',
    body: JSON.stringify({ email: newEmail.value.trim(), password: emailPassword.value }),
  })
}

function confirmEmailChange() {
  return emailStep('/api/account/email/confirmation', {
    method: 'POST',
    body: JSON.stringify({ code: emailCode.value.trim() }),
  }, () => t('emailUpdated', { email: email.value.email }))
}

function cancelEmailChange() {
  return emailStep('/api/account/email/pending', { method: 'DELETE' })
}

async function removeAccount() {
  if (!deletePassword.value) return
  submitting.value = true
  try {
    await deleteAccount(deletePassword.value)
    window.location.assign('/')
  } catch (cause) {
    report('delete', { error: failure(cause) })
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <main class="mx-auto max-w-4xl px-4 py-10 sm:px-6">
    <p class="mb-2 text-xs font-black tracking-[.16em] text-primary uppercase">{{ t('account') }}</p>
    <h1 class="m-0 text-4xl font-black tracking-tight">{{ t('settings') }}</h1>

    <!-- The administrator only looks after the installation: it keeps nothing of its own, its name stays and
         its account is never deleted, so of its account only the email address and the password
         can change. -->
    <Accordion type="multiple" class="mt-8" :default-value="isAdmin ? ['password'] : undefined">
      <AccordionItem v-if="!isAdmin" value="username">
        <AccordionTrigger>
          {{ t('changeUsername') }}
          <span class="text-sm font-normal text-muted-foreground">{{ t('changeUsernameSummary', { username: currentUser }) }}</span>
        </AccordionTrigger>
        <AccordionContent>
          <p class="mt-0 mb-6 text-sm text-muted-foreground">{{ t('changeUsernameHint', { username: currentUser }) }}</p>
          <form class="grid gap-4" data-testid="username-settings" @submit.prevent="renameAccount">
            <label class="grid gap-2 text-sm font-bold">{{ t('newUsername') }}<Input v-model="newUsername" autocomplete="username" minlength="3" maxlength="50" pattern="[A-Za-z0-9]+" required /></label>
            <label class="grid gap-2 text-sm font-bold">{{ t('currentPassword') }}<Input v-model="usernamePassword" type="password" autocomplete="current-password" required /></label>
            <FormMessage v-bind="feedback.username" />
            <Button class="sm:w-fit" type="submit" :disabled="submitting">{{ submitting ? t('waiting') : t('changeUsername') }}</Button>
          </form>
        </AccordionContent>
      </AccordionItem>

      <AccordionItem value="email">
        <AccordionTrigger>
          {{ t('changeEmail') }}
          <span class="text-sm font-normal break-all text-muted-foreground">{{ email.email ? t('changeEmailSummary', { email: email.email }) : t('changeEmailSummaryEmpty') }}</span>
        </AccordionTrigger>
        <AccordionContent>
          <!-- Like a new account's address, the new one is confirmed with a code: shown here while
               mail is switched off, otherwise sent to it with a link. -->
          <form v-if="email.pendingEmail" class="grid gap-4" data-testid="email-confirmation" @submit.prevent="confirmEmailChange">
            <p class="m-0 text-sm text-muted-foreground">{{ t('changeEmailPending', { email: email.pendingEmail }) }}</p>
            <p v-if="email.verificationCode" class="m-0 rounded-xl border border-warning-border bg-warning p-3 text-sm text-warning-foreground" data-shown-code>
              {{ t('verificationCodeShown') }}
              <strong class="ml-1 font-mono text-base tracking-widest">{{ email.verificationCode }}</strong>
            </p>
            <label class="grid gap-2 text-sm font-bold">{{ t('verificationCode') }}<Input v-model="emailCode" autocomplete="one-time-code" maxlength="20" required class="font-mono tracking-widest uppercase" placeholder="ABCD-EFGH" /></label>
            <FormMessage v-bind="feedback.email" />
            <p class="m-0 text-xs text-muted-foreground">{{ t('changeEmailPendingHint') }}</p>
            <div class="flex flex-col gap-3 sm:flex-row">
              <Button type="submit" :disabled="submitting">{{ submitting ? t('waiting') : t('confirmEmailChange') }}</Button>
              <Button type="button" variant="outline" :disabled="submitting" data-cancel-email-change @click="cancelEmailChange">{{ t('cancelEmailChange') }}</Button>
            </div>
          </form>
          <template v-else>
            <p class="mt-0 mb-6 text-sm text-muted-foreground">{{ t('changeEmailHint') }}</p>
            <form class="grid gap-4" data-testid="email-settings" @submit.prevent="requestEmailChange">
              <label class="grid gap-2 text-sm font-bold">{{ t('newEmail') }}<Input v-model="newEmail" type="email" autocomplete="email" maxlength="255" required :placeholder="t('emailPlaceholder')" /></label>
              <label class="grid gap-2 text-sm font-bold">{{ t('currentPassword') }}<Input v-model="emailPassword" type="password" autocomplete="current-password" required /></label>
              <FormMessage v-bind="feedback.email" />
              <Button class="sm:w-fit" type="submit" :disabled="submitting">{{ submitting ? t('waiting') : t('changeEmail') }}</Button>
            </form>
          </template>
        </AccordionContent>
      </AccordionItem>

      <AccordionItem v-if="isAdmin" value="legal">
        <AccordionTrigger>
          {{ t('legalNoticeSettings') }}
          <span class="text-sm font-normal text-muted-foreground">{{ t('legalNoticeSettingsSummary') }}</span>
        </AccordionTrigger>
        <AccordionContent><LegalNoticeSettings /></AccordionContent>
      </AccordionItem>

      <AccordionItem v-if="isAdmin" value="mail">
        <AccordionTrigger>
          {{ t('mailSettings') }}
          <span class="text-sm font-normal text-muted-foreground">{{ t('mailSettingsSummary') }}</span>
        </AccordionTrigger>
        <AccordionContent><MailSettingsForm /></AccordionContent>
      </AccordionItem>

      <AccordionItem value="password">
        <AccordionTrigger>
          {{ t('updatePassword') }}
          <span class="text-sm font-normal text-muted-foreground">{{ t('updatePasswordSummary') }}</span>
        </AccordionTrigger>
        <AccordionContent>
          <p class="mt-0 mb-6 text-sm text-muted-foreground">{{ t('passwordChangeNotice') }}</p>
          <form class="grid gap-4" data-testid="password-settings" @submit.prevent="updatePassword">
            <label class="grid gap-2 text-sm font-bold">{{ t('currentPassword') }}<Input v-model="currentPassword" type="password" autocomplete="current-password" required /></label>
            <label class="grid gap-2 text-sm font-bold">{{ t('newPassword') }}<Input v-model="newPassword" type="password" autocomplete="new-password" minlength="8" required /></label>
            <label class="grid gap-2 text-sm font-bold">{{ t('confirmNewPassword') }}<Input v-model="confirmPassword" type="password" autocomplete="new-password" minlength="8" required /></label>
            <FormMessage v-bind="feedback.password" />
            <Button class="sm:w-fit" type="submit" :disabled="submitting">{{ submitting ? t('waiting') : t('updatePassword') }}</Button>
          </form>
        </AccordionContent>
      </AccordionItem>

      <PeerSettings v-if="!isAdmin" />

      <AccordionItem v-if="!isAdmin" value="delete" class="border-red-300 dark:border-red-900">
        <AccordionTrigger class="text-destructive">
          {{ t('deleteAccount') }}
          <span class="text-sm font-normal text-muted-foreground">{{ t('deleteAccountSummary') }}</span>
        </AccordionTrigger>
        <AccordionContent>
          <p class="mt-0 text-sm text-muted-foreground">{{ t('deleteAccountHint') }}</p>
          <form class="grid gap-3" data-testid="delete-account" @submit.prevent="confirmingDelete = true">
            <p v-if="keptIn.length" class="m-0 text-sm font-bold" data-delete-everywhere>{{ t('deleteEverywhereToo', { apps: keptIn.join(', ') }) }}</p>
            <div class="flex flex-col gap-3 sm:flex-row">
              <Input v-model="deletePassword" type="password" autocomplete="current-password" required :placeholder="t('currentPassword')" />
              <Button type="submit" variant="destructive" :disabled="submitting">{{ t('deleteAccount') }}</Button>
            </div>
            <FormMessage v-bind="feedback.delete" />
          </form>
        </AccordionContent>
      </AccordionItem>
    </Accordion>
    <ConfirmDialog
      v-if="confirmingDelete"
      :title="t('deleteAccountTitle')"
      :description="t('deleteAccountDescription')"
      :confirm-label="t('deleteAccount')"
      :cancel-label="t('cancel')"
      :busy="submitting"
      :error="feedback.delete.error"
      @confirm="removeAccount"
      @cancel="confirmingDelete = false"
    />
  </main>
</template>
