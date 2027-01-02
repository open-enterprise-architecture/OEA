<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { ruleLabel, searchCandidates, type MandatoryConnection } from '../state/mandatoryConnections'
import type { ReferenceChoice } from './PropertyInput.vue'

// The entity at the other end of a mandatory connection, chosen from the candidates the server finds for it (US-069, design D2 of
// us-069-capture-entity-in-catalog). Used for a new entity and for one that lacks the connection.
const props = defineProps<{ rule: MandatoryConnection; disabled?: boolean; invalid?: boolean; fetchFn?: typeof fetch }>()
const model = defineModel<ReferenceChoice>()

const found = ref<ReferenceChoice[]>([])
let latest = 0

const items = computed(() => {
  const chosen = model.value
  return chosen && !found.value.some((entry) => entry.value === chosen.value) ? [chosen, ...found.value] : found.value
})

async function search(term = '') {
  const current = ++latest
  const choices = await searchCandidates(props.rule.id, term, props.fetchFn).catch(() => [])
  if (current === latest) found.value = choices
}
onMounted(() => search())
</script>

<template>
  <USelectMenu
    :model-value="model?.value"
    :items="items"
    value-key="value"
    :ignore-filter="true"
    class="w-full"
    :disabled="disabled"
    :highlight="invalid"
    :aria-label="ruleLabel(rule)"
    @update:model-value="(value: string | undefined) => (model = items.find((entry) => entry.value === value))"
    @update:search-term="(term: string) => search(term)"
  />
</template>
