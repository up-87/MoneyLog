<script lang="ts">
/** Whom the welcome was already shown to: it greets once and goes away with the first navigation. */
let welcomed: string | undefined
</script>

<script setup lang="ts">
import { defineAsyncComponent, onBeforeUnmount, onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { useAuth } from '../composables/useAuth'
import { Banner } from '../components/ui/banner'

// The administrator keeps no money, so its start page never loads what shows it.
const MoneyGlance = defineAsyncComponent(() => import('../components/money/MoneyGlance.vue'))

const { t } = useI18n()
const { apiFetch } = useAuth()
const props = defineProps<{
  username: string
  /** The administrator: it only looks after the installation. */
  managing?: boolean
  /** The administrator or a moderator: warned here about what the installation still lacks. */
  staff?: boolean
}>()
const showWelcome = ref(welcomed !== props.username)
/** What the administrator should still see to: the legal notice and switching on emails. */
type InstallationStatus = { legalNoticeComplete: boolean; mailEnabled: boolean }
const installation = ref<InstallationStatus>()

function dismissWelcome() {
  welcomed = props.username
  showWelcome.value = false
}

onMounted(() => {
  // The administrator and the moderators see here what the installation still lacks.
  if (props.staff || props.managing) {
    apiFetch<InstallationStatus>('/api/admin/installation').then(status => { installation.value = status }).catch(() => undefined)
  }
})
// Once seen, the welcome stays away for the rest of the visit.
onBeforeUnmount(() => { welcomed = props.username })
</script>

<template>
  <main class="mx-auto max-w-7xl px-4 py-10 sm:px-6">
    <!-- What the installation still lacks before others should use it: for the administrator and
         the moderators until it is fixed, with no way to close it. -->
    <ul v-if="installation && (!installation.legalNoticeComplete || !installation.mailEnabled)" class="mt-0 mb-8 grid list-none gap-3 p-0" data-installation-warnings>
      <li v-if="!installation.legalNoticeComplete" class="rounded-xl border border-warning-border bg-warning p-3 text-sm text-warning-foreground" role="alert" data-warning="legal-notice">
        {{ t(managing ? 'warningLegalNotice' : 'warningLegalNoticeModerator') }}
        <a v-if="managing" href="/settings" class="ml-1 font-bold underline">{{ t('warningLegalNoticeLink') }}</a>
      </li>
      <li v-if="!installation.mailEnabled" class="rounded-xl border border-warning-border bg-warning p-3 text-sm text-warning-foreground" role="alert" data-warning="mail">
        {{ t(managing ? 'warningMailDisabled' : 'warningMailDisabledModerator') }}
        <a v-if="managing" href="/settings" class="ml-1 font-bold underline">{{ t('warningMailLink') }}</a>
      </li>
    </ul>
    <Banner v-if="showWelcome" class="mb-14" :eyebrow="t(managing ? 'adminWelcomeEyebrow' : 'dashboardEyebrow')" data-welcome @close="dismissWelcome">
      <h1 class="m-0 text-4xl font-black tracking-tight sm:text-5xl">{{ t('dashboardWelcome', { name: username }) }}</h1>
      <p class="mt-4 mb-0 text-muted-foreground">{{ t(managing ? 'adminWelcomeIntro' : 'dashboardIntro') }}</p>
    </Banner>
    <MoneyGlance v-if="!managing" />
  </main>
</template>
