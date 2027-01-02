<script setup lang="ts">
import { computed, reactive, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { createMetatype, INSTANCE_CONFIGURATION, updateMetatype, type MetatypeDetail } from '../api/metamodel'
import type { AffectedSolution } from '../../../shared/api/problem'
import { label, labelKeys } from '../../../i18n/labels'
import { metamodel, metatypeById, reloadMetamodel } from '../state/store'
import CollisionWarning from './CollisionWarning.vue'
import SolutionDecisions from './SolutionDecisions.vue'
import { allDecided, chosenDecisions, type Decisions } from '../state/decisions'
import { rejectionMessage } from '../state/messages'

// Creating and changing an organization metatype in SCR-030 (US-032 AC1, AC2, REQ-032, UC-04 A4;
// design D3, D4 of scr-030-metamodel-configuration), also as connection metatype with its allowed
// sources and targets (US-036; design D6 of us-036-connection-metatypes).
const props = defineProps<{ metatype?: MetatypeDetail; fetchFn?: typeof fetch }>()
const emit = defineEmits<{ saved: [id: string]; cancel: [] }>()
const { t } = useI18n()

type Field = 'name' | 'isComposition' | 'abbreviation' | 'sortOrder' | 'baseMetatypeId' | 'architectureLayerId' | 'allowedSourceMetatypeIds' | 'allowedTargetMetatypeIds'

const NONE = '-'

const form = reactive({
  name: props.metatype?.name ?? '',
  abbreviation: props.metatype?.abbreviation ?? '',
  sortOrder: props.metatype?.sortOrder ?? 0,
  baseMetatypeId: props.metatype?.baseMetatypeId ?? NONE,
  layerId: props.metatype?.architectureLayerId ?? NONE,
  connection: props.metatype?.isConnection ?? false,
  composition: props.metatype?.isComposition ?? false,
  allowedSources: allowed('source'),
  allowedTargets: allowed('target'),
})

function allowed(direction: 'source' | 'target'): string[] {
  return (props.metatype?.connectionConstraints ?? [])
    .filter((constraint) => constraint.direction === direction && constraint.allowedMetatype)
    .map((constraint) => constraint.allowedMetatype!.id)
}
const errors = ref<Partial<Record<Field, string>>>({})
const failure = ref<string>()
const submitting = ref(false)
const affected = ref<AffectedSolution[]>([])
const decisions = ref<Decisions>({})
const decided = computed(() => allDecided(affected.value, decisions.value))
const stale = ref(false)

const current = computed(() => metatypeById(props.metatype?.id))

const baseItems = computed(() => [
  { label: t('metamodel.metatype.noBase'), value: NONE },
  ...metamodel.metatypes
    // base types have the same kind (us-036-connection-metatypes D2)
    .filter((candidate) => candidate.id !== props.metatype?.id && Boolean(candidate.isConnection) === form.connection)
    .map((candidate) => ({ label: label(labelKeys.metatype(candidate.id), candidate.name), value: candidate.id })),
])

// the layers of the instance in their order, with the translated names (change s17-architecture-layers D4)
const layerItems = computed(() => [
  { label: t('metamodel.metatype.noLayer'), value: NONE },
  ...metamodel.layers.map((layer) => ({ label: label(labelKeys.architectureLayer(layer.id), layer.name), value: layer.id })),
])

// every metatype may be an endpoint, also connection metatypes and, once it exists, this one
const endpointItems = computed(() =>
  metamodel.metatypes.map((candidate) => ({
    label: label(labelKeys.metatype(candidate.id), candidate.name),
    value: candidate.id,
  })),
)

function baseName(id: string | null | undefined): string {
  const base = metatypeById(id ?? undefined)
  return base ? label(labelKeys.metatype(base.id), base.name) : t('metamodel.metatype.noBase')
}

function validate(): Partial<Record<Field, string>> {
  const found: Partial<Record<Field, string>> = {}
  const name = form.name.trim()
  if (name.length === 0 || name.length > 100) {
    found.name = t('metamodel.metatype.nameInvalid')
  }
  if (form.abbreviation.trim().length > 10) {
    found.abbreviation = t('metamodel.metatype.abbreviationInvalid')
  }
  return found
}

async function submit(version = props.metatype?.version) {
  failure.value = undefined
  errors.value = validate()
  if (Object.keys(errors.value).length > 0) {
    return
  }
  submitting.value = true
  const body = {
    name: form.name.trim(),
    abbreviation: form.abbreviation.trim(),
    sortOrder: Number(form.sortOrder) || 0,
    isConnection: form.connection,
    // the connection metatype of the automatic connection of the hierarchy (US-135, REQ-142)
    isComposition: form.connection && form.composition,
    allowedSourceMetatypeIds: form.connection ? form.allowedSources : [],
    allowedTargetMetatypeIds: form.connection ? form.allowedTargets : [],
    configId: INSTANCE_CONFIGURATION,
    baseMetatypeId: form.baseMetatypeId === NONE ? null : form.baseMetatypeId,
    architectureLayerId: form.layerId === NONE ? null : form.layerId,
    ...(affected.value.length > 0
      ? {
          solutionDecisions: chosenDecisions(affected.value, decisions.value),
        }
      : {}),
  }
  try {
    const outcome = props.metatype
      ? await updateMetatype(props.metatype.id, body, version ?? props.metatype.version, props.fetchFn)
      : await createMetatype(body, props.fetchFn)
    if (outcome.ok) {
      stale.value = false
      emit('saved', outcome.value.id)
      return
    }
    const rejection = outcome.rejection
    if (rejection.problemType === 'solution-decision-required') {
      // a base type change that removes inherited values asks per affected solution (US-154)
      decisions.value = {}
      affected.value = rejection.solutions ?? []
    } else if (rejection.problemType === 'stale-version') {
      // show the warning with the current state of the other change, also if reloading fails
      try {
        await reloadMetamodel(props.fetchFn)
      } finally {
        stale.value = true
      }
    } else if (rejection.problemType === 'name-taken') {
      errors.value = { name: t('metamodel.error.nameTaken') }
    } else if (rejection.problemType === 'validation-failed' && rejection.invalidFields.length > 0) {
      for (const field of rejection.invalidFields) {
        errors.value[field as Field] = t('metamodel.metatype.fieldInvalid')
      }
    } else if (rejection.problemType === 'conflict') {
      // also a mandatory connection that the changed type would no longer allow (US-189)
      failure.value = t('metamodel.metatype.conflict')
    } else {
      failure.value = rejectionMessage(rejection)
    }
  } catch {
    failure.value = t('common.backendUnreachable')
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <form class="flex flex-col gap-4" novalidate data-testid="metatype-form" @submit.prevent="submit()">
    <UAlert v-if="failure" data-testid="metatype-failure" color="error" variant="subtle" :description="failure" />
    <CollisionWarning v-if="stale" @overwrite="submit(current?.version)" @discard="emit('cancel')">
      <dl v-if="current" class="grid grid-cols-[auto_1fr] gap-x-3">
        <dt class="text-toned">{{ t('metamodel.metatype.name') }}</dt>
        <dd data-testid="collision-name">{{ current.name }}</dd>
        <dt class="text-toned">{{ t('metamodel.metatype.abbreviation') }}</dt>
        <dd data-testid="collision-abbreviation">{{ current.abbreviation || '–' }}</dd>
        <dt class="text-toned">{{ t('metamodel.metatype.base') }}</dt>
        <dd>{{ baseName(current.baseMetatypeId) }}</dd>
        <dt class="text-toned">{{ t('metamodel.metatype.layer') }}</dt>
        <dd data-testid="collision-layer">{{ current.architectureLayerName ?? t('metamodel.metatype.noLayer') }}</dd>
      </dl>
      <p v-else>{{ t('metamodel.collision.deleted') }}</p>
    </CollisionWarning>

    <UFormField :label="t('metamodel.metatype.name')" name="name" :error="errors.name" required>
      <UInput v-model="form.name" data-testid="metatype-name" class="w-full" autofocus />
    </UFormField>
    <div class="grid grid-cols-1 gap-4 sm:grid-cols-2">
      <UFormField
        :label="t('metamodel.metatype.abbreviation')"
        name="abbreviation"
        :error="errors.abbreviation"
        :help="t('metamodel.metatype.abbreviationHelp')"
      >
        <UInput v-model="form.abbreviation" data-testid="metatype-abbreviation" class="w-full" />
      </UFormField>
      <UFormField :label="t('metamodel.sortOrder')" name="sortOrder" :error="errors.sortOrder">
        <UInput v-model.number="form.sortOrder" data-testid="metatype-sort-order" type="number" class="w-full" />
      </UFormField>
    </div>
    <UFormField v-if="!metatype" name="connection" :help="t('metamodel.connection.toggleHelp')">
      <USwitch
        v-model="form.connection"
        data-testid="metatype-connection"
        :label="t('metamodel.connection.toggle')"
        @update:model-value="form.baseMetatypeId = NONE"
      />
    </UFormField>
    <UFormField v-if="form.connection" name="isComposition" :error="errors.isComposition" :help="t('metamodel.connection.compositionHelp')">
      <USwitch v-model="form.composition" data-testid="metatype-composition" :label="t('metamodel.connection.composition')" />
    </UFormField>
    <template v-if="form.connection">
      <UFormField
        :label="t('metamodel.connection.sources')"
        name="allowedSourceMetatypeIds"
        :error="errors.allowedSourceMetatypeIds"
        :help="t('metamodel.connection.endpointsHelp')"
      >
        <USelectMenu
          v-model="form.allowedSources"
          data-testid="metatype-sources"
          :items="endpointItems"
          value-key="value"
          multiple
          :placeholder="t('metamodel.connection.any')"
          class="w-full"
        />
      </UFormField>
      <UFormField
        :label="t('metamodel.connection.targets')"
        name="allowedTargetMetatypeIds"
        :error="errors.allowedTargetMetatypeIds"
      >
        <USelectMenu
          v-model="form.allowedTargets"
          data-testid="metatype-targets"
          :items="endpointItems"
          value-key="value"
          multiple
          :placeholder="t('metamodel.connection.any')"
          class="w-full"
        />
      </UFormField>
    </template>
    <UFormField
      :label="t('metamodel.metatype.base')"
      name="baseMetatypeId"
      :error="errors.baseMetatypeId"
      :help="t('metamodel.metatype.baseHelp')"
    >
      <USelect v-model="form.baseMetatypeId" data-testid="metatype-base" :items="baseItems" class="w-full" />
    </UFormField>
    <UFormField :label="t('metamodel.metatype.layer')" name="architectureLayerId" :error="errors.architectureLayerId" :help="t('metamodel.metatype.layerHelp')">
      <USelect v-model="form.layerId" data-testid="metatype-layer" :items="layerItems" class="w-full" />
    </UFormField>

    <SolutionDecisions v-if="affected.length > 0" v-model="decisions" :solutions="affected" />
    <div v-if="!stale" class="flex justify-end gap-2">
      <UButton data-testid="metatype-cancel" color="neutral" variant="ghost" :label="t('common.cancel')" @click="emit('cancel')" />
      <UButton type="submit" data-testid="metatype-submit" :loading="submitting" :disabled="!decided" :label="t('metamodel.save')" />
    </div>
  </form>
</template>
