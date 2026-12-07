<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { FormMessage } from '@/components/ui/form-message'
import { useNotice } from '@/composables/useNotice'
import { useI18n } from 'vue-i18n'
import { useAuth } from '../composables/useAuth'
import LocalizedDateInput from '../components/common/LocalizedDateInput.vue'
import CountryPicker from '../components/common/CountryPicker.vue'
import { browserCountry } from '../lib/browserCountry'
import { countryName } from '../lib/countries'

type Gender = 'UNSPECIFIED' | 'MALE' | 'FEMALE' | 'DIVERSE'
type Profile = { birthDate?: string; gender: Gender; country?: string | null }
const genders: Gender[] = ['UNSPECIFIED', 'MALE', 'FEMALE', 'DIVERSE']
defineProps<{ username: string }>()
const { t, locale } = useI18n()
const { apiFetch } = useAuth()
const { notify } = useNotice()
const suggestedCountry = browserCountry()
const profile = ref<Profile>({ gender: 'UNSPECIFIED' })
const feedback = reactive<{ error?: string }>({})

onMounted(async () => {
  try {
    profile.value = await apiFetch<Profile>('/api/profile')
  } catch {
    // The form stays empty; saving tells what went wrong.
  }
})

// Like the settings, the profile is saved as it changes, one change after the other so that none
// overtakes an earlier one; only the last says it is saved.
let saving = Promise.resolve()
let pendingSaves = 0

function changeProfile(change: Partial<Profile>) {
  if ((Object.keys(change) as (keyof Profile)[]).every(key => (change[key] ?? undefined) === (profile.value[key] ?? undefined))) return
  profile.value = { ...profile.value, ...change }
  const body = JSON.stringify(profile.value)
  feedback.error = undefined
  pendingSaves++
  saving = saving.then(async () => {
    try {
      await apiFetch<Profile>('/api/profile', { method: 'PUT', headers: { 'Content-Type': 'application/json' }, body })
      if (pendingSaves === 1 && !feedback.error) notify(t('profileUpdated'))
    } catch (cause) {
      feedback.error = cause instanceof Error ? cause.message : t('requestFailed')
    } finally {
      pendingSaves--
    }
  })
  return saving
}
</script>

<template>
  <main class="mx-auto max-w-5xl px-4 py-10 sm:px-6">
    <p class="mb-2 text-xs font-black tracking-[.16em] text-primary uppercase">{{ t('account') }}</p>
    <h1 class="m-0 text-4xl font-black tracking-tight">{{ t('yourProfile') }}</h1>

    <section class="mt-8 rounded-3xl border bg-card p-6 shadow-sm">
      <div class="flex flex-wrap items-start gap-5">
        <div class="grid size-16 place-items-center rounded-2xl bg-primary text-2xl font-black text-primary-foreground">{{ username.slice(0, 1).toUpperCase() }}</div>
        <div><h2 class="mt-1 mb-1 text-xl font-black">{{ username }}</h2><p class="m-0 text-sm text-muted-foreground">{{ t('moneyLogMember') }}</p></div>
      </div>
      <!-- Every change is saved at once; the form has no button. -->
      <form class="mt-6 grid gap-4 border-t pt-5 sm:grid-cols-2" data-testid="personal-profile" @submit.prevent>
        <label class="grid gap-1.5 text-sm font-bold">{{ t('birthDate') }}<LocalizedDateInput :model-value="profile.birthDate" :locale="locale" @update:model-value="changeProfile({ birthDate: $event })" /></label>
        <label class="grid gap-1.5 text-sm font-bold">{{ t('gender') }}
          <select :value="profile.gender" class="h-10 rounded-md border bg-background px-3 font-normal" @change="changeProfile({ gender: ($event.target as HTMLSelectElement).value as Gender })">
            <option v-for="gender in genders" :key="gender" :value="gender">{{ t(`genderOption.${gender}`) }}</option>
          </select>
        </label>
        <div class="grid gap-1.5 text-sm font-bold sm:col-span-2">
          <label for="profile-country">{{ t('country') }}</label>
          <CountryPicker
            id="profile-country"
            :model-value="profile.country ?? undefined"
            :none-label="suggestedCountry ? t('countryFromBrowser', { country: countryName(suggestedCountry, locale) }) : t('countryNone')"
            @update:model-value="changeProfile({ country: $event })"
          />
          <span class="text-xs font-normal text-muted-foreground">{{ t('countryHint') }}</span>
        </div>
        <FormMessage class="sm:col-span-2" v-bind="feedback" />
      </form>
    </section>
  </main>
</template>
