<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { fetchMetatype, type PropertyMapping } from '../../metamodel/api/metamodel'
import { rateLimitMessage, type Rejection } from '../../../shared/api/problem'
import { cachedFetch, readCache } from '../offline/host'
import { failedOffline, keepsOffline } from '../offline/detect'
import type { KeptChange } from '../offline/changes'
import { fieldsOfEntity } from '../offline/fields'
import { checkBeforeKeeping, keepChange, keepProblem, keptFor } from '../offline/keeping'
import {
  createSolutionDelta,
  fetchSolutionLandscape,
  fetchSolutionLandscapeEntity,
  updateSolutionDelta,
  type SolutionDelta,
  type SolutionLandscapeEntity,
} from '../api/solutions'
import SpellTextarea from '../../documentation/components/SpellTextarea.vue'
import PropertyInput, { type ReferenceChoice } from '../../entity/components/PropertyInput.vue'
import StaleVersionNotice from '../../../shared/components/StaleVersionNotice.vue'
import PresenceParticipants from '../../../shared/presence/PresenceParticipants.vue'
import { usePresence } from '../../../shared/presence/usePresence'
import { type Values } from '../deltaMerge'
import { asInput, display, shownValue, useDeltaEditing } from '../state/deltaEditing'
import DeltaFieldStatus from './DeltaFieldStatus.vue'

// The dialog "Modify entity" of SCR-061 (US-041 AC1, AC2; design D6 of us-041-modified-delta):
// per field the current value of the catalog, read-only, and an input for the new value. The
// server records the current values as the before values. Only changed fields are sent; a cleared
// property input removes the value. Opened with a delta, it edits that delta (updateSolutionDelta)
// and starts from its after values.
// Concurrent editing (US-168, design D6, D7 of us-168-presence-and-concurrent-editing) is in state/deltaEditing.ts, shared with
// the dialog "Edit proposed entity": the delta is read again on a hint of the stream and merged field by field with what the
// person typed, a field both changed shows a notice with "Take over" and "Keep mine", and a save refused as stale (412) reads,
// merges and sends again. What stays here: the field of a person who edits it is marked with the name (presence), the current
// values of the entity, and the concurrent first capture (`DELTA_EXISTS`).
const props = defineProps<{ solutionId: string; entityId: number; delta?: SolutionDelta; /** an entry of "Changes not applied" edited here (US-169, design D5): its own values fill the inputs, a save replaces it */ entry?: KeptChange; fetchFn?: typeof fetch }>()
// `reload`: the delta was changed by someone else (412); the page closes the dialog and reads the deltas again
const emit = defineEmits<{ saved: [delta: SolutionDelta]; kept: []; completed: []; cancel: []; reload: [] }>()
const { t } = useI18n()
// the reads of the dialog answer from the cache of this window when the connection is lost (US-169, design D3)
const readFn = cachedFetch(props.fetchFn)
const offlineChoices = ref(false)
const keeping = ref(false)
// the change of this entity kept on the device, whose values the inputs show: a save states it anew
const shownKept = ref<string>()
const waiting = () => keptFor(props.solutionId, { entityId: props.entityId, deltaId: props.delta?.id })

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

const entity = ref<SolutionLandscapeEntity>()
const mappings = ref<PropertyMapping[]>([])
const name = ref<string>()
const description = ref<string>()
// undefined: not part of the change; a number field gives a number at run time
const values = ref<Record<string, string | undefined>>({})
const fieldErrors = ref<Record<string, string>>({})
const failure = ref<string>()
const loaded = ref(false)
const stale = ref(false)
const form = ref<HTMLFormElement>()
const presence = usePresence({ path: () => `/solutions/${props.solutionId}/entities/${props.entityId}/presence` })

const deltaEditing = useDeltaEditing({
  solutionId: () => props.solutionId,
  fetchFn: () => props.fetchFn,
  delta: props.delta,
  ownValues,
  setOwn,
  fromDelta,
  editorOf,
  shownIn,
  fits: (delta) => (delta.deltaType === 'modified' ? 'fits' : 'other'),
  busy: () => !loaded.value,
  form,
})
const { notices, announcement, removedNotice, highlight, saving } = deltaEditing
const canSave = computed(() => loaded.value && !saving.value && !keeping.value)

function current(propertyDefId: string): string {
  const value = entity.value?.properties.find((candidate) => candidate.propertyDefId === propertyDefId)
  if (!value) return t('solutions.deltas.modify.noValue')
  if (value.redacted) return t('solutions.deltas.modify.hidden')
  return shownValue(value, propertyDefId) ?? t('solutions.deltas.modify.noValue')
}

onMounted(async () => {
  try {
    entity.value = await fetchSolutionLandscapeEntity(props.solutionId, props.entityId, readFn)
    const detail = await fetchMetatype(entity.value.metatypeId, readFn)
    mappings.value = (detail.propertyMappings ?? [])
      .filter((mapping) => mapping.state === undefined || mapping.state === 'active')
      .sort((a, b) => a.sortOrder - b.sortOrder)
    if (props.delta) deltaEditing.adopt(props.delta)
    const keptChange = props.entry ?? waiting()
    if (keptChange?.action === 'modify') {
      shownKept.value = keptChange.id
      setOwn({ ...ownValues(), ...keptChange.own })
    }
    loaded.value = true
  } catch (error) {
    // not read before and no connection: nothing to edit (design D3)
    failure.value = failedOffline(error) ? t('solutions.offline.needsConnection') : t('solutions.deltas.modify.loadFailed')
  }
})

/** The fields of a delta as the inputs hold them; a hidden value is never part of it. */
function fromDelta(delta: SolutionDelta): Values {
  const fields: Values = {}
  for (const change of delta.changes) {
    if (change.field === 'name') fields.name = display(change.after) ?? ''
    else if (change.field === 'description') fields.description = display(change.after) ?? ''
    else if (change.propertyDefId && !change.redacted) fields[change.propertyDefId] = asInput(change.after)
  }
  return fields
}

/** What the inputs hold now, by field. */
function ownValues(): Values {
  const own: Values = {}
  if (name.value !== undefined) own.name = name.value
  if (description.value !== undefined) own.description = description.value
  for (const [id, value] of Object.entries(values.value)) {
    const raw: unknown = value
    if (raw !== undefined) own[id] = raw === null ? '' : String(raw)
  }
  return own
}

function setOwn(fields: Values) {
  name.value = fields.name
  description.value = fields.description
  const next: Record<string, string | undefined> = {}
  for (const [id, value] of Object.entries(fields)) {
    if (id !== 'name' && id !== 'description') next[id] = value
  }
  values.value = next
}

/** The person who set a field in the delta read now; for a field taken out, the last editor of the delta only if it was the only save in between. */
function editorOf(key: string, fresh: SolutionDelta, baseVersion: number): string | undefined {
  const change = fresh.changes.find((candidate) => (candidate.field === 'property' ? candidate.propertyDefId === key : candidate.field === key))
  if (change) return change.lastEditedBy?.name
  return fresh.version === baseVersion + 1 ? fresh.lastEditedBy.name : undefined
}

/** The value of a field in the delta read now, for the notice. */
function shownIn(key: string, fresh: SolutionDelta): string | undefined {
  const change = fresh.changes.find((candidate) => (candidate.field === 'property' ? candidate.propertyDefId === key : candidate.field === key))
  return change ? (display(change.after) ?? '') : undefined
}

function fieldLabel(key: string): string {
  if (key === 'name') return t('solutions.deltas.name')
  if (key === 'description') return t('solutions.deltas.description')
  const mapping = mappings.value.find((candidate) => candidate.propertyDefinition.id === key)
  return mapping ? (mapping.propertyDefinition.label ?? mapping.propertyDefinition.name) : key
}

/** The others who edit a field now, from the presence of the dialog. */
function editors(key: string) {
  const field = key === 'name' || key === 'description' ? key : `value:${key}`
  return presence.others.value.filter((person) => person.focus === field)
}

function written(): { propertyDefId: string; value: string }[] {
  return Object.entries(values.value).flatMap(([propertyDefId, value]) => {
    const raw: unknown = value
    return raw === undefined ? [] : [{ propertyDefId, value: raw === null ? '' : String(raw) }]
  })
}

/**
 * No answer of the application, or the session ended: the change is kept on the device (US-169, design D1). It is checked locally first;
 * the base is the delta as last read, or the baseline.
 */
async function keepOffline(): Promise<void> {
  if (!entity.value) return
  keeping.value = true
  try {
    const own = ownValues()
    const delta = deltaEditing.editing.value
    const base = { ...fieldsOfEntity(entity.value), ...(delta ? deltaEditing.baseValues.value : {}) }
    const errors = checkBeforeKeeping({ base, own, allowEmpty: waiting() !== undefined })
    const { _: general, ...byField } = errors
    fieldErrors.value = byField
    if (general || Object.keys(byField).length > 0) {
      failure.value = general
      return
    }
    const labels = Object.fromEntries(Object.keys(own).map((key) => [key, fieldLabel(key)]))
    const outcome = await keepChange(props.solutionId, {
      action: 'modify',
      entityId: props.entityId,
      deltaId: delta?.id,
      baseVersion: delta?.version,
      name: entity.value.name,
      metatypeId: entity.value.metatypeId,
      metatypeName: entity.value.metatypeName,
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
      const id = property ? sent[Number(property[1])]?.propertyDefId : undefined
      if (id) byField[id] = error.message
      else if (error.field === 'name' || error.field === 'description') byField[error.field] = error.message
      else general.push(error.message)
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
  if (!canSave.value) return
  // the entity has a kept change that waits for the merge: this save belongs to it, or the merge would overwrite it with the older value
  if (waiting()) return keepOffline()
  // what the last attempt sent: a field error names its index
  let sent: { propertyDefId: string; value: string }[] = []
  try {
    const result = await deltaEditing.save({
      send: (target) => {
        sent = written()
        const changes = {
          ...(name.value !== undefined && name.value !== entity.value?.name ? { name: name.value } : {}),
          ...(description.value !== undefined && description.value !== entity.value?.description ? { description: description.value } : {}),
          properties: sent,
        }
        return target
          ? updateSolutionDelta(props.solutionId, target.id, changes, target.version, props.fetchFn)
          : createSolutionDelta(props.solutionId, { deltaType: 'modified', entityId: props.entityId, ...changes }, props.fetchFn)
      },
      async handle(rejection, target, helpers) {
        if (rejection.status === 422 && !target && rejection.errors?.some((error) => error.code === 'DELTA_EXISTS')) {
          // someone captured a delta for this entity meanwhile: edit that one; without its ID the capture ran at the same moment
          if (!rejection.deltaId) return 'retry'
          const result = await helpers.read(rejection.deltaId)
          if (result === 'failed') {
            failure.value = t('solutions.deltas.modify.loadFailed')
            return 'stop'
          }
          if (result === 'other') {
            showRejection(rejection, sent)
            return 'stop'
          }
          return helpers.unseenConflict() ? 'stop' : 'retry'
        }
        return undefined
      },
      show: (rejection) => showRejection(rejection, sent),
      loadFailed: () => {
        if (keepsOffline(deltaEditing.lastRead.value)) void keepOffline()
        else failure.value = t('solutions.deltas.modify.loadFailed')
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
  <form ref="form" class="flex flex-col gap-4" novalidate data-testid="modify-dialog" @submit.prevent="save">
    <div class="flex min-h-7 items-start justify-between gap-3">
      <p v-if="entity" class="text-sm text-muted">{{ t('solutions.deltas.modify.hint') }}</p>
      <PresenceParticipants :people="presence.people.value" class="ms-auto shrink-0" />
    </div>
    <p role="status" class="sr-only" data-testid="modify-announcement">{{ announcement }}</p>

    <UAlert
      v-if="removedNotice"
      color="warning"
      variant="subtle"
      data-testid="modify-removed"
      :description="t('solutions.deltas.modify.concurrent.removed')"
    />

    <fieldset v-if="entity" :disabled="saving" class="flex flex-col gap-4">
      <div role="group" data-field="name" :aria-label="fieldLabel('name')" :aria-describedby="notices['name'] ? 'modify-notice-name' : undefined" :class="{ 'oea-live-changed': highlight.isMarked('name') }" @focusin="presence.focus('name')" @focusout="presence.focus(null)">
        <UFormField :label="t('solutions.deltas.name')" :error="fieldErrors.name" data-testid="modify-field-name">
          <p class="text-sm text-muted" data-testid="modify-current">{{ t('solutions.deltas.modify.current', { value: entity.name }) }}</p>
          <UInput v-model="name" data-testid="modify-name" class="w-full" :maxlength="NAME_MAX" :placeholder="entity.name" />
          <DeltaFieldStatus field="name" :label="fieldLabel('name')" :editors="editors('name')" :notice="notices['name']" @take-over="deltaEditing.takeOver('name')" @keep="deltaEditing.dismiss('name')" />
        </UFormField>
      </div>
      <div role="group" data-field="description" :aria-label="fieldLabel('description')" :aria-describedby="notices['description'] ? 'modify-notice-description' : undefined" :class="{ 'oea-live-changed': highlight.isMarked('description') }" @focusin="presence.focus('description')" @focusout="presence.focus(null)">
        <UFormField :label="t('solutions.deltas.description')" :error="fieldErrors.description" data-testid="modify-field-description">
          <p class="text-sm text-muted" data-testid="modify-current">
            {{ t('solutions.deltas.modify.current', { value: entity.description || t('solutions.deltas.modify.noValue') }) }}
          </p>
          <SpellTextarea v-model="description" data-testid="modify-description" class="w-full" :rows="2" :maxlength="DESCRIPTION_MAX" autoresize :fetch-fn="fetchFn" />
          <DeltaFieldStatus field="description" :label="fieldLabel('description')" :editors="editors('description')" :notice="notices['description']" @take-over="deltaEditing.takeOver('description')" @keep="deltaEditing.dismiss('description')" />
        </UFormField>
      </div>
      <div
        v-for="mapping in mappings"
        :key="mapping.propertyDefinition.id"
        role="group"
        :data-field="mapping.propertyDefinition.id"
        :aria-label="fieldLabel(mapping.propertyDefinition.id)"
        :aria-describedby="notices[mapping.propertyDefinition.id] ? `modify-notice-${mapping.propertyDefinition.id}` : undefined"
        :class="{ 'oea-live-changed': highlight.isMarked(mapping.propertyDefinition.id) }"
        @focusin="presence.focus(`value:${mapping.propertyDefinition.id}`)"
        @focusout="presence.focus(null)"
      >
        <UFormField
          :label="mapping.propertyDefinition.label ?? mapping.propertyDefinition.name"
          :required="mapping.necessity === 'mandatory'"
          :error="fieldErrors[mapping.propertyDefinition.id]"
          :data-testid="`modify-property-${mapping.propertyDefinition.name}`"
        >
          <p class="text-sm text-muted" data-testid="modify-current">
            {{ t('solutions.deltas.modify.current', { value: current(mapping.propertyDefinition.id) }) }}
          </p>
          <PropertyInput
            v-model="values[mapping.propertyDefinition.id]"
            :mapping="mapping"
            :search-references="searchBaseline(mapping)"
            :fetch-fn="fetchFn"
          />
          <DeltaFieldStatus :field="mapping.propertyDefinition.id" :label="fieldLabel(mapping.propertyDefinition.id)" :editors="editors(mapping.propertyDefinition.id)" :notice="notices[mapping.propertyDefinition.id]" @take-over="deltaEditing.takeOver(mapping.propertyDefinition.id)" @keep="deltaEditing.dismiss(mapping.propertyDefinition.id)" />
        </UFormField>
      </div>
    </fieldset>

    <p v-if="offlineChoices" class="text-sm text-muted" data-testid="modify-offline-choices">{{ t('solutions.offline.knownOnly') }}</p>
    <StaleVersionNotice v-if="stale" @reload="emit('reload')" />
    <UAlert v-if="failure" data-testid="modify-failure" color="error" variant="subtle" :description="failure" />

    <div class="flex justify-end gap-2">
      <UButton color="neutral" variant="ghost" :label="t('common.cancel')" @click="emit('cancel')" />
      <UButton type="submit" data-testid="modify-save" :disabled="!canSave" :loading="saving" :label="t('solutions.deltas.modify.save')" />
    </div>
  </form>
</template>
