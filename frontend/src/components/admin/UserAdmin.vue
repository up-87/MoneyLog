<script setup lang="ts">
import { vTooltip } from '../../directives/tooltip'
import { computed, onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { useAuth, type Role } from '../../composables/useAuth'
import { formatDate } from '../../lib/dateFormat'
import ConfirmDialog from '../common/ConfirmDialog.vue'
import CheckIcon from '../ui/icons/CheckIcon.vue'
import CloseIcon from '../ui/icons/CloseIcon.vue'
import InfoIcon from '../ui/icons/InfoIcon.vue'
import { Button } from '../ui/button'
import { FormMessage } from '../ui/form-message'
import { useNotice } from '../../composables/useNotice'
import { Input } from '../ui/input'

/** Whether an account accepted the terms: CURRENT, the version in force is accepted; PENDING, it is not and need not be; REQUIRED, it is not and must be before the account goes on. */
type TermsState = 'CURRENT' | 'PENDING' | 'REQUIRED'
/** An account as the administrator and the moderators see it. */
type Account = {
  id: string; username: string; email?: string; role: Role; emailVerified: boolean; createdAt: string
  lastLoginAt?: string | null; terms?: { state: TermsState; lastAccepted: string | null }
}
const TERMS_ICONS = { CURRENT: CheckIcon, PENDING: InfoIcon, REQUIRED: CloseIcon }
const TERMS_CLASSES = { CURRENT: 'text-foreground', PENDING: 'text-muted-foreground', REQUIRED: 'text-destructive' }

/**
 * Every account of MoneyLog. Moderators delete ordinary accounts; the administrator also names
 * moderators and may delete them. Nobody deletes the administrator, and one's own account is
 * deleted in the settings.
 */
const { t, locale } = useI18n()
const { apiFetch, currentUser, isAdmin } = useAuth()
const accounts = ref<Account[]>([])
const search = ref('')
const busy = ref(false)
const error = ref('')
const { notify } = useNotice()
const pendingDelete = ref<Account>()
const deleteError = ref('')
/** What else deleting an account does: an email to its owner, and blocking its address. */
const sendEmail = ref(false)
const reason = ref('')
const block = ref(false)
const blockPattern = ref('')

function askDelete(account: Account) {
  pendingDelete.value = account
  deleteError.value = ''
  sendEmail.value = false
  reason.value = ''
  block.value = false
  blockPattern.value = account.email ?? ''
}

const shown = computed(() => {
  const text = search.value.trim().toLocaleLowerCase()
  return accounts.value.filter(account => !text || account.username.toLocaleLowerCase().includes(text) || account.email?.toLocaleLowerCase().includes(text))
})

/** A day as the reader writes it, or "never" where there is none. */
function day(value?: string | null) {
  return value ? formatDate(value.slice(0, 10), 'DAY', locale.value) : t('translationAdmin.accountTerms.never')
}

/** What the icon says on hover: the version accepted last, the one in force where the account is up to date. */
function termsText(account: Account) {
  const version = day(account.terms?.lastAccepted)
  return account.terms?.state === 'CURRENT'
    ? t('translationAdmin.accountTerms.current', { version })
    : t('translationAdmin.accountTerms.notCurrent', { version })
}

function deletable(account: Account) {
  return account.username !== currentUser.value && account.role !== 'ADMIN' && (isAdmin.value || account.role === 'USER')
}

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

function changeRole(account: Account, role: Role) {
  return run(async () => {
    const changed = await apiFetch<Account>(`/api/admin/users/${account.id}/role`, {
      method: 'PUT',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ role }),
    })
    accounts.value = accounts.value.map(item => item.id === changed.id ? changed : item)
    notify(t(role === 'MODERATOR' ? 'userMadeModerator' : 'userNoLongerModerator', { name: account.username }))
  })
}

async function confirmDelete() {
  const account = pendingDelete.value!
  busy.value = true
  deleteError.value = ''
  try {
    const result = await apiFetch<{ mailsFailed: number }>(`/api/admin/users/${account.id}`, {
      method: 'DELETE',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({
        sendEmail: sendEmail.value,
        reason: sendEmail.value ? reason.value.trim() || undefined : undefined,
        blockPattern: block.value ? blockPattern.value.trim() : undefined,
      }),
    })
    accounts.value = accounts.value.filter(item => item.id !== account.id)
    pendingDelete.value = undefined
    notify(t('userDeleted', { name: account.username }))
    if (result?.mailsFailed) notify(t('mailsFailed', { count: result.mailsFailed }, result.mailsFailed))
  } catch (cause) {
    deleteError.value = cause instanceof Error ? cause.message : t('requestFailed')
  } finally {
    busy.value = false
  }
}

onMounted(() => run(async () => {
  accounts.value = await apiFetch<Account[]>('/api/admin/users')
}))
</script>

<template>
  <div class="grid gap-4" data-user-admin>
    <Input v-model="search" class="max-w-sm" :placeholder="t('searchUsers')" :aria-label="t('searchUsers')" data-user-search />
    <FormMessage :error="error" />
    <!-- On a phone each account is a card: name and role, then the address, the date and what can be done. -->
    <div class="overflow-x-auto rounded-2xl border bg-card">
      <table class="w-full text-sm max-sm:block">
        <thead class="text-left text-xs tracking-wide text-muted-foreground uppercase max-sm:hidden">
          <tr>
            <th class="p-3">{{ t('username') }}</th>
            <th class="p-3">{{ t('email') }}</th>
            <th class="p-3">{{ t('userRole') }}</th>
            <th class="p-3">{{ t('userSince') }}</th>
            <th class="p-3">{{ t('translationAdmin.accountTerms.lastSignIn') }}</th>
            <th class="p-3" />
          </tr>
        </thead>
        <tbody class="max-sm:block">
          <tr v-for="account in shown" :key="account.id" class="border-t max-sm:grid max-sm:grid-cols-[1fr_auto] max-sm:gap-x-3 max-sm:gap-y-1 max-sm:p-4 max-sm:first:border-t-0" :data-user="account.username">
            <td class="p-3 font-bold max-sm:min-w-0 max-sm:p-0"><a :href="`/user/${encodeURIComponent(account.username)}`" class="break-all hover:underline">{{ account.username }}</a>
              <!-- The text sits on a span around the icon, which is hidden from screen readers. -->
              <span
                v-if="account.terms" :class="['ml-2 inline-block align-text-bottom', TERMS_CLASSES[account.terms.state]]"
                role="img" v-tooltip="termsText(account)" :aria-label="termsText(account)" :data-terms-state="account.terms.state"
              ><component :is="TERMS_ICONS[account.terms.state]" class="size-4" /></span>
            </td>
            <td class="p-3 max-sm:col-span-2 max-sm:p-0 max-sm:break-all">
              {{ account.email ?? '–' }}
              <span v-if="account.email && !account.emailVerified" class="ml-1 rounded-none bg-muted px-2 py-0.5 text-xs whitespace-nowrap text-muted-foreground">{{ t('userUnconfirmed') }}</span>
            </td>
            <td class="p-3 max-sm:col-start-2 max-sm:row-start-1 max-sm:p-0 max-sm:text-xs max-sm:font-bold max-sm:text-muted-foreground max-sm:uppercase">{{ t(`userRoles.${account.role}`) }}</td>
            <td class="p-3 whitespace-nowrap max-sm:col-span-2 max-sm:p-0 max-sm:text-xs max-sm:text-muted-foreground"><span class="sm:hidden">{{ t('userSince') }}&nbsp;</span>{{ formatDate(account.createdAt.slice(0, 10), 'DAY', locale) }}</td>
            <td class="p-3 whitespace-nowrap max-sm:col-span-2 max-sm:p-0 max-sm:text-xs max-sm:text-muted-foreground" data-last-sign-in><span class="sm:hidden">{{ t('translationAdmin.accountTerms.lastSignIn') }}&nbsp;</span>{{ day(account.lastLoginAt) }}</td>
            <td class="p-3 max-sm:col-span-2 max-sm:p-0">
              <span class="flex flex-wrap justify-end gap-1 max-sm:-ml-3 max-sm:justify-start">
                <Button
                  v-if="isAdmin && account.role === 'USER'"
                  type="button" variant="ghost" size="sm" :disabled="busy" data-make-moderator
                  @click="changeRole(account, 'MODERATOR')"
                >{{ t('makeModerator') }}</Button>
                <Button
                  v-else-if="isAdmin && account.role === 'MODERATOR'"
                  type="button" variant="ghost" size="sm" :disabled="busy" data-remove-moderator
                  @click="changeRole(account, 'USER')"
                >{{ t('removeModerator') }}</Button>
                <Button
                  v-if="deletable(account)"
                  type="button" variant="ghost" size="sm" class="text-destructive" :disabled="busy" data-delete-user
                  @click="askDelete(account)"
                >{{ t('delete') }}</Button>
              </span>
            </td>
          </tr>
        </tbody>
      </table>
    </div>
    <p class="m-0 text-xs text-muted-foreground">{{ t(isAdmin ? 'userAdminHintAdmin' : 'userAdminHintModerator') }}</p>
    <ConfirmDialog
      v-if="pendingDelete"
      :title="t('deleteUserTitle', { name: pendingDelete.username })"
      :description="t('deleteUserDescription')"
      :confirm-label="t('delete')"
      :cancel-label="t('cancel')"
      :busy="busy"
      :error="deleteError"
      @confirm="confirmDelete"
      @cancel="pendingDelete = undefined"
    >
      <div class="mt-4 grid gap-3 text-sm">
        <template v-if="pendingDelete.email && pendingDelete.emailVerified">
          <label class="flex items-center gap-2 font-bold"><input v-model="sendEmail" type="checkbox" data-delete-send-email />{{ t('deleteUserSendEmail') }}</label>
          <label v-if="sendEmail" class="grid gap-1.5 font-bold">{{ t('removalReason') }}
            <textarea v-model="reason" rows="3" maxlength="2000" class="w-full rounded-md border bg-background p-3 font-normal" data-delete-reason />
          </label>
        </template>
        <template v-if="pendingDelete.email">
          <label class="flex items-center gap-2 font-bold"><input v-model="block" type="checkbox" data-delete-block />{{ t('deleteUserBlock') }}</label>
          <label v-if="block" class="grid gap-1.5 font-bold">{{ t('emailBlockPattern') }}
            <Input v-model="blockPattern" maxlength="255" data-delete-block-pattern />
            <span class="text-xs font-normal text-muted-foreground">{{ t('emailPatternHint') }}</span>
          </label>
        </template>
      </div>
    </ConfirmDialog>
  </div>
</template>
