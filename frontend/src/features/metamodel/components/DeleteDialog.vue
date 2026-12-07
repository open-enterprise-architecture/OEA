<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import type { SolutionDecision, WriteOutcome } from '../api/metamodel'
import type { AffectedSolution } from '../../../shared/api/problem'
import CollisionWarning from './CollisionWarning.vue'
import SolutionDecisions from './SolutionDecisions.vue'
import { allDecided, chosenDecisions, type Decisions } from '../state/decisions'
import { rejectionMessage } from '../state/messages'

// Confirmation of a deletion in SCR-030 with the version read (design D4 of
// scr-030-metamodel-configuration): on 412 the dialog shows the current state and asks again. On
// 409 `solution-decision-required` it asks per affected active solution and sends the decisions
// with the next confirmation (US-154; design D12 of us-153-open-issues).
const props = defineProps<{
  title: string
  description: string
  warning?: string
  /** The message of a 409 `in-use` with the count, where the generic one does not fit (a layer). */
  inUse?: (count: number | undefined) => string
  version?: number
  run: (version: number, decisions: SolutionDecision[]) => Promise<WriteOutcome<void>>
}>()
const open = defineModel<boolean>('open', { required: true })
const emit = defineEmits<{ done: []; stale: [] }>()
const { t } = useI18n()

const failure = ref<string>()
const staleVersion = ref<number>()
const submitting = ref(false)
const affected = ref<AffectedSolution[]>([])
const decisions = ref<Decisions>({})
const decided = computed(() => allDecided(affected.value, decisions.value))

watch(open, (value) => {
  if (value) {
    failure.value = undefined
    staleVersion.value = undefined
    affected.value = []
    decisions.value = {}
  }
})

function chosen(): SolutionDecision[] {
  return chosenDecisions(affected.value, decisions.value)
}

async function confirm(version: number | undefined) {
  if (version === undefined) {
    return
  }
  failure.value = undefined
  submitting.value = true
  try {
    const outcome = await props.run(version, chosen())
    if (outcome.ok) {
      open.value = false
      emit('done')
    } else if (outcome.rejection.problemType === 'solution-decision-required') {
      affected.value = outcome.rejection.solutions ?? []
    } else if (outcome.rejection.problemType === 'stale-version') {
      staleVersion.value = outcome.rejection.currentVersion
      // the caller reloads and shows the current state in the slot
      emit('stale')
    } else if (outcome.rejection.problemType === 'in-use' && props.inUse) {
      failure.value = props.inUse(outcome.rejection.count)
    } else {
      failure.value = rejectionMessage(outcome.rejection)
    }
  } catch {
    failure.value = t('common.backendUnreachable')
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <UModal v-model:open="open" :title="title" :description="description">
    <template #body>
      <div class="flex flex-col gap-4" data-testid="delete-dialog">
        <UAlert v-if="warning" data-testid="delete-warning" color="warning" variant="subtle" :description="warning" />
        <UAlert v-if="failure" data-testid="delete-failure" color="error" variant="subtle" :description="failure" />
        <SolutionDecisions v-if="affected.length > 0" v-model="decisions" :solutions="affected" />
        <CollisionWarning
          v-if="staleVersion !== undefined"
          :overwrite-label="t('metamodel.collision.deleteAnyway')"
          @overwrite="confirm(staleVersion)"
          @discard="open = false"
        >
          <slot name="current" />
        </CollisionWarning>
        <div v-else class="flex justify-end gap-2">
          <UButton data-testid="delete-cancel" color="neutral" variant="ghost" :label="t('common.cancel')" @click="open = false" />
          <UButton
            data-testid="delete-confirm"
            color="error"
            :loading="submitting"
            :disabled="!decided"
            :label="t('metamodel.delete')"
            @click="confirm(version)"
          />
        </div>
      </div>
    </template>
  </UModal>
</template>
