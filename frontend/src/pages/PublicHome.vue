<script setup lang="ts">
import LoginPage from './LoginPage.vue'
import { useI18n } from 'vue-i18n'

defineProps<{ verifyLink?: { account: string; code: string }; resetLink?: { account: string; code: string } }>()
const { t } = useI18n()
</script>

<template>
  <div>
    <section class="mx-auto grid max-w-7xl items-center gap-10 px-4 py-14 sm:px-6 lg:grid-cols-[1.15fr_.85fr] lg:py-20">
      <div>
        <p class="mb-3 text-xs font-black tracking-[.18em] text-primary uppercase">{{ t('publicEyebrow') }}</p>
        <h1 class="m-0 max-w-3xl text-[clamp(2.6rem,7vw,5.5rem)] leading-[.95] font-black tracking-[-.065em]">{{ t('publicTitle') }}</h1>
        <p class="mt-6 max-w-xl text-lg leading-relaxed text-muted-foreground">{{ t('publicIntro') }}</p>
      </div>
      <!-- Beside the introduction the box sits at the right edge, under the settings menu. -->
      <LoginPage class="lg:justify-items-end" :verify-link="verifyLink" :reset-link="resetLink" />
    </section>
  </div>
</template>
