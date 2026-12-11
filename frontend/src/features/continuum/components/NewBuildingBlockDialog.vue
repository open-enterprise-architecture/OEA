<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { fetchMetatype, type PropertyMapping } from '../../metamodel/api/metamodel'
import { partId, type ContinuumModel } from '../../metamodel/api/continuumModel'
import { createBuildingBlock, listBuildingBlocks, CONTINUUM_LIMITS, type ContinuumKind } from '../api/continuum'
import { rateLimitMessage, type Rejection } from '../../../shared/api/problem'
import SpellTextarea from '../../documentation/components/SpellTextarea.vue'
import PropertyInput from '../../entity/components/PropertyInput.vue'

// The form "New building block" of SCR-034 (UC-17 step 3, US-107, US-108; design D9 of us-107-continuum-building-blocks): the
// kind (ABB or SBB), name, description, the properties of its entity type, for an ABB the refined ABBs (any number, up to 50) and for an SBB
// the implemented ABBs, both searched by name. "Industry" is required while the level is the industry level. The form creates; it
// does not edit. A 422 keeps the input and shows each error at its field.
const props = defineProps<{ model: ContinuumModel; fetchFn?: typeof fetch }>()
const emit = defineEmits<{ created: [entityId: number]; cancel: [] }>()
const { t } = useI18n()

interface Choice {
  label: string
  value: string
}

const kinds = computed(() => {
  const available: { label: string; value: ContinuumKind }[] = []
  if (props.model.abb.metatypeId) available.push({ label: t('continuum.kind.abb'), value: 'abb' })
  if (props.model.sbb.metatypeId) available.push({ label: t('continuum.kind.sbb'), value: 'sbb' })
  return available
})
const kind = ref<ContinuumKind>(props.model.abb.metatypeId ? 'abb' : 'sbb')
const name = ref('')
const description = ref('')
const mappings = ref<PropertyMapping[]>([])
const values = ref<Record<string, string>>({})
const refined = ref<string[]>([])
const implemented = ref<string[]>([])
const fieldErrors = ref<Record<string, string>>({})
const failure = ref<string>()
const tooMany = ref(false)
const tooManyRefined = ref(false)
const saving = ref(false)

// the candidates of the search, and the names of the chosen ones
const found = ref<Choice[]>([])
const known = ref<Record<string, string>>({})
let searching = 0

async function search(term = '') {
  const current = ++searching
  const outcome = await listBuildingBlocks({ kind: 'abb', q: term.slice(0, CONTINUUM_LIMITS.nameFilter), pageSize: 20 }, props.fetchFn)
  if (current !== searching || !outcome.ok) return
  found.value = outcome.value.items.map((item) => ({ label: item.name, value: String(item.entityId) }))
  for (const item of found.value) known.value[item.value] = item.label
}

/** The candidates plus the chosen ones, so that a chosen entry stays selectable when a search does not list it. */
const choices = computed<Choice[]>(() => {
  const chosen = [...refined.value, ...implemented.value].filter((id): id is string => id !== undefined && !found.value.some((entry) => entry.value === id))
  return [...chosen.map((id) => ({ label: known.value[id] ?? id, value: id })), ...found.value]
})

const metatypeId = computed(() => (kind.value === 'abb' ? props.model.abb.metatypeId : props.model.sbb.metatypeId))

async function loadMappings() {
  mappings.value = []
  values.value = {}
  fieldErrors.value = {}
  refined.value = []
  implemented.value = []
  tooMany.value = false
  tooManyRefined.value = false
  if (!metatypeId.value) return
  try {
    const detail = await fetchMetatype(metatypeId.value, props.fetchFn)
    mappings.value = (detail.propertyMappings ?? [])
      .filter((mapping) => mapping.state === undefined || mapping.state === 'active')
      .sort((a, b) => a.sortOrder - b.sortOrder)
  } catch {
    failure.value = t('continuum.new.propertiesFailed')
  }
}
watch(kind, loadMappings)
onMounted(async () => {
  await loadMappings()
  await search()
})

/** The value of the continuum level chosen now, as text. */
const level = computed(() => {
  const id = partId(props.model, 'continuumLevel')
  return id ? values.value[id] : undefined
})
const industryId = computed(() => partId(props.model, 'industry'))
const industryRequired = computed(
  () => kind.value === 'abb' && industryId.value !== null && props.model.industryLevel.value != null && level.value === props.model.industryLevel.value,
)

function required(mapping: PropertyMapping): boolean {
  return mapping.necessity === 'mandatory' || (industryRequired.value && mapping.propertyDefinition.id === industryId.value)
}

function definitionLabel(mapping: PropertyMapping): string {
  return mapping.propertyDefinition.label ?? mapping.propertyDefinition.name
}

function chooseRefined(next: string[]) {
  // the 51st ABB is refused with a message; the choice stays as it was
  if (next.length > CONTINUUM_LIMITS.refined) {
    tooManyRefined.value = true
    return
  }
  tooManyRefined.value = false
  refined.value = next
}

/** An SBB without an implemented ABB is only a catalog entry; saving stays possible (US-108 AC3). */
const withoutAbb = computed(() => kind.value === 'sbb' && implemented.value.length === 0)

function chooseImplemented(next: string[]) {
  // the 51st ABB is refused with a message; the choice stays as it was
  if (next.length > CONTINUUM_LIMITS.implemented) {
    tooMany.value = true
    return
  }
  tooMany.value = false
  implemented.value = next
}

const canSave = computed(() => name.value.trim().length > 0 && metatypeId.value !== null && !saving.value)

function written(): { propertyDefId: string; value: string }[] {
  return mappings.value
    .map((mapping) => ({ propertyDefId: mapping.propertyDefinition.id, value: values.value[mapping.propertyDefinition.id] ?? '' }))
    .filter((entry) => entry.value.length > 0)
}

function showRejection(rejection: Rejection) {
  if (rejection.status === 403) {
    failure.value = t('continuum.new.forbidden')
    return
  }
  if (rejection.status === 422) {
    const errors = rejection.errors?.length
      ? rejection.errors
      : rejection.invalidFields.map((field) => ({ field, message: rejection.detail ?? t('continuum.new.invalid') }))
    const general: string[] = []
    const byField: Record<string, string> = {}
    for (const error of errors) {
      const property = /^properties\[([^\]]+)]$/.exec(error.field)
      const connection = /^implementsIds\[(\d+)]$/.exec(error.field)
      const refinement = /^refinesIds\[(\d+)]$/.exec(error.field)
      if (property) byField[property[1]!] = error.message
      else if (connection) byField.implementsIds = `${known.value[implemented.value[Number(connection[1])] ?? ''] ?? ''}: ${error.message}`.replace(/^: /, '')
      else if (refinement) byField.refinesIds = `${known.value[refined.value[Number(refinement[1])] ?? ''] ?? ''}: ${error.message}`.replace(/^: /, '')
      else if (['name', 'description', 'refinesIds', 'implementsIds'].includes(error.field)) byField[error.field] = error.message
      else general.push(error.message)
    }
    fieldErrors.value = byField
    failure.value = general.length > 0 ? general.join(' ') : undefined
    return
  }
  failure.value = rateLimitMessage(rejection) ?? t('continuum.new.createFailed')
}

async function save() {
  failure.value = undefined
  fieldErrors.value = {}
  if (!canSave.value) return
  saving.value = true
  try {
    const outcome = await createBuildingBlock(
      {
        kind: kind.value,
        name: name.value,
        ...(description.value.length > 0 ? { description: description.value } : {}),
        properties: written(),
        ...(kind.value === 'abb' && refined.value.length > 0 ? { refinesIds: refined.value.map(Number) } : {}),
        ...(kind.value === 'sbb' ? { implementsIds: implemented.value.map(Number) } : {}),
      },
      props.fetchFn,
    )
    if (outcome.ok) {
      emit('created', outcome.value.entityId)
      return
    }
    showRejection(outcome.rejection)
  } catch {
    failure.value = t('common.backendUnreachable')
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <form class="flex flex-col gap-4" novalidate data-testid="block-dialog" @submit.prevent="save">
    <UFormField :label="t('continuum.new.kind')" required>
      <USelect v-model="kind" data-testid="block-kind" :items="kinds" class="w-full" />
    </UFormField>
    <UFormField :label="t('continuum.new.name')" :error="fieldErrors.name" required>
      <UInput v-model="name" data-testid="block-name" class="w-full" :maxlength="CONTINUUM_LIMITS.name" />
    </UFormField>
    <UFormField :label="t('continuum.new.description')" :error="fieldErrors.description">
      <SpellTextarea
        v-model="description"
        data-testid="block-description"
        class="w-full"
        :rows="3"
        :maxlength="CONTINUUM_LIMITS.description"
        autoresize
        :fetch-fn="fetchFn"
      />
    </UFormField>

    <UFormField
      v-for="mapping in mappings"
      :key="mapping.propertyDefinition.id"
      :label="definitionLabel(mapping)"
      :required="required(mapping)"
      :error="fieldErrors[mapping.propertyDefinition.id]"
      :data-testid="`block-property-${mapping.propertyDefinition.name}`"
    >
      <PropertyInput v-model="values[mapping.propertyDefinition.id]" :mapping="mapping" :fetch-fn="fetchFn" />
    </UFormField>

    <UFormField
      v-if="kind === 'abb' && model.refines.metatypeId"
      :label="t('continuum.new.refines')"
      :hint="t('continuum.new.refinesHint', { max: CONTINUUM_LIMITS.refined })"
      :error="fieldErrors.refinesIds"
    >
      <USelectMenu
        :model-value="refined"
        data-testid="block-refines"
        multiple
        :items="choices"
        value-key="value"
        :ignore-filter="true"
        class="w-full"
        @update:model-value="(next: string[]) => chooseRefined(next)"
        @update:search-term="(term: string) => search(term)"
      />
      <p v-if="tooManyRefined" class="mt-1 text-sm text-error" data-testid="block-too-many-refined" role="alert">
        {{ t('continuum.new.tooManyRefined', { max: CONTINUUM_LIMITS.refined }) }}
      </p>
    </UFormField>
    <UFormField
      v-if="kind === 'sbb' && model.implements.metatypeId"
      :label="t('continuum.new.implements')"
      :hint="t('continuum.new.implementsHint', { max: CONTINUUM_LIMITS.implemented })"
      :error="fieldErrors.implementsIds"
    >
      <USelectMenu
        :model-value="implemented"
        data-testid="block-implements"
        multiple
        :items="choices"
        value-key="value"
        :ignore-filter="true"
        class="w-full"
        @update:model-value="(next: string[]) => chooseImplemented(next)"
        @update:search-term="(term: string) => search(term)"
      />
      <p v-if="tooMany" class="mt-1 text-sm text-error" data-testid="block-too-many" role="alert">
        {{ t('continuum.new.tooMany', { max: CONTINUUM_LIMITS.implemented }) }}
      </p>
    </UFormField>

    <UAlert v-if="withoutAbb" data-testid="block-without-abb" color="warning" variant="subtle" icon="i-lucide-triangle-alert" :title="t('governance.withoutAbb')" />
    <UAlert v-if="failure" data-testid="block-failure" color="error" variant="subtle" :description="failure" />

    <div class="flex justify-end gap-2">
      <UButton color="neutral" variant="ghost" :label="t('common.cancel')" data-testid="block-cancel" @click="emit('cancel')" />
      <UButton type="submit" data-testid="block-save" :disabled="!canSave" :loading="saving" :label="t('continuum.new.save')" />
    </div>
  </form>
</template>
