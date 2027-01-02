<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import StaleVersionNotice from '../../../shared/components/StaleVersionNotice.vue'
import type { Outcome } from '../../../shared/api/client'
import {
  changePersonStatus,
  fetchPersonAccess,
  linkElement,
  removeIdentity,
  resetPassword,
  resetSecondFactors,
  type Person,
  type PersonAccess,
  type PersonIdentity,
  type ShownPassword,
} from '../api/persons'
import { personRejectionMessage, type PersonAction } from '../state/personMessages'

// The confirmation of a change that takes something away from a person or gives it back (US-191 AC2 to AC5; design D5 of
// us-191-administer-persons). It reads the numbers when it opens and names what ends before anything is changed.
export type PersonChange = 'activate' | 'deactivate' | 'offboard' | 'reset-password' | 'reset-factors' | 'unbind' | 'unlink'

const props = defineProps<{ change: PersonChange; person: Person; identity?: PersonIdentity; providerName?: string; elementName?: string; fetchFn?: typeof fetch }>()
const emit = defineEmits<{ done: [password?: ShownPassword]; cancel: []; reload: [] }>()
const { t } = useI18n()

const REASON_LENGTH = 500
const STATUS = { activate: 'active', deactivate: 'inactive', offboard: 'offboarded' } as const

const access = ref<PersonAccess>()
const reason = ref('')
const failure = ref<string>()
const stale = ref(false)
const working = ref(false)

const ends = computed(() => ['deactivate', 'offboard', 'reset-password', 'reset-factors'].includes(props.change))
const takesReason = computed(() => ends.value || props.change === 'activate')
const reasonLength = computed(() => reason.value.trim().length)
const ready = computed(() => (!ends.value || access.value !== undefined) && reasonLength.value <= REASON_LENGTH)
const action = computed<PersonAction>(() => (props.change in STATUS ? 'status' : (props.change as PersonAction)))
const consequences = computed(() => {
  const now = access.value
  if (!ends.value || !now) return []
  const list = [t('person.ends.sessions', { count: now.openSessions }, now.openSessions)]
  if (props.change === 'offboard') list.push(t('person.ends.roles', { count: now.roleAssignments }, now.roleAssignments))
  if (props.change === 'reset-factors') list.unshift(t('person.ends.factors', { count: now.secondFactors }, now.secondFactors))
  return list
})

onMounted(async () => {
  if (!ends.value) return
  try {
    access.value = await fetchPersonAccess(props.person.id, props.fetchFn)
  } catch {
    failure.value = t('person.loadFailed')
  }
})

function run(): Promise<Outcome<unknown>> {
  const text = reason.value.trim()
  switch (props.change) {
    case 'reset-password':
      return resetPassword(props.person.id, text || undefined, props.fetchFn)
    case 'reset-factors':
      return resetSecondFactors(props.person.id, text || undefined, props.fetchFn)
    case 'unbind':
      return removeIdentity(props.person.id, props.identity!, props.fetchFn)
    case 'unlink':
      return linkElement(props.person, null, props.fetchFn)
    default:
      return changePersonStatus(props.person, STATUS[props.change], text || null, props.fetchFn)
  }
}

async function confirm() {
  if (!ready.value || working.value) return
  failure.value = undefined
  stale.value = false
  working.value = true
  try {
    const outcome = await run()
    if (outcome.ok) emit('done', props.change === 'reset-password' ? (outcome.value as ShownPassword) : undefined)
    else if (outcome.rejection.status === 412) stale.value = true
    else failure.value = personRejectionMessage(outcome.rejection, action.value)
  } catch {
    failure.value = t('common.backendUnreachable')
  } finally {
    working.value = false
  }
}
</script>

<template>
  <form class="flex flex-col gap-4" data-testid="person-change-dialog" @submit.prevent="confirm">
    <p class="text-sm">{{ t(`person.confirm.${change}`, { name: person.name, provider: providerName, element: elementName }) }}</p>
    <ul v-if="consequences.length > 0" class="list-disc pl-5 text-sm" data-testid="person-change-ends">
      <li v-for="item in consequences" :key="item">{{ item }}</li>
    </ul>
    <UAlert v-if="change === 'offboard'" color="warning" variant="subtle" icon="i-lucide-triangle-alert" :description="t('person.offboardFinal')" />
    <UFormField
      v-if="takesReason"
      :label="t('person.reason')"
      :description="t('person.reasonHint')"
      :error="reasonLength > REASON_LENGTH ? t('person.reasonTooLong', { max: REASON_LENGTH }) : undefined"
    >
      <UInput v-model="reason" class="w-full" data-testid="person-change-reason" />
    </UFormField>
    <StaleVersionNotice v-if="stale" @reload="emit('reload')" />
    <UAlert v-if="failure" color="error" variant="subtle" role="alert" :description="failure" data-testid="person-change-failure" />
    <div class="flex justify-end gap-2">
      <UButton color="neutral" variant="ghost" :label="t('common.cancel')" data-testid="person-change-cancel" @click="emit('cancel')" />
      <UButton
        type="submit"
        :color="change === 'activate' ? 'primary' : 'error'"
        :disabled="!ready"
        :loading="working"
        :label="t(`person.action.${change}`)"
        data-testid="person-change-ok"
      />
    </div>
  </form>
</template>
