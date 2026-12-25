<script setup lang="ts">
import { useI18n } from 'vue-i18n'
import { answerLogout, logoutAsk } from './logout'

// "N changes made offline will be lost" (US-164 AC7, design D7): the question of the logout while changes are kept on this device.
const { t } = useI18n()
</script>

<template>
  <UModal :open="logoutAsk.open" :title="t('diagrams.offline.logoutTitle', { count: logoutAsk.count }, logoutAsk.count)" :description="t('diagrams.offline.logoutHint')" @update:open="(value: boolean) => !value && answerLogout(false)">
    <template #body>
      <div class="flex justify-end gap-2" data-testid="logout-offline">
        <UButton data-testid="logout-offline-cancel" color="neutral" variant="ghost" :label="t('common.cancel')" @click="answerLogout(false)" />
        <UButton data-testid="logout-offline-confirm" color="error" :label="t('common.logOut')" @click="answerLogout(true)" />
      </div>
    </template>
  </UModal>
</template>
