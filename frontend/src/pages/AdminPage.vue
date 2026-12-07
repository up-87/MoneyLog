<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRoute } from 'vue-router'
import { useAuth } from '../composables/useAuth'
import { useClickOutside } from '../composables/useClickOutside'
import ChevronDownIcon from '../components/ui/icons/ChevronDownIcon.vue'
import ActivityLogAdmin from '../components/admin/ActivityLogAdmin.vue'
import EmailBlockAdmin from '../components/admin/EmailBlockAdmin.vue'
import TranslationAdmin from '../components/admin/TranslationAdmin.vue'
import UserAdmin from '../components/admin/UserAdmin.vue'

/**
 * Where the administrator and the moderators look after MoneyLog: its accounts, what happened in it
 * and the addresses that cannot register, and, for the administrator, its languages.
 */
const { t } = useI18n()
const { isAdmin } = useAuth()
const route = useRoute()

/** The topics of the menu: the accounts and their moderation, then, for the administrator, the languages. */
const TOPIC_GROUPS = [
  ['USERS', 'LOG', 'BLOCKLIST'],
  ['TRANSLATIONS'],
] as const
type Topic = (typeof TOPIC_GROUPS)[number][number]
const TOPICS: readonly Topic[] = TOPIC_GROUPS.flat()
function isTopic(value: unknown): value is Topic {
  return TOPICS.includes(value as Topic)
}
const topicGroups = computed(() => TOPIC_GROUPS.filter(group => isAdmin.value || !group.includes('TRANSLATIONS' as never)))
/** The topic shown; a link may name one. */
const askedTopic = route?.query.tab
const topic = ref<Topic>(isTopic(askedTopic) ? askedTopic : 'USERS')
const topicMenu = ref<HTMLDetailsElement | null>(null)

function closeTopics() {
  topicMenu.value?.removeAttribute('open')
}

function choose(chosen: Topic) {
  topic.value = chosen
  closeTopics()
}

useClickOutside(topicMenu, closeTopics)

function closeTopicsOnEscape(event: KeyboardEvent) {
  if (event.key === 'Escape') closeTopics()
}

watch(() => route?.query.tab, tab => { if (isTopic(tab)) topic.value = tab })
onMounted(() => document.addEventListener('keydown', closeTopicsOnEscape))
onBeforeUnmount(() => document.removeEventListener('keydown', closeTopicsOnEscape))
</script>

<template>
  <main class="mx-auto grid max-w-5xl gap-6 px-4 py-6 sm:px-6 sm:py-10" data-admin-page>
    <div>
      <h1 class="m-0 text-2xl font-black sm:text-3xl">{{ t('administration') }}</h1>
      <p class="mt-2 mb-0 text-sm text-muted-foreground">{{ t('administrationIntro') }}</p>
    </div>

    <!-- The topics in a menu of their own: the accounts and their moderation, then the languages. -->
    <details ref="topicMenu" class="group relative w-fit" data-admin-topics>
      <summary
        class="flex min-w-56 cursor-pointer list-none items-center justify-between gap-3 rounded-xl border bg-card px-4 py-2.5 text-sm font-bold shadow-sm transition hover:border-primary group-open:border-primary [&::-webkit-details-marker]:hidden"
        aria-haspopup="listbox"
        data-admin-topic
      >
        {{ t(`adminTopic.${topic}`) }}
        <ChevronDownIcon class="size-4 shrink-0 text-muted-foreground transition-transform group-open:rotate-180" />
      </summary>
      <div class="absolute top-full left-0 z-30 mt-2 grid w-full min-w-56 gap-1 rounded-xl border bg-card/98 p-2 shadow-xl backdrop-blur-xl" role="listbox" :aria-label="t('administration')">
        <template v-for="(group, index) in topicGroups" :key="index">
          <div v-if="index" class="my-1 border-t" />
          <button
            v-for="key in group"
            :key="key"
            type="button"
            role="option"
            :aria-selected="topic === key"
            class="flex w-full items-center rounded-lg px-3 py-2 text-left text-sm font-bold"
            :class="topic === key ? 'bg-primary text-primary-foreground' : 'hover:bg-muted'"
            :data-admin-topic-option="key"
            @click="choose(key)"
          >{{ t(`adminTopic.${key}`) }}</button>
        </template>
      </div>
    </details>
    <UserAdmin v-if="topic === 'USERS'" />
    <ActivityLogAdmin v-else-if="topic === 'LOG'" />
    <EmailBlockAdmin v-else-if="topic === 'BLOCKLIST'" />
    <TranslationAdmin v-else-if="topic === 'TRANSLATIONS' && isAdmin" />
  </main>
</template>
