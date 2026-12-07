<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useAuth } from '../../composables/useAuth'
import { useTerms } from '../../composables/useTerms'
import { formatDate } from '../../lib/dateFormat'
import { loadPublicPeer, servicesName, type PublicPeer } from '../../composables/usePeer'
import PageText from '../common/PageText.vue'
import ConfirmDialog from '../common/ConfirmDialog.vue'
import { Button } from '../ui/button'
import { FormMessage } from '../ui/form-message'
import { Input } from '../ui/input'

/**
 * The terms for the signed-in account. While it must accept them, a dialog over the app shows the
 * version in force: it closes only by accepting, and offers instead to delete the account or sign
 * out. Otherwise a notice tells of a version not accepted yet, to accept or close.
 */
const { t, locale } = useI18n()
const { deleteAccount, logout } = useAuth()
const { status, mustAccept, load, accept, dismiss } = useTerms()

const page = ref<{ version: string; language: string; text: string }>()
const loadFailed = ref(false)
const busy = ref(false)
const error = ref('')
/** Closed here, the notice stays away until the app is loaded anew. */
const noticeClosed = ref(false)
const deleting = ref(false)
const deletePassword = ref('')
const deleteError = ref('')
// What the terms cover: this app, or both while they share the accounts.
const peer = ref<PublicPeer>({ enabled: false })
loadPublicPeer().then(found => { peer.value = found })
const services = computed(() => servicesName(peer.value, (own, other) => t('termsServices', { own, other })))

const inForce = computed(() => status.value?.inForce ?? undefined)
/** The version the notice is about, as the server chose it. */
const noticed = computed(() => mustAccept.value || noticeClosed.value ? undefined : status.value?.notice ?? undefined)
const date = (version: string) => formatDate(version, 'DAY', locale.value)
const link = (version: string) => `/nutzungsbedingungen?version=${version}`

// Turned away by the server before the status was read, the dialog asks for it.
watch(mustAccept, held => {
  if (held && !status.value?.mustAcceptNow) load().catch(() => undefined)
}, { immediate: true })

// The text of the version in force, in the reader's language or English.
watch([() => mustAccept.value && inForce.value?.version, locale], async ([version, language]) => {
  if (!version) return
  const response = await fetch(`/public/terms/${version}/${language}`).catch(() => undefined)
  const body = response?.ok ? await response.json().catch(() => undefined) as { language: string; text: string } | undefined : undefined
  // A language chosen meanwhile brings its own text.
  if (locale.value !== language) return
  page.value = body ? { version, language: body.language, text: body.text } : undefined
  loadFailed.value = !body
}, { immediate: true })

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

function acceptInForce() {
  return run(async () => {
    await accept(inForce.value!.version, page.value?.language)
    // What the server held back until now is loaded with the app anew.
    if (!mustAccept.value) window.location.reload()
  })
}

function acceptNoticed() {
  return run(() => accept(noticed.value!.version))
}

function closeNotice() {
  const version = noticed.value!.version
  noticeClosed.value = true
  dismiss(version).catch(() => undefined)
}

async function removeAccount() {
  if (!deletePassword.value) return
  busy.value = true
  deleteError.value = ''
  try {
    await deleteAccount(deletePassword.value)
    window.location.assign('/')
  } catch (cause) {
    deleteError.value = cause instanceof Error ? cause.message : t('requestFailed')
  } finally {
    busy.value = false
  }
}

function signOut() {
  return run(logout)
}
</script>

<template>
  <!-- No × and no Escape: the dialog closes only by accepting. -->
  <div v-if="mustAccept" class="fixed inset-0 z-50 grid place-items-center bg-black/60 p-4 backdrop-blur-sm">
    <section
      role="dialog"
      aria-modal="true"
      aria-labelledby="terms-dialog-title"
      class="flex max-h-[92vh] w-full max-w-3xl flex-col rounded-3xl border bg-card p-6 shadow-2xl sm:p-8"
      data-terms-dialog
    >
      <h2 id="terms-dialog-title" class="mt-0 text-2xl font-black">{{ t('termsAcceptance.title') }}</h2>
      <p v-if="inForce" class="mt-0 text-sm text-muted-foreground">{{ t('termsAcceptance.required', { date: date(inForce.version) }) }}</p>
      <div v-if="page" class="terms my-4 min-h-0 flex-1 overflow-y-auto rounded-xl border bg-background p-4 text-sm leading-relaxed" :lang="page.language">
        <PageText :source="page.text" :values="{ termsDate: date(page.version), services }" />
      </div>
      <p v-else-if="loadFailed" class="text-sm" role="alert">
        {{ t('termsAcceptance.loadFailed') }}
        <a v-if="inForce" :href="link(inForce.version)" target="_blank" class="font-bold text-primary underline">{{ t('termsAcceptance.readOnPage') }}</a>
      </p>
      <p class="mt-0 mb-4 text-xs text-muted-foreground">{{ t('termsAcceptance.otherwise') }}</p>
      <FormMessage :error="error" />
      <div class="flex flex-wrap justify-end gap-3">
        <Button variant="ghost" :disabled="busy" data-terms-sign-out @click="signOut">{{ t('termsAcceptance.signOut') }}</Button>
        <Button variant="ghost" class="text-destructive" :disabled="busy" data-terms-delete @click="deleting = true">{{ t('termsAcceptance.deleteAccount') }}</Button>
        <Button :disabled="busy || !inForce" data-terms-accept @click="acceptInForce">{{ t('termsAcceptance.accept') }}</Button>
      </div>
    </section>
  </div>
  <!-- The same question as in the settings, with the password. -->
  <ConfirmDialog
    v-if="mustAccept && deleting"
    :title="t('deleteAccountTitle')"
    :description="t('deleteAccountDescription')"
    :confirm-label="t('deleteAccount')"
    :cancel-label="t('cancel')"
    :busy="busy"
    :error="deleteError"
    @confirm="removeAccount"
    @cancel="deleting = false"
  >
    <Input v-model="deletePassword" type="password" autocomplete="current-password" required :placeholder="t('currentPassword')" />
  </ConfirmDialog>
  <aside
    v-if="noticed"
    class="fixed inset-x-4 bottom-[calc(var(--mobile-navigation-height)+1rem)] z-40 mx-auto max-w-xl rounded-xl border border-l-8 border-l-primary bg-card p-4 shadow-xl sm:bottom-4"
    data-terms-notice
  >
    <p class="m-0 text-sm">
      {{ t(noticed.version === status?.upcoming?.version ? 'termsAcceptance.noticeUpcoming' : 'termsAcceptance.noticeInForce', { date: date(noticed.version) }) }}
      <a :href="link(noticed.version)" class="font-bold text-primary underline">{{ t('termsAcceptance.read') }}</a>
    </p>
    <FormMessage :error="error" />
    <div class="mt-3 flex justify-end gap-2">
      <Button size="sm" variant="ghost" :disabled="busy" data-terms-dismiss @click="closeNotice">{{ t('termsAcceptance.dismiss') }}</Button>
      <Button size="sm" :disabled="busy" data-terms-accept @click="acceptNoticed">{{ t('termsAcceptance.acceptNow') }}</Button>
    </div>
  </aside>
</template>

<style scoped>
.terms :deep(h1) { margin: 0 0 0.75rem; font-size: 1.5rem; font-weight: 900; }
.terms :deep(h2) { margin: 1.5rem 0 0.5rem; font-size: 1.05rem; font-weight: 800; }
.terms :deep(p) { margin: 0 0 0.75rem; }
.terms :deep(ul) { margin: 0 0 0.75rem; padding-left: 1.25rem; list-style: disc; }
.terms :deep(a) { color: var(--primary); text-decoration: underline; }
</style>
