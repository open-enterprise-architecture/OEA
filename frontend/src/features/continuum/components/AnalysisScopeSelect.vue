<script setup lang="ts">
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'
import type { ContinuumAnalysisPlateau } from '../api/continuum'

// The scope of the conformance analysis (SCR-036; UC-20 A4, design D9 of us-118-abb-coverage): the whole repository, a plateau that
// is not realized, or an active solution. The value is `repository`, `plateau:<id>` or `solution:<id>`.
const props = defineProps<{ modelValue: string; plateaus: ContinuumAnalysisPlateau[]; solutions: { id: string; name: string }[] }>()
const emit = defineEmits<{ 'update:modelValue': [value: string] }>()
const { t } = useI18n()

const items = computed(() => [
  { label: t('continuum.analysis.scope.repository'), value: 'repository' },
  ...(props.plateaus.length > 0
    ? [{ type: 'label' as const, label: t('continuum.analysis.scope.plateaus') }, ...props.plateaus.map((plateau) => ({ label: plateau.name, value: `plateau:${plateau.id}` }))]
    : []),
  ...(props.solutions.length > 0
    ? [{ type: 'label' as const, label: t('continuum.analysis.scope.solutions') }, ...props.solutions.map((solution) => ({ label: solution.name, value: `solution:${solution.id}` }))]
    : []),
])
</script>

<template>
  <UFormField :label="t('continuum.analysis.scope.label')">
    <USelect
      :model-value="modelValue"
      :items="items"
      class="w-72"
      data-testid="analysis-scope"
      @update:model-value="emit('update:modelValue', String($event))"
    />
  </UFormField>
</template>
