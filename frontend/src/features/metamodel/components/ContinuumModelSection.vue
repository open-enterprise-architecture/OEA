<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { fetchMetatypes, fetchPropertyDefinitions, type MetatypeDetail, type PropertyDefinitionDetail } from '../api/metamodel'
import {
  CONTINUUM_PARTS,
  fetchContinuumModel,
  partId,
  updateContinuumModel,
  type ContinuumModel,
  type ContinuumPart,
} from '../api/continuumModel'
import { label, labelKeys } from '../../../i18n/labels'
import { rejectionMessage } from '../state/messages'
import { useUnsavedInputs } from '../../../shared/workspace/unsaved'
import { useIds } from '../../../shared/workspace/ids'

const ids = useIds(['continuum-model-title'])
// "Continuum model" of SCR-030 (US-107 to US-110; design D8 of us-107-continuum-building-blocks, D2 of us-109-patterns-reference-architectures:
// nineteen parts in three groups, change us-118-abb-coverage D5 the deprecated value, change us-115-trm-categories D1 seven parts of the TRM in a fourth group): which entity types play the
// ABB and the SBB, which connection types play refines, implements, instance-of and conforms-to, which properties play the
// continuum level, the industry and the SBB governance status, and which values mean the industry level and prohibited.
// Everyone who reads the metamodel sees it; holders of metamodel:write change it with the version they read (a locked
// metamodel offers no change). A package import fills the parts that are still unset. A value select offers the values of
// the property chosen above it and is cleared when that property changes.
const props = defineProps<{ canWrite: boolean; fetchFn?: typeof fetch }>()
// USelect does not accept an empty value, so an unset part has its own value
const NONE = 'none'
const { t } = useI18n()

const model = ref<ContinuumModel>()
const metatypes = ref<MetatypeDetail[]>([])
const properties = ref<PropertyDefinitionDetail[]>([])
const chosen = ref<Record<ContinuumPart, string>>(
  Object.fromEntries(CONTINUUM_PARTS.map(({ part }) => [part, NONE])) as Record<ContinuumPart, string>,
)
const failure = ref<string>()
const notice = ref<string>()
const invalid = ref<ContinuumPart[]>([])
const saving = ref(false)
// the setting was saved by someone else meanwhile: the person reloads it
const stale = ref(false)

/** The property part a value part belongs to. */
const PROPERTY_OF: Partial<Record<ContinuumPart, ContinuumPart>> = {
  industryLevel: 'continuumLevel',
  prohibitedStatus: 'governanceStatus',
  deprecatedStatus: 'governanceStatus',
  approvedStatus: 'architectureGovernanceStatus',
}

/** The parts in the groups of the section: building blocks and connections, patterns and reference architectures, governance. */
const GROUPS: { key: 'buildingBlocks' | 'patterns' | 'governance' | 'trm'; parts: ContinuumPart[] }[] = [
  { key: 'buildingBlocks', parts: ['abb', 'sbb', 'refines', 'implements', 'instanceOf', 'conformsTo', 'continuumLevel', 'industryLevel', 'industry'] },
  { key: 'patterns', parts: ['pattern', 'referenceArchitecture', 'composedOf', 'relatedTo', 'problem'] },
  { key: 'governance', parts: ['governanceStatus', 'prohibitedStatus', 'deprecatedStatus', 'architectureGovernanceStatus', 'approvedStatus'] },
  { key: 'trm', parts: ['trmCategory', 'classifiedIn', 'preferredStandard', 'acceptedAlternative', 'deprecatedOption', 'evaluationCriteria', 'lastReviewed'] },
]

function items(part: ContinuumPart) {
  const kind = CONTINUUM_PARTS.find((entry) => entry.part === part)!.kind
  const unset = { value: NONE, label: t('metamodel.continuum.unset') }
  if (kind === 'element' || kind === 'connection') {
    return [
      unset,
      ...metatypes.value
        .filter((type) => (type.isConnection === true) === (kind === 'connection'))
        .map((type) => ({ value: type.id, label: label(labelKeys.metatype(type.id), type.name) })),
    ]
  }
  if (kind === 'enum-property' || kind === 'text-property' || kind === 'date-property') {
    return [
      unset,
      ...properties.value
        .filter((property) => (kind === 'enum-property' ? property.dataType === 'enum' : kind === 'date-property' ? property.dataType === 'date' : property.dataType === 'string' || property.dataType === 'text'))
        .map((property) => ({ value: property.id, label: label(labelKeys.property(property.id), property.name) })),
    ]
  }
  const owner = properties.value.find((property) => property.id === chosen.value[PROPERTY_OF[part]!])
  return [
    unset,
    ...[...(owner?.enumValues ?? [])]
      .sort((a, b) => a.sortOrder - b.sortOrder)
      .map((value) => ({ value: value.id, label: label(labelKeys.enumValue(value.id), value.value) })),
  ]
}

/** The text of a part for a reader: the name of what it names, or "Not set". */
function shown(part: ContinuumPart): string {
  const current = model.value
  const id = current ? partId(current, part) : null
  if (!current || !id) return t('metamodel.continuum.unset')
  const found = items(part).find((item) => item.value === id)
  return found?.label ?? id
}

function adopt(next: ContinuumModel) {
  model.value = next
  for (const { part } of CONTINUUM_PARTS) {
    chosen.value[part] = partId(next, part) ?? NONE
  }
}

async function load() {
  try {
    const [read, types, definitions] = await Promise.all([
      fetchContinuumModel(props.fetchFn),
      fetchMetatypes(props.fetchFn),
      fetchPropertyDefinitions(props.fetchFn),
    ])
    metatypes.value = types
    properties.value = definitions
    adopt(read)
    failure.value = undefined
    stale.value = false
  } catch {
    failure.value = t('metamodel.continuum.loadFailed')
  }
}

// a value that belongs to another property is no choice any more
watch(
  () => chosen.value.continuumLevel,
  () => {
    if (!items('industryLevel').some((item) => item.value === chosen.value.industryLevel)) chosen.value.industryLevel = NONE
  },
)
watch(
  () => chosen.value.governanceStatus,
  () => {
    if (!items('prohibitedStatus').some((item) => item.value === chosen.value.prohibitedStatus)) chosen.value.prohibitedStatus = NONE
    if (!items('deprecatedStatus').some((item) => item.value === chosen.value.deprecatedStatus)) chosen.value.deprecatedStatus = NONE
  },
)

watch(
  () => chosen.value.architectureGovernanceStatus,
  () => {
    if (!items('approvedStatus').some((item) => item.value === chosen.value.approvedStatus)) chosen.value.approvedStatus = NONE
  },
)

const unchanged = computed(() => !model.value || CONTINUUM_PARTS.every(({ part }) => (partId(model.value!, part) ?? NONE) === chosen.value[part]))
// asks before the tab closes while this form holds changes that are not saved (US-173, design D6 of us-173-work-area-tabs)
useUnsavedInputs({ dirty: () => !unchanged.value, names: () => [t('tabs.inputs.continuumModel')] })

async function save() {
  if (!model.value) return
  failure.value = undefined
  notice.value = undefined
  invalid.value = []
  stale.value = false
  saving.value = true
  try {
    const body = Object.fromEntries(CONTINUUM_PARTS.map(({ part }) => [part, chosen.value[part] === NONE ? null : chosen.value[part]]))
    const outcome = await updateContinuumModel(body, model.value.version, props.fetchFn)
    if (outcome.ok) {
      adopt(outcome.value)
      notice.value = t('metamodel.continuum.saved')
    } else if (outcome.rejection.problemType === 'stale-version') {
      stale.value = true
    } else if (outcome.rejection.status === 422) {
      invalid.value = CONTINUUM_PARTS.map(({ part }) => part).filter((part) => outcome.rejection.invalidFields.includes(part))
      failure.value = t('metamodel.continuum.invalid')
    } else {
      failure.value = rejectionMessage(outcome.rejection)
    }
  } catch {
    failure.value = t('common.backendUnreachable')
  } finally {
    saving.value = false
  }
}

onMounted(load)
</script>

<template>
  <section class="flex flex-col gap-3" data-testid="continuum-model" :aria-labelledby="ids['continuum-model-title']">
    <div class="flex flex-col gap-1">
      <h2 :id="ids['continuum-model-title']" class="font-semibold text-highlighted">{{ t('metamodel.continuum.title') }}</h2>
      <p class="text-sm text-muted">{{ t('metamodel.continuum.hint') }}</p>
    </div>
    <UAlert v-if="stale" data-testid="continuum-stale" color="warning" variant="subtle" :title="t('metamodel.collision.title')" :description="t('metamodel.continuum.stale')">
      <template #actions>
        <UButton color="neutral" variant="outline" size="xs" :label="t('metamodel.continuum.reload')" data-testid="continuum-reload" @click="load" />
      </template>
    </UAlert>
    <UAlert v-if="failure" data-testid="continuum-failure" color="error" variant="subtle" :description="failure" />
    <UAlert v-if="notice" data-testid="continuum-notice" color="success" variant="subtle" :description="notice" />
    <template v-if="model">
      <fieldset v-for="group in GROUPS" :key="group.key" class="flex flex-col gap-2" :data-testid="`continuum-group-${group.key}`">
        <legend class="text-sm font-medium text-highlighted">{{ t(`metamodel.continuum.groups.${group.key}`) }}</legend>
        <p v-if="group.key === 'governance'" class="text-sm text-muted" data-testid="continuum-approved-hint">{{ t('metamodel.continuum.approvedHint') }}</p>
        <div class="grid gap-3 @xl:grid-cols-2">
          <UFormField
            v-for="part in group.parts"
            :key="part"
            :label="t(`metamodel.continuum.part.${part}`)"
            :error="invalid.includes(part) ? t('metamodel.continuum.partInvalid') : undefined"
            :data-testid="`continuum-part-${part}`"
          >
            <USelect v-if="canWrite" v-model="chosen[part]" :items="items(part)" class="w-full" :data-testid="`continuum-select-${part}`" />
            <p v-else class="text-sm" :data-testid="`continuum-value-${part}`">{{ shown(part) }}</p>
          </UFormField>
        </div>
      </fieldset>
    </template>
    <div v-if="canWrite && model" class="flex justify-end">
      <UButton :loading="saving" :disabled="unchanged" :label="t('metamodel.continuum.save')" data-testid="continuum-save" @click="save" />
    </div>
  </section>
</template>
