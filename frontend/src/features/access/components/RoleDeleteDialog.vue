<script setup lang="ts">
import { computed, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import StaleVersionNotice from '../../../shared/components/StaleVersionNotice.vue'
import type { RoleUsage } from '../../../shared/api/problem'
import { deleteAuthorizationRole, type AuthorizationRole } from '../api/roles'
import { roleRejectionMessage } from '../state/messages'

// The confirmation of "Delete" on SCR-039 (US-183 AC2, AC3; design D6 of us-183-change-delete-custom-role). When something
// still uses the role, the dialog stays open and names it.
const props = defineProps<{ role: AuthorizationRole; fetchFn?: typeof fetch }>()
const emit = defineEmits<{ deleted: []; cancel: []; reload: [] }>()
const { t } = useI18n()

const failure = ref<string>()
const usage = ref<RoleUsage>()
const stale = ref(false)
const working = ref(false)

const uses = computed(() => {
  const current = usage.value
  if (!current) return []
  const counted = (['persons', 'serviceAccounts', 'idpGroupMappings', 'properties'] as const)
    .filter((key) => current[key] > 0)
    .map((key) => t(`roles.usage.${key}`, { count: current[key] }, current[key]))
  const lists = (['overrideList', 'secondFactorExemption'] as const).filter((key) => current[key]).map((key) => t(`roles.usage.${key}`))
  return [...counted, ...lists]
})

async function confirm() {
  failure.value = undefined
  usage.value = undefined
  stale.value = false
  working.value = true
  try {
    const outcome = await deleteAuthorizationRole(props.role.id, props.role.version, props.fetchFn)
    if (outcome.ok) {
      emit('deleted')
    } else if (outcome.rejection.status === 412) {
      stale.value = true
    } else if (outcome.rejection.usage) {
      usage.value = outcome.rejection.usage
    } else {
      failure.value = roleRejectionMessage(outcome.rejection, t('roles.deleteFailed'))
    }
  } catch {
    failure.value = t('roles.deleteFailed')
  } finally {
    working.value = false
  }
}
</script>

<template>
  <div class="flex flex-col gap-4" data-testid="role-delete-dialog">
    <p class="text-sm">{{ t('roles.deleteText', { id: role.id }) }}</p>
    <StaleVersionNotice v-if="stale" @reload="emit('reload')" />
    <UAlert v-if="usage" data-testid="role-in-use" color="warning" variant="subtle" icon="i-lucide-link" role="alert">
      <template #description>
        <p>{{ t('roles.inUse') }}</p>
        <ul class="list-disc pl-5">
          <li v-for="use in uses" :key="use" data-testid="role-use">{{ use }}</li>
        </ul>
      </template>
    </UAlert>
    <UAlert v-if="failure" data-testid="role-delete-failure" color="error" variant="subtle" role="alert" :description="failure" />
    <div class="flex justify-end gap-2">
      <UButton data-testid="role-delete-cancel" color="neutral" variant="ghost" :label="t('common.cancel')" @click="emit('cancel')" />
      <UButton data-testid="role-delete-ok" color="error" :loading="working" :label="t('roles.delete')" @click="confirm" />
    </div>
  </div>
</template>
