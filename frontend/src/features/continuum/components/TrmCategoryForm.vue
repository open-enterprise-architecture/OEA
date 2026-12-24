<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { listBuildingBlocks } from '../api/continuum'
import { createTrmCategory, TRM_LIMITS, updateTrmCategory, type TrmCategory, type TrmSbbRef } from '../api/trm'
import { rateLimitMessage, type Rejection } from '../../../shared/api/problem'
import { useUnsavedInputs } from '../../../shared/workspace/unsaved'

// The form of a TRM category (US-116, US-117; design D7 of us-115-trm-categories): name, description, evaluation criteria and the three
// lists of solution building blocks. An SBB chosen in one list is not offered in the others (the server refuses it as well,
// `TRM_SBB_NOT_EXCLUSIVE`); a list holds up to 100. The name and description of an imported category are read-only. A save sets the review date
// to today. A 422 keeps the input and shows each error at its field, 412 reloads the category.
const props = defineProps<{
  /** the category to edit; none creates a category under `parentId` */
  category?: TrmCategory
  parentId?: number | null
  parentName?: string
  fetchFn?: typeof fetch
}>()
const emit = defineEmits<{ saved: [category: TrmCategory]; stale: []; cancel: [] }>()
const { t } = useI18n()

const NONE = 'none'
const editing = computed(() => props.category !== undefined)
const imported = computed(() => props.category?.sourcePackage != null)

const name = ref(props.category?.name ?? '')
const description = ref(props.category?.description ?? '')
const criteria = ref(props.category?.evaluationCriteria ?? '')
const preferred = ref<string>(props.category?.preferredStandard ? String(props.category.preferredStandard.entityId) : NONE)
const accepted = ref<string[]>((props.category?.acceptedAlternatives ?? []).map((ref) => String(ref.entityId)))
const deprecated = ref<string[]>((props.category?.deprecatedOptions ?? []).map((ref) => String(ref.entityId)))
const fieldErrors = ref<Record<string, string>>({})
const failure = ref<string>()
const saving = ref(false)
const tooMany = ref<Record<'accepted' | 'deprecated', boolean>>({ accepted: false, deprecated: false })

// the names of the SBBs: the ones the category lists and the ones a search found
const known = ref<Record<string, string>>({})
const found = ref<{ label: string; value: string }[]>([])
let searching = 0

function remember(refs: (TrmSbbRef | null | undefined)[]) {
  for (const entry of refs) if (entry) known.value[String(entry.entityId)] = entry.name
}
remember([props.category?.preferredStandard, ...(props.category?.acceptedAlternatives ?? []), ...(props.category?.deprecatedOptions ?? [])])

async function search(term = '') {
  const current = ++searching
  const outcome = await listBuildingBlocks({ kind: 'sbb', q: term.slice(0, 100), pageSize: 20 }, props.fetchFn)
  if (current !== searching || !outcome.ok) return
  found.value = outcome.value.items.map((item) => ({ label: item.name, value: String(item.entityId) })).sort((a, b) => a.label.localeCompare(b.label))
  for (const item of found.value) known.value[item.value] = item.label
}
onMounted(() => void search())

const chosen = computed(() => ({
  preferred: preferred.value === NONE ? [] : [preferred.value],
  accepted: accepted.value,
  deprecated: deprecated.value,
}))

/** The candidates of a list: the found ones and the chosen ones, an SBB chosen in another list disabled. */
function choices(list: 'preferred' | 'accepted' | 'deprecated') {
  const others = (['preferred', 'accepted', 'deprecated'] as const).filter((other) => other !== list).flatMap((other) => chosen.value[other])
  const own = chosen.value[list].filter((id) => !found.value.some((entry) => entry.value === id)).map((id) => ({ label: known.value[id] ?? id, value: id }))
  return [...own, ...found.value].map((entry) => ({
    ...entry,
    disabled: others.includes(entry.value),
    description: others.includes(entry.value) ? t('trm.form.usedElsewhere') : undefined,
  }))
}
const preferredItems = computed(() => [{ label: t('trm.form.noPreferred'), value: NONE }, ...choices('preferred')])

function choose(list: 'accepted' | 'deprecated', next: string[]) {
  // the 101st entry is refused with a message; the choice stays as it was
  if (next.length > TRM_LIMITS.list) {
    tooMany.value[list] = true
    return
  }
  tooMany.value[list] = false
  if (list === 'accepted') accepted.value = next
  else deprecated.value = next
}

const canSave = computed(() => name.value.trim().length > 0 && !saving.value)

function show(rejection: Rejection) {
  if (rejection.status === 412) {
    emit('stale')
    return
  }
  if (rejection.status === 403) {
    failure.value = t('trm.form.forbidden')
    return
  }
  if (rejection.status === 409) {
    failure.value = t('trm.form.blocked')
    return
  }
  if (rejection.status === 422) {
    const errors: { field: string; message: string; code?: string }[] = rejection.errors?.length ? rejection.errors : rejection.invalidFields.map((field) => ({ field, message: rejection.detail ?? t('trm.form.invalid') }))
    const byField: Record<string, string> = {}
    const general: string[] = []
    for (const error of errors) {
      if (error.code === 'CONTINUUM_MODEL_INCOMPLETE') {
        general.push(t('trm.form.incomplete', { part: error.field }))
        continue
      }
      // `acceptedAlternativeIds[2]` is shown at the list with the name of the SBB
      const field = error.field.replace(/\[\d+]$/, '')
      const index = /\[(\d+)]$/.exec(error.field)
      const list = field === 'acceptedAlternativeIds' ? accepted.value : field === 'deprecatedOptionIds' ? deprecated.value : undefined
      const sbb = list && index ? known.value[list[Number(index[1])] ?? ''] : undefined
      if (['name', 'description', 'evaluationCriteria', 'preferredStandardId', 'acceptedAlternativeIds', 'deprecatedOptionIds', 'parentEntityId'].includes(field)) {
        byField[field] = sbb ? `${sbb}: ${error.message}` : error.message
      } else general.push(error.message)
    }
    fieldErrors.value = byField
    failure.value = general.length > 0 ? general.join(' ') : Object.keys(byField).length === 0 ? t('trm.form.invalid') : undefined
    return
  }
  failure.value = rateLimitMessage(rejection) ?? t('trm.form.failed')
}

// what the form started from, to know whether the person changed anything (US-173, design D6 of us-173-work-area-tabs)
const initial = JSON.stringify([
  props.category?.name ?? '',
  props.category?.description ?? '',
  props.category?.evaluationCriteria ?? '',
  preferred.value,
  [...accepted.value].sort(),
  [...deprecated.value].sort(),
])
const dirty = computed(() => JSON.stringify([name.value, description.value, criteria.value, preferred.value, [...accepted.value].sort(), [...deprecated.value].sort()]) !== initial)
useUnsavedInputs({ dirty: () => dirty.value, names: () => [t('tabs.inputs.trm')], save: () => save() })

/** Saves the form; true when the server took it (the question about unsaved inputs needs the result). */
async function save(): Promise<boolean> {
  failure.value = undefined
  fieldErrors.value = {}
  if (!canSave.value) return false
  saving.value = true
  try {
    const outcome = props.category
      ? await updateTrmCategory(
          props.category.entityId,
          props.category.version,
          {
            name: name.value.trim(),
            description: description.value,
            evaluationCriteria: criteria.value,
            preferredStandardId: preferred.value === NONE ? null : Number(preferred.value),
            acceptedAlternativeIds: accepted.value.map(Number),
            deprecatedOptionIds: deprecated.value.map(Number),
          },
          props.fetchFn,
        )
      : await createTrmCategory(
          {
            name: name.value.trim(),
            ...(description.value.length > 0 ? { description: description.value } : {}),
            ...(criteria.value.length > 0 ? { evaluationCriteria: criteria.value } : {}),
            ...(props.parentId != null ? { parentEntityId: props.parentId } : {}),
          },
          props.fetchFn,
        )
    if (outcome.ok) {
      emit('saved', outcome.value)
      return true
    }
    show(outcome.rejection)
  } catch {
    failure.value = t('common.backendUnreachable')
  } finally {
    saving.value = false
  }
  return false
}
</script>

<template>
  <form class="flex flex-col gap-4" novalidate data-testid="trm-form" @submit.prevent="save()">
    <UAlert v-if="imported" color="info" variant="subtle" icon="i-lucide-lock" data-testid="trm-form-imported" :description="t('trm.importedHint')" />
    <p v-if="!editing" class="text-sm text-muted" data-testid="trm-form-parent">
      {{ t('trm.form.parent') }}: {{ parentName ?? t('trm.form.topLevel') }}
    </p>
    <UFormField :label="t('trm.form.name')" :error="fieldErrors.name" required>
      <UInput v-model="name" class="w-full" :maxlength="TRM_LIMITS.name" :readonly="imported" :disabled="imported" data-testid="trm-form-name" />
    </UFormField>
    <UFormField :label="t('trm.form.description')" :error="fieldErrors.description">
      <UTextarea v-model="description" class="w-full" :rows="3" :maxlength="TRM_LIMITS.description" :readonly="imported" :disabled="imported" data-testid="trm-form-description" />
    </UFormField>
    <UFormField :label="t('trm.form.criteria')" :error="fieldErrors.evaluationCriteria">
      <UTextarea v-model="criteria" class="w-full" :rows="4" :maxlength="TRM_LIMITS.evaluationCriteria" data-testid="trm-form-criteria" />
    </UFormField>
    <template v-if="editing">
      <UFormField :label="t('trm.form.preferred')" :error="fieldErrors.preferredStandardId">
        <USelectMenu
          v-model="preferred"
          :items="preferredItems"
          value-key="value"
          :ignore-filter="true"
          class="w-full"
          :search-input="{ placeholder: t('trm.form.searchSbb') }"
          data-testid="trm-form-preferred"
          @update:search-term="(term: string) => search(term)"
        />
      </UFormField>
      <UFormField :label="t('trm.form.accepted')" :error="fieldErrors.acceptedAlternativeIds">
        <USelectMenu
          :model-value="accepted"
          :items="choices('accepted')"
          value-key="value"
          multiple
          :ignore-filter="true"
          class="w-full"
          :search-input="{ placeholder: t('trm.form.searchSbb') }"
          data-testid="trm-form-accepted"
          @update:model-value="(next: string[]) => choose('accepted', next)"
          @update:search-term="(term: string) => search(term)"
        />
        <p v-if="tooMany.accepted" class="mt-1 text-sm text-error" role="alert" data-testid="trm-form-too-many-accepted">{{ t('trm.form.tooMany', { max: TRM_LIMITS.list }) }}</p>
      </UFormField>
      <UFormField :label="t('trm.form.deprecated')" :error="fieldErrors.deprecatedOptionIds">
        <USelectMenu
          :model-value="deprecated"
          :items="choices('deprecated')"
          value-key="value"
          multiple
          :ignore-filter="true"
          class="w-full"
          :search-input="{ placeholder: t('trm.form.searchSbb') }"
          data-testid="trm-form-deprecated"
          @update:model-value="(next: string[]) => choose('deprecated', next)"
          @update:search-term="(term: string) => search(term)"
        />
        <p v-if="tooMany.deprecated" class="mt-1 text-sm text-error" role="alert" data-testid="trm-form-too-many-deprecated">{{ t('trm.form.tooMany', { max: TRM_LIMITS.list }) }}</p>
      </UFormField>
    </template>
    <UAlert v-if="failure" color="error" variant="subtle" data-testid="trm-form-failure" :description="failure" />
    <div class="flex justify-end gap-2">
      <UButton color="neutral" variant="ghost" :label="t('trm.form.cancel')" data-testid="trm-form-cancel" @click="emit('cancel')" />
      <UButton type="submit" :loading="saving" :disabled="!canSave" :label="editing ? t('trm.form.save') : t('trm.form.create')" data-testid="trm-form-save" />
    </div>
  </form>
</template>
