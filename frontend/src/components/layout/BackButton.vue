<script setup lang="ts">
import { useI18n } from 'vue-i18n'

/**
 * Goes back to where the visitor came from inside the app. Opened from outside, e.g. through a
 * shared link, there is nothing to go back to and the button stays away.
 */
const { t } = useI18n()
const sameOriginReferrer = (() => {
  try {
    return !!document.referrer && new URL(document.referrer).origin === window.location.origin
  } catch {
    return false
  }
})()
const canGoBack = !!window.history.state?.back || sameOriginReferrer

function goBack() {
  window.history.back()
}
</script>

<template>
  <button
    v-if="canGoBack"
    type="button"
    class="mb-6 inline-flex items-center gap-1.5 text-sm font-bold text-muted-foreground hover:text-primary"
    data-back
    @click="goBack"
  >
    <span aria-hidden="true">←</span>{{ t('back') }}
  </button>
</template>
