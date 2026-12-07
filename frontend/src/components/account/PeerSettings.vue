<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { useAuth } from '../../composables/useAuth'
import { AccordionContent, AccordionItem, AccordionTrigger } from '../ui/accordion'

type LinkStatus = 'PENDING' | 'ACTIVE' | 'EMAIL_TAKEN' | 'USERNAME_TAKEN' | 'FAILED'
type Member = { name: string; url: string; status: LinkStatus | null }
type PeerAccount = { enabled: boolean; members: Member[] }

/**
 * The other Log apps of the same operator, where this account exists as well, with the same name,
 * address and password: each with a link, and whether the account has reached it. Shown only in a
 * federation.
 */
const { t } = useI18n()
const { apiFetch } = useAuth()
const account = ref<PeerAccount>()

onMounted(async () => {
  try {
    account.value = await apiFetch<PeerAccount>('/api/peer')
  } catch {
    account.value = undefined
  }
})
</script>

<template>
  <AccordionItem v-if="account?.enabled && account.members.length" value="peer" data-peer-settings>
    <AccordionTrigger>
      {{ t('federationTitle') }}
      <span class="text-sm font-normal text-muted-foreground">{{ t('federationSummary') }}</span>
    </AccordionTrigger>
    <AccordionContent>
      <p class="mt-0 text-sm text-muted-foreground">{{ t('federationHint') }}</p>
      <ul class="m-0 grid list-none gap-2 p-0">
        <li v-for="member in account.members" :key="member.name" class="flex flex-wrap items-baseline justify-between gap-2 border p-3" :data-member="member.name">
          <a :href="member.url" target="_blank" rel="noopener" class="font-bold text-primary hover:underline">{{ member.name }}</a>
          <span class="text-sm" :class="member.status && !['PENDING', 'ACTIVE'].includes(member.status) ? 'text-destructive' : 'text-muted-foreground'">
            {{ t(`federationStatus.${member.status ?? 'NONE'}`, { app: member.name }) }}
          </span>
        </li>
      </ul>
    </AccordionContent>
  </AccordionItem>
</template>
