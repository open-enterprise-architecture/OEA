<script setup lang="ts">
import { reactive } from 'vue'
import { useI18n } from 'vue-i18n'
import { createConnection } from '../../../shared/api/entityDetails'
import { rateLimitMessage } from '../../../shared/api/problem'
import { ruleLabel, type MandatoryConnection } from '../state/mandatoryConnections'
import MandatoryConnectionInput from './MandatoryConnectionInput.vue'
import type { ReferenceChoice } from './PropertyInput.vue'

// The mandatory connections an existing entity lacks (US-069, design D6 of us-069-capture-entity-in-catalog), in the properties panel and
// in the panel of the canvas: the entity at the other end is chosen, and "Add connection" writes the connection at once.
const props = defineProps<{ entityId: number; rules: MandatoryConnection[]; fetchFn?: typeof fetch }>()
const emit = defineEmits<{ added: [] }>()
const { t } = useI18n()

interface Entry {
  choice?: ReferenceChoice
  error?: string
  working?: boolean
}
const entries = reactive<Record<string, Entry>>({})
const entry = (ruleId: string): Entry => entries[ruleId] ?? {}

function choose(ruleId: string, choice: ReferenceChoice | undefined) {
  entries[ruleId] = { choice }
}

async function add(rule: MandatoryConnection) {
  const choice = entry(rule.id).choice
  if (entry(rule.id).working) return
  if (!choice) {
    entries[rule.id] = { error: t('entityDetails.connection.choose') }
    return
  }
  entries[rule.id] = { choice, working: true }
  const other = Number(choice.value)
  const [source, target] = rule.direction === 'outgoing' ? [props.entityId, other] : [other, props.entityId]
  try {
    const outcome = await createConnection(rule.connectionMetatype.id, source, target, props.fetchFn)
    if (outcome.ok) {
      delete entries[rule.id]
      emit('added')
      return
    }
    const { rejection } = outcome
    const reason = rejection.status === 403 ? t('entityDetails.connection.forbidden') : (rateLimitMessage(rejection) ?? rejection.errors?.[0]?.message)
    entries[rule.id] = { choice, error: reason ?? t('entityDetails.connection.failed') }
  } catch {
    entries[rule.id] = { choice, error: t('entityDetails.connection.unreachable') }
  }
}
</script>

<template>
  <div v-if="rules.length > 0" class="flex flex-col gap-3" data-testid="missing-connections">
    <UFormField
      v-for="rule in rules"
      :key="rule.id"
      :label="ruleLabel(rule)"
      required
      :error="entry(rule.id).error"
      :data-field="rule.id"
      data-testid="missing-connection"
    >
      <div class="flex flex-wrap items-center gap-2">
        <MandatoryConnectionInput
          class="min-w-0 flex-1"
          :model-value="entry(rule.id).choice"
          :rule="rule"
          :disabled="entry(rule.id).working"
          :invalid="!!entry(rule.id).error"
          :fetch-fn="fetchFn"
          @update:model-value="(choice) => choose(rule.id, choice)"
        />
        <UButton size="xs" icon="i-lucide-plus" :loading="entry(rule.id).working" :label="t('entityDetails.connection.add')" data-testid="missing-connection-add" @click="add(rule)" />
      </div>
    </UFormField>
  </div>
</template>
