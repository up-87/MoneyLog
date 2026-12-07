<script setup lang="ts">
import { useI18n } from 'vue-i18n'

const { t } = useI18n()
</script>

<template>
  <footer class="mx-auto mt-auto flex w-full max-w-7xl flex-wrap items-center justify-center gap-x-3 gap-y-1 px-4 py-8 text-center text-xs tracking-wide text-muted-foreground sm:px-6">
    <!-- On every page, also before the setup. -->
    <a href="/help" class="font-bold hover:text-foreground hover:underline" data-help-link>{{ t('help') }}</a>
    <span aria-hidden="true">·</span>
    <a href="/impressum" class="font-bold hover:text-foreground hover:underline" data-legal-link>{{ t('legalLink') }}</a>
    <span aria-hidden="true">·</span>
    <a href="/nutzungsbedingungen" class="font-bold hover:text-foreground hover:underline" data-terms-link>{{ t('termsLink') }}</a>
  </footer>
</template>
