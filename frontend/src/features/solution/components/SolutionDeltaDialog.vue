<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { fetchMetatype, fetchMetatypes, type PropertyMapping } from '../../metamodel/api/metamodel'
import { rateLimitMessage, type Rejection } from '../../../shared/api/problem'
import { cachedFetch, readCache } from '../offline/host'
import type { KeptChange } from '../offline/changes'
import { failedOffline, keepsOffline } from '../offline/detect'
import { checkBeforeKeeping, keepChange, keepProblem, keptFor, proposalNameTaken } from '../offline/keeping'
import { createSolutionDelta, fetchSolutionLandscape, updateSolutionDelta, type SolutionDelta } from '../api/solutions'
import { label, labelKeys } from '../../../i18n/labels'
import SpellTextarea from '../../documentation/components/SpellTextarea.vue'
import PropertyInput, { type ReferenceChoice } from '../../entity/components/PropertyInput.vue'
import StaleVersionNotice from '../../../shared/components/StaleVersionNotice.vue'
import type { Values } from '../deltaMerge'
import { asInput, display, useDeltaEditing } from '../state/deltaEditing'
import DeltaFieldStatus from './DeltaFieldStatus.vue'

// The dialog "New entity" of SCR-061 (US-040 AC1, AC4; design D9 of us-040-entity-deltas): an
// element metatype, name, description and one field per active property mapping of the
// metatype. The backend checks the delta like the write of a new entity; a rejection keeps the
// dialog open and shows each message at the field it names.
// With `delta` the dialog edits a proposed entity (US-177; design D1, D6 of us-177-edit-proposed-entity): the metatype is shown as
// text, the fields hold the delta, and the save replaces its whole content (`PUT` with the version of the delta). A restricted
// value shows as "Restricted" without an input and is never sent, so it survives the edit; a value the person may read but not
// write, and a value of a property that is no longer active, are sent as they are. Concurrent edits merge as in the dialog
// "Modify entity" (state/deltaEditing.ts); an entity removed meanwhile is proposed again with the metatype.
const props = defineProps<{ solutionId: string; delta?: SolutionDelta; /** an entry of "Changes not applied" edited here (US-169, design D5): its own values fill the inputs, a save replaces it */ entry?: KeptChange; /** the deltas the page loaded: a proposed name held there cannot be proposed again offline */ deltas?: SolutionDelta[]; fetchFn?: typeof fetch }>()
const emit = defineEmits<{ created: [delta: SolutionDelta]; saved: [delta: SolutionDelta]; kept: []; completed: []; reload: []; cancel: [] }>()
const { t } = useI18n()
// the reads of the dialog answer from the cache of this window when the connection is lost (US-169, design D3)
const readFn = cachedFetch(props.fetchFn)
const offlineChoices = ref(false)
const keeping = ref(false)
// the change of this entity kept on the device, whose values the inputs show: a save states it anew
const shownKept = ref(props.entry?.id)
const waiting = () => (props.delta ? keptFor(props.solutionId, { deltaId: props.delta.id }) : props.entry?.state === 'kept' ? props.entry : undefined)

const NAME_MAX = 255
const DESCRIPTION_MAX = 2000

/** The candidates of a reference: the entities of the baseline whose metatype the property references. */
function searchBaseline(mapping: PropertyMapping): (term: string) => Promise<ReferenceChoice[]> {
  return async (term) => {
    const refMetatype = mapping.propertyDefinition.refMetatype?.id
    if (!refMetatype) return []
    try {
      const outcome = await fetchSolutionLandscape(props.solutionId, { q: term, metatypeId: refMetatype, pageSize: 50 }, readFn)
      if (outcome.ok) {
        offlineChoices.value = false
        return outcome.value.items.map((entry) => ({ label: entry.name, value: String(entry.id) }))
      }
      if (!keepsOffline(outcome.rejection)) return []
    } catch (error) {
      if (!failedOffline(error)) return []
    }
    // no connection: the entities of the baseline pages this window read, filtered by the name here (design D3)
    offlineChoices.value = true
    return readCache.entities(props.solutionId, refMetatype, term).map((entry) => ({ label: entry.name, value: String(entry.id) }))
  }
}

const metatypes = ref<{ label: string; value: string }[]>([])
const metatype = ref<string>()
const mappings = ref<PropertyMapping[]>([])
const name = ref('')
const description = ref('')
// a number field gives a number at run time, every other field text; the contract sends text
const values = ref<Record<string, string>>({})
const fieldErrors = ref<Record<string, string>>({})
const failure = ref<string>()
const stale = ref(false)
const loaded = ref(!props.delta)
const form = ref<HTMLFormElement>()
// edit: the properties whose value the person may not read, and the values of properties without an active mapping
const restricted = ref<Set<string>>(new Set())
const kept = ref<Record<string, string>>({})
const editMetatypeName = computed(() => label(labelKeys.metatype(props.delta?.metatypeId ?? ''), props.delta?.metatypeName ?? ''))

const deltaEditing = useDeltaEditing({
  solutionId: () => props.solutionId,
  fetchFn: () => props.fetchFn,
  delta: props.delta,
  ownValues,
  setOwn,
  fromDelta,
  editorOf: (key, fresh) => fresh.fieldEditors.find((editor) => (editor.field === 'property' ? editor.propertyDefId === key : editor.field === key))?.lastEditedBy.name,
  shownIn: (key, fresh) => {
    if (key === 'name') return fresh.name
    if (key === 'description') return fresh.description ?? ''
    const value = fresh.properties.find((candidate) => candidate.propertyDefId === key)
    return value ? (display(value) ?? '') : undefined
  },
  fits: (fresh) => (fresh.deltaType !== 'new' ? 'other' : fresh.entityId !== null ? 'completed' : 'fits'),
  busy: () => !loaded.value,
  form,
})
const { notices, announcement, removedNotice, highlight } = deltaEditing
const saving = computed(() => submitting.value || deltaEditing.saving.value)
const submitting = ref(false)

const nameValid = computed(() => name.value.trim().length > 0)
const canSave = computed(() => (props.delta ? loaded.value : metatype.value !== undefined) && nameValid.value && !saving.value && !keeping.value)

/** The fields of a delta as the inputs hold them; a restricted value is never part of it. */
function fromDelta(delta: SolutionDelta): Values {
  const fields: Values = { name: delta.name, description: delta.description ?? '' }
  for (const value of delta.properties) {
    if (value.redacted) continue
    if (mappings.value.some((mapping) => mapping.propertyDefinition.id === value.propertyDefId)) fields[value.propertyDefId] = asInput(value)
  }
  return fields
}

function ownValues(): Values {
  const own: Values = { name: name.value, description: description.value }
  for (const [id, value] of Object.entries(values.value)) {
    const raw: unknown = value
    if (raw !== undefined && !restricted.value.has(id)) own[id] = raw === null ? '' : String(raw)
  }
  return own
}

function setOwn(fields: Values) {
  name.value = fields.name ?? ''
  description.value = fields.description ?? ''
  const next: Record<string, string> = {}
  for (const [id, value] of Object.entries(fields)) {
    if (id !== 'name' && id !== 'description' && value !== undefined) next[id] = value
  }
  values.value = next
}

function fieldLabel(key: string): string {
  if (key === 'name') return t('solutions.deltas.name')
  if (key === 'description') return t('solutions.deltas.description')
  const mapping = mappings.value.find((candidate) => candidate.propertyDefinition.id === key)
  return mapping ? definitionLabel(mapping) : key
}

/** Takes the values without an input from the delta: the restricted and the kept ones; also after someone else saved. */
function readFixed(delta: SolutionDelta) {
  restricted.value = new Set(delta.properties.filter((value) => value.redacted).map((value) => value.propertyDefId))
  kept.value = Object.fromEntries(
    delta.properties
      .filter((value) => !value.redacted && !mappings.value.some((mapping) => mapping.propertyDefinition.id === value.propertyDefId))
      .map((value) => [value.propertyDefId, asInput(value)]),
  )
}
// a removed delta keeps the last ones, so that saving proposes them again
watch(deltaEditing.editing, (delta) => delta && readFixed(delta), { flush: 'sync' })

function definitionLabel(mapping: PropertyMapping): string {
  return mapping.propertyDefinition.label ?? mapping.propertyDefinition.name
}

watch(metatype, async (id) => {
  if (props.delta) return
  mappings.value = []
  values.value = {}
  fieldErrors.value = {}
  if (!id) return
  try {
    const detail = await fetchMetatype(id, readFn)
    mappings.value = (detail.propertyMappings ?? [])
      .filter((mapping) => mapping.state === undefined || mapping.state === 'active')
      .sort((a, b) => a.sortOrder - b.sortOrder)
    // the entry edited here: its own values fill the inputs once
    if (props.entry && id === props.entry.metatypeId && !entryFilled) {
      entryFilled = true
      setOwn({ ...props.entry.own })
    }
  } catch {
    failure.value = t('solutions.deltas.propertiesFailed')
  }
})
let entryFilled = false

onMounted(async () => {
  if (props.delta) {
    metatype.value = props.delta.metatypeId
    try {
      const detail = await fetchMetatype(props.delta.metatypeId, readFn)
      mappings.value = (detail.propertyMappings ?? [])
        .filter((mapping) => mapping.state === undefined || mapping.state === 'active')
        .sort((a, b) => a.sortOrder - b.sortOrder)
      readFixed(props.delta)
      deltaEditing.adopt(props.delta)
      const keptChange = props.entry ?? waiting()
      if (keptChange?.action === 'edit-proposal') {
        shownKept.value = keptChange.id
        setOwn({ ...ownValues(), ...keptChange.own })
      }
      loaded.value = true
    } catch (error) {
      failure.value = failedOffline(error) ? t('solutions.offline.needsConnection') : t('solutions.deltas.edit.loadFailed')
    }
    return
  }
  try {
    metatypes.value = (await fetchMetatypes(readFn))
      .filter((candidate) => !candidate.isConnection)
      .map((candidate) => ({ label: label(labelKeys.metatype(candidate.id), candidate.name), value: candidate.id }))
      .sort((a, b) => a.label.localeCompare(b.label))
    if (props.entry?.metatypeId) metatype.value = props.entry.metatypeId
  } catch (error) {
    failure.value = failedOffline(error) ? t('solutions.offline.needsConnection') : t('solutions.deltas.metatypesFailed')
  }
})

function written(): { propertyDefId: string; value: string }[] {
  return mappings.value
    .map((mapping) => {
      const value: unknown = values.value[mapping.propertyDefinition.id]
      return { propertyDefId: mapping.propertyDefinition.id, value: value === null || value === undefined ? '' : String(value) }
    })
    .filter((entry) => entry.value.length > 0 && !restricted.value.has(entry.propertyDefId))
    .concat(props.delta ? Object.entries(kept.value).map(([propertyDefId, value]) => ({ propertyDefId, value })) : [])
}

/**
 * No answer of the application, or the session ended: the proposal, or the edit of a proposed entity, is kept on the device (US-169,
 * design D1). It is checked locally first: name, description, mandatory properties and a name no other proposal of the metatype holds.
 */
async function keepOffline(): Promise<void> {
  if (!metatype.value) return
  keeping.value = true
  try {
    const delta = deltaEditing.editing.value
    const own = ownValues()
    // a new proposal holds no empty value; in an edit an emptied input is a change
    if (!delta) for (const key of Object.keys(own)) if (key !== 'name' && key !== 'description' && own[key] === '') delete own[key]
    const base = delta ? { ...deltaEditing.baseValues.value } : {}
    const mandatory = mappings.value
      .filter((mapping) => mapping.necessity === 'mandatory' && !restricted.value.has(mapping.propertyDefinition.id))
      .map((mapping) => ({ key: mapping.propertyDefinition.id, label: definitionLabel(mapping) }))
    const errors = checkBeforeKeeping({ base, own, requireName: true, mandatory, allowEmpty: !delta || waiting() !== undefined })
    if (!errors.name && proposalNameTaken(props.solutionId, metatype.value, own.name ?? '', (props.deltas ?? []).filter((candidate) => candidate.id !== delta?.id), props.entry?.id)) errors.name = t('solutions.offline.check.exists')
    const { _: general, ...byField } = errors
    fieldErrors.value = byField
    if (general || Object.keys(byField).length > 0) {
      failure.value = general
      return
    }
    const labels = Object.fromEntries(Object.keys(own).map((key) => [key, fieldLabel(key)]))
    const outcome = await keepChange(props.solutionId, {
      action: delta ? 'edit-proposal' : 'propose',
      deltaId: delta?.id,
      baseVersion: delta?.version,
      name: own.name ?? '',
      metatypeId: metatype.value,
      metatypeName: delta ? delta.metatypeName : metatypes.value.find((candidate) => candidate.value === metatype.value)?.label,
      labels,
      base,
      own,
      changeId: shownKept.value,
    })
    if (outcome === undefined) {
      failure.value = t('common.backendUnreachable')
      return
    }
    failure.value = keepProblem(outcome)
    if (!failure.value) emit('kept')
  } finally {
    keeping.value = false
  }
}

function showRejection(rejection: Rejection, sent: { propertyDefId: string }[]) {
  if (keepsOffline(rejection)) {
    void keepOffline()
    return
  }
  if (rejection.status === 412) {
    stale.value = true
    return
  }
  if (rejection.status === 409) {
    emit('completed')
    failure.value = t('solutions.deltas.completed')
    return
  }
  if (rejection.status === 403) {
    failure.value = t('solutions.deltas.restricted')
    return
  }
  if (rejection.status === 422) {
    const errors = rejection.errors?.length
      ? rejection.errors
      : rejection.invalidFields.map((field) => ({ field, message: rejection.detail ?? t('solutions.deltas.invalid') }))
    const general: string[] = []
    const byField: Record<string, string> = {}
    for (const error of errors) {
      const property = /^properties\[(\d+)\]/.exec(error.field)
      if (property) {
        const id = sent[Number(property[1])]?.propertyDefId
        if (id) byField[id] = error.message
        else general.push(error.message)
      } else if (['name', 'description', 'metatypeId'].includes(error.field)) {
        byField[error.field] = error.message
      } else {
        general.push(error.message)
      }
    }
    fieldErrors.value = byField
    failure.value = general.length > 0 ? general.join(' ') : undefined
    return
  }
  failure.value = rateLimitMessage(rejection) ?? t('solutions.deltas.createFailed')
}

async function save() {
  failure.value = undefined
  stale.value = false
  fieldErrors.value = {}
  if (!canSave.value || !metatype.value) return
  // the entity has a kept change that waits for the merge: this save belongs to it, or the merge would overwrite it with the older value
  if (waiting()) return keepOffline()
  if (props.delta) return saveEdit(metatype.value)
  submitting.value = true
  const properties = written()
  try {
    const outcome = await createSolutionDelta(
      props.solutionId,
      {
        deltaType: 'new',
        metatypeId: metatype.value,
        name: name.value,
        ...(description.value.length > 0 ? { description: description.value } : {}),
        properties,
      },
      props.fetchFn,
    )
    if (outcome.ok) {
      emit('created', outcome.value)
      return
    }
    showRejection(outcome.rejection, properties)
  } catch (error) {
    if (failedOffline(error)) await keepOffline()
    else failure.value = t('common.backendUnreachable')
  } finally {
    submitting.value = false
  }
}

/** The save of an edit: the whole content replaces the delta; a delta removed meanwhile is proposed again. */
async function saveEdit(metatypeId: string) {
  let sent: { propertyDefId: string }[] = []
  try {
    const result = await deltaEditing.save({
      send: (target) => {
        sent = written()
        const content = { name: name.value, ...(description.value.length > 0 ? { description: description.value } : {}), properties: written() }
        return target
          ? updateSolutionDelta(props.solutionId, target.id, content, target.version, props.fetchFn)
          : createSolutionDelta(props.solutionId, { deltaType: 'new', metatypeId, ...content }, props.fetchFn)
      },
      show: (rejection) => showRejection(rejection, sent),
      loadFailed: () => {
        if (keepsOffline(deltaEditing.lastRead.value)) void keepOffline()
        else failure.value = t('solutions.deltas.edit.loadFailed')
      },
      completed: () => {
        emit('completed')
        failure.value = t('solutions.deltas.completed')
      },
    })
    if (result.kind === 'saved') emit('saved', result.delta)
    else if (result.kind === 'stale') stale.value = true
  } catch (error) {
    if (failedOffline(error)) await keepOffline()
    else failure.value = t('common.backendUnreachable')
  }
}
</script>

<template>
  <form ref="form" class="flex flex-col gap-4" novalidate data-testid="delta-dialog" @submit.prevent="save">
    <p v-if="offlineChoices" class="text-sm text-muted" data-testid="delta-offline-choices">{{ t('solutions.offline.knownOnly') }}</p>
    <p role="status" class="sr-only" data-testid="delta-announcement">{{ announcement }}</p>
    <UAlert v-if="removedNotice" color="warning" variant="subtle" data-testid="delta-removed" :description="t('solutions.deltas.edit.removed')" />
    <UFormField v-if="props.delta" :label="t('solutions.deltas.metatype')">
      <p class="text-sm" data-testid="delta-metatype-text">{{ editMetatypeName }}</p>
    </UFormField>
    <UFormField v-else :label="t('solutions.deltas.metatype')" :error="fieldErrors.metatypeId" required>
      <USelect
        v-model="metatype"
        data-testid="delta-metatype"
        :items="metatypes"
        class="w-full"
      />
    </UFormField>
    <div role="group" data-field="name" :aria-label="fieldLabel('name')" :aria-describedby="notices['name'] ? 'modify-notice-name' : undefined" :class="{ 'oea-live-changed': highlight.isMarked('name') }">
      <UFormField :label="t('solutions.deltas.name')" :error="fieldErrors.name" required>
        <UInput v-model="name" data-testid="delta-name" class="w-full" :maxlength="NAME_MAX" />
        <DeltaFieldStatus field="name" :label="fieldLabel('name')" :editors="[]" :notice="notices['name']" @take-over="deltaEditing.takeOver('name')" @keep="deltaEditing.dismiss('name')" />
      </UFormField>
    </div>
    <div role="group" data-field="description" :aria-label="fieldLabel('description')" :aria-describedby="notices['description'] ? 'modify-notice-description' : undefined" :class="{ 'oea-live-changed': highlight.isMarked('description') }">
      <UFormField :label="t('solutions.deltas.description')" :error="fieldErrors.description">
        <SpellTextarea v-model="description" data-testid="delta-description" class="w-full" :rows="3" :maxlength="DESCRIPTION_MAX" autoresize :fetch-fn="fetchFn" />
        <DeltaFieldStatus field="description" :label="fieldLabel('description')" :editors="[]" :notice="notices['description']" @take-over="deltaEditing.takeOver('description')" @keep="deltaEditing.dismiss('description')" />
      </UFormField>
    </div>

    <div
      v-for="mapping in mappings"
      :key="mapping.propertyDefinition.id"
      role="group"
      :data-field="mapping.propertyDefinition.id"
      :aria-label="definitionLabel(mapping)"
      :aria-describedby="notices[mapping.propertyDefinition.id] ? `modify-notice-${mapping.propertyDefinition.id}` : undefined"
      :class="{ 'oea-live-changed': highlight.isMarked(mapping.propertyDefinition.id) }"
    >
      <UFormField
        :label="definitionLabel(mapping)"
        :required="mapping.necessity === 'mandatory'"
        :error="fieldErrors[mapping.propertyDefinition.id]"
        :data-testid="`delta-property-${mapping.propertyDefinition.name}`"
      >
        <p v-if="restricted.has(mapping.propertyDefinition.id)" class="text-sm text-muted" data-testid="delta-restricted">{{ t('solutions.deltas.edit.restrictedValue') }}</p>
        <template v-else>
          <PropertyInput
            v-model="values[mapping.propertyDefinition.id]"
            :mapping="mapping"
            :search-references="searchBaseline(mapping)"
            :fetch-fn="fetchFn"
          />
          <DeltaFieldStatus :field="mapping.propertyDefinition.id" :label="definitionLabel(mapping)" :editors="[]" :notice="notices[mapping.propertyDefinition.id]" @take-over="deltaEditing.takeOver(mapping.propertyDefinition.id)" @keep="deltaEditing.dismiss(mapping.propertyDefinition.id)" />
        </template>
      </UFormField>
    </div>

    <StaleVersionNotice v-if="stale" @reload="emit('reload')" />
    <UAlert v-if="failure" data-testid="delta-failure" color="error" variant="subtle" :description="failure" />

    <div class="flex justify-end gap-2">
      <UButton color="neutral" variant="ghost" :label="t('common.cancel')" @click="emit('cancel')" />
      <UButton type="submit" data-testid="delta-save" :disabled="!canSave" :loading="saving" :label="t(props.delta ? 'solutions.deltas.edit.save' : 'solutions.deltas.save')" />
    </div>
  </form>
</template>
