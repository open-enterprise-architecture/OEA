<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { fetchHealth, type HealthStatus } from '../api/health'
import { fetchSetupRequired } from '../../identity/api/setup'
import StarterConfigurationCard from '../components/StarterConfigurationCard.vue'
import { useRefreshWhenShown } from '../../../shared/workspace/refresh'

const props = defineProps<{ fetchFn?: typeof fetch }>()
const { t } = useI18n()
const health = ref<HealthStatus | 'CHECKING'>('CHECKING')
const setupRequired = ref(false)

async function load() {
  const [status, required] = await Promise.all([fetchHealth(props.fetchFn), fetchSetupRequired(props.fetchFn)])
  health.value = status
  setupRequired.value = required
}

onMounted(load)
// a start page in a tab shows the state of the system as it is now when it is shown (design D8 of us-173-work-area-tabs)
useRefreshWhenShown(async (current) => {
  const [status, required] = await Promise.all([fetchHealth(props.fetchFn), fetchSetupRequired(props.fetchFn)])
  if (!current()) return
  health.value = status
  setupRequired.value = required
})
</script>

<template>
  <div class="mx-auto flex min-h-full max-w-3xl flex-col justify-center gap-6 p-8">
    <h1 class="text-3xl font-semibold text-highlighted">OEA – Open Enterprise Architecture</h1>
    <p class="text-muted">{{ t('start.intro') }}</p>
    <UAlert
      v-if="setupRequired"
      data-testid="setup-hint"
      color="warning"
      variant="subtle"
      :title="t('start.setupRequired')"
      :description="t('start.noAdmin')"
      :actions="[{ label: t('start.setUp'), to: '/setup' }]"
    />
    <StarterConfigurationCard :fetch-fn="props.fetchFn" />
    <div class="flex items-center gap-2">
      <span>{{ t('start.backend') }}</span>
      <UBadge
        data-testid="health"
        :color="health === 'UP' ? 'success' : health === 'DOWN' ? 'error' : 'neutral'"
        variant="subtle"
        :icon="health === 'UP' ? 'i-lucide-circle-check' : 'i-lucide-circle-alert'"
        :label="health"
      />
    </div>
  </div>
</template>
