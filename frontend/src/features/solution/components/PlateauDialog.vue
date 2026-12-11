<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { createPlateau, fetchPlateaus, updatePlateau, type Plateau, type PlateauBasis } from '../api/plateaus'
import { rateLimitMessage, type Rejection } from '../../../shared/api/problem'
import StaleVersionNotice from '../../../shared/components/StaleVersionNotice.vue'
import { fetchContinuumModel } from '../../metamodel/api/continuumModel'
import { listBuildingBlocks } from '../../continuum/api/continuum'
import { session } from '../../../shared/state/session'

// The dialog "New plateau" and "Edit plateau" of SCR-065 (US-084, US-155; design D8 of
// us-084-plateaus): name, description, planned date, and for a target or transition plateau the
// predecessor (the baseline preselected) and the basis. The status is chosen on creation only; the
// first plateau is the baseline. The predecessor cannot change while solutions target the plateau.
const props = defineProps<{
  plateaus: Plateau[]
  /** the plateau to edit; a new one without */
  plateau?: Plateau
  /** create the initial baseline (UC-11 A1) */
  initial?: boolean
  fetchFn?: typeof fetch
}>()
const emit = defineEmits<{ saved: [plateau: Plateau]; cancel: []; reloaded: [] }>()
const { t } = useI18n()

const NAME_MAX = 255
const DESCRIPTION_MAX = 2000

const baseline = computed(() => props.plateaus.find((candidate) => candidate.status === 'baseline'))
const name = ref(props.plateau?.name ?? '')
const description = ref(props.plateau?.description ?? '')
const validFrom = ref(props.plateau?.validFrom ?? '')
const status = ref<Plateau['status']>(props.plateau?.status ?? (props.initial ? 'baseline' : 'target'))
const succeeds = ref<string | undefined>(props.plateau?.succeeds ?? baseline.value?.id)
const basis = ref<PlateauBasis>(props.plateau?.basis ?? 'catalog')
const failure = ref<string>()
const errors = ref<Record<string, string>>({})
const saving = ref(false)
// the version the next save sends: the one read, or the current one after "Reload" (ADR-052)
const version = ref(props.plateau?.version ?? 1)
const stale = ref(false)

// the blueprint (US-110 AC1; design D8 of us-109-patterns-reference-architectures): searched among the approved reference architectures
// when the continuum model has the three parts and the person reads entities; otherwise the current one is shown read-only and sent unchanged
const blueprintId = ref<number | null>(props.plateau?.blueprint?.entityId ?? null)
const blueprintName = ref<string | null>(props.plateau?.blueprint?.name ?? null)
const blueprintFound = ref<{ label: string; value: string }[]>([])
const canChooseBlueprint = ref(false)
let searching = 0

async function searchBlueprint(term = '') {
  const current = ++searching
  const outcome = await listBuildingBlocks({ kind: 'referenceArchitecture', approved: true, q: term.slice(0, 100), pageSize: 10 }, props.fetchFn)
  if (current !== searching || !outcome.ok) return
  blueprintFound.value = outcome.value.items.map((item) => ({ label: item.name, value: String(item.entityId) }))
}

const blueprintChoices = computed(() => {
  const chosen = blueprintId.value !== null && !blueprintFound.value.some((item) => item.value === String(blueprintId.value))
  return [...(chosen ? [{ label: blueprintName.value ?? String(blueprintId.value), value: String(blueprintId.value) }] : []), ...blueprintFound.value]
})

function chooseBlueprint(value: string | undefined) {
  if (value === undefined || value === '') return
  blueprintId.value = Number(value)
  blueprintName.value = blueprintFound.value.find((item) => item.value === value)?.label ?? blueprintName.value
}

function clearBlueprint() {
  blueprintId.value = null
  blueprintName.value = null
}

onMounted(async () => {
  if (!session.me?.permissions.some((entry) => entry.permission === 'entity:read')) return
  try {
    const model = await fetchContinuumModel(props.fetchFn)
    canChooseBlueprint.value = Boolean(
      model.referenceArchitecture.metatypeId && model.architectureGovernanceStatus.propertyDefId && model.approvedStatus.enumValueId,
    )
    if (canChooseBlueprint.value) await searchBlueprint()
  } catch {
    canChooseBlueprint.value = false
  }
})

const planned = computed(() => status.value === 'target' || status.value === 'transition')
const statusItems = computed(() => [
  { value: 'target', label: t('plateaus.status.target') },
  { value: 'transition', label: t('plateaus.status.transition') },
])
const predecessorItems = computed(() =>
  props.plateaus
    .filter((candidate) => candidate.status !== 'realized' && candidate.id !== props.plateau?.id)
    .map((candidate) => ({ value: candidate.id, label: candidate.name })),
)
const basisItems = computed(() => [
  { value: 'catalog', label: t('plateaus.basis.catalog'), description: t('plateaus.basis.catalogHint') },
  { value: 'predecessor', label: t('plateaus.basis.predecessor'), description: t('plateaus.basis.predecessorHint') },
])
const predecessorLocked = computed(() => (props.plateau?.solutionCount ?? 0) > 0)
const valid = computed(
  () =>
    name.value.trim().length > 0 &&
    name.value.trim().length <= NAME_MAX &&
    description.value.length <= DESCRIPTION_MAX &&
    (!planned.value || succeeds.value !== undefined),
)

function show(rejection: Rejection) {
  if (rejection.status === 412) {
    stale.value = true
    return
  }
  const field = rejection.invalidFields[0]
  if (rejection.status === 422 && field) {
    errors.value = { [field]: rejection.detail ?? t('plateaus.invalid') }
  } else if (rejection.status === 422 || rejection.status === 409) {
    failure.value = rejection.problemType === 'plateau-in-use' ? t('plateaus.inUse') : (rejection.detail ?? t('plateaus.invalid'))
  } else if (rejection.status === 403) {
    failure.value = t('plateaus.forbidden')
  } else {
    failure.value = rateLimitMessage(rejection) ?? t('plateaus.saveFailed')
  }
}

/** Loads the current plateau into the form; what was entered is replaced then. */
async function reload() {
  const id = props.plateau?.id
  if (!id) {
    return
  }
  try {
    const current = (await fetchPlateaus(props.fetchFn)).find((candidate) => candidate.id === id)
    if (!current) {
      stale.value = false
      failure.value = t('plateaus.saveFailed')
      return
    }
    name.value = current.name
    description.value = current.description ?? ''
    validFrom.value = current.validFrom ?? ''
    succeeds.value = current.succeeds ?? baseline.value?.id
    basis.value = current.basis ?? 'catalog'
    blueprintId.value = current.blueprint?.entityId ?? null
    blueprintName.value = current.blueprint?.name ?? null
    version.value = current.version
    stale.value = false
    failure.value = undefined
    errors.value = {}
    emit('reloaded')
  } catch {
    failure.value = t('common.backendUnreachable')
  }
}

async function save() {
  failure.value = undefined
  errors.value = {}
  if (!valid.value) {
    return
  }
  const fields = {
    name: name.value.trim(),
    description: description.value.trim() ? description.value : null,
    validFrom: validFrom.value || null,
    succeeds: planned.value ? (succeeds.value ?? null) : null,
    basis: planned.value ? basis.value : null,
    blueprintId: blueprintId.value,
  }
  saving.value = true
  try {
    const outcome = props.plateau
      ? await updatePlateau(props.plateau.id, fields, version.value, props.fetchFn)
      : await createPlateau({ ...fields, status: status.value as 'baseline' | 'target' | 'transition' }, props.fetchFn)
    if (outcome.ok) {
      emit('saved', outcome.value)
      return
    }
    show(outcome.rejection)
  } catch {
    failure.value = t('common.backendUnreachable')
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <form class="flex flex-col gap-4" novalidate data-testid="plateau-dialog" @submit.prevent="save">
    <UFormField :label="t('plateaus.name')" :error="errors.name" required>
      <UInput v-model="name" data-testid="plateau-name" class="w-full" :maxlength="NAME_MAX" autofocus />
    </UFormField>
    <UFormField v-if="!props.plateau && !props.initial" :label="t('plateaus.statusLabel')" :error="errors.status">
      <URadioGroup v-model="status" data-testid="plateau-status" orientation="horizontal" :items="statusItems" />
    </UFormField>
    <UFormField
      :label="t('plateaus.description')"
      :error="description.length <= DESCRIPTION_MAX ? errors.description : t('plateaus.descriptionTooLong', { max: DESCRIPTION_MAX })"
    >
      <UTextarea v-model="description" data-testid="plateau-description" class="w-full" :rows="3" autoresize />
    </UFormField>
    <UFormField :label="t('plateaus.validFrom')" :help="t(planned ? 'plateaus.validFromPlanned' : 'plateaus.validFromBaseline')">
      <UInput v-model="validFrom" data-testid="plateau-valid-from" type="date" class="w-48" />
    </UFormField>
    <template v-if="planned">
      <UFormField
        :label="t('plateaus.succeeds')"
        :help="predecessorLocked ? t('plateaus.succeedsLocked') : undefined"
        :error="errors.succeeds"
        required
      >
        <USelect
          v-model="succeeds"
          data-testid="plateau-succeeds"
          :items="predecessorItems"
          :disabled="predecessorLocked"
          class="w-full"
        />
      </UFormField>
      <UFormField :label="t('plateaus.basisLabel')" :error="errors.basis" required>
        <URadioGroup v-model="basis" data-testid="plateau-basis" :items="basisItems" />
      </UFormField>
    </template>

    <UFormField :label="t('plateaus.blueprint.label')" :help="t('plateaus.blueprint.fieldHint')" :error="errors.blueprintId" data-testid="plateau-blueprint-field">
      <div v-if="canChooseBlueprint" class="flex items-center gap-2">
        <USelectMenu
          :model-value="blueprintId !== null ? String(blueprintId) : undefined"
          data-testid="plateau-blueprint-select"
          :items="blueprintChoices"
          value-key="value"
          :ignore-filter="true"
          :placeholder="t('plateaus.blueprint.search')"
          :ui="{ placeholder: 'text-muted' }"
          class="w-full"
          @update:model-value="(value: string | undefined) => chooseBlueprint(value)"
          @update:search-term="(term: string) => searchBlueprint(term)"
        />
        <UButton v-if="blueprintId !== null" color="neutral" variant="ghost" :label="t('plateaus.blueprint.clear')" data-testid="plateau-blueprint-clear" @click="clearBlueprint" />
      </div>
      <p v-else class="text-sm" data-testid="plateau-blueprint-readonly">{{ blueprintName ?? t('plateaus.blueprint.none') }}</p>
    </UFormField>

    <StaleVersionNotice v-if="stale" @reload="reload" />
    <UAlert v-if="failure" data-testid="plateau-failure" color="error" variant="subtle" :description="failure" />

    <div class="flex justify-end gap-2">
      <UButton color="neutral" variant="ghost" :label="t('common.cancel')" @click="emit('cancel')" />
      <UButton
        type="submit"
        data-testid="plateau-save"
        :disabled="!valid"
        :loading="saving"
        :label="props.plateau ? t('common.save') : t('plateaus.create')"
      />
    </div>
  </form>
</template>
