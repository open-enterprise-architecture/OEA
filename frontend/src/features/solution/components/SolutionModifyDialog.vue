<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { fetchMetatype, type PropertyMapping } from '../../metamodel/api/metamodel'
import { rateLimitMessage, type Rejection } from '../../../shared/api/problem'
import {
  createSolutionDelta,
  fetchSolutionDelta,
  fetchSolutionLandscape,
  fetchSolutionLandscapeEntity,
  updateSolutionDelta,
  type SolutionDelta,
  type SolutionDeltaValue,
  type SolutionLandscapeEntity,
} from '../api/solutions'
import SpellTextarea from '../../documentation/components/SpellTextarea.vue'
import PropertyInput, { type ReferenceChoice } from '../../entity/components/PropertyInput.vue'
import StaleVersionNotice from '../../../shared/components/StaleVersionNotice.vue'
import { backgroundFetch } from '../../../shared/live/backgroundFetch'
import { RetryLater, useLiveView } from '../../../shared/live/useLiveView'
import { changedKeys, useLiveHighlight } from '../../../shared/live/highlight'
import PresenceParticipants from '../../../shared/presence/PresenceParticipants.vue'
import { usePresence } from '../../../shared/presence/usePresence'
import { mergeDelta, type FieldConflict, type Values } from '../deltaMerge'
import DeltaFieldStatus from './DeltaFieldStatus.vue'

// The dialog "Modify entity" of SCR-061 (US-041 AC1, AC2; design D6 of us-041-modified-delta):
// per field the current value of the catalog, read-only, and an input for the new value. The
// server records the current values as the before values. Only changed fields are sent; a cleared
// property input removes the value. Opened with a delta, it edits that delta (updateSolutionDelta)
// and starts from its after values.
// Concurrent editing (US-168, design D6, D7 of us-168-presence-and-concurrent-editing): while the dialog is open the delta is
// read again on a hint of the stream and merged field by field with what the person typed (deltaMerge.ts); a field both
// changed keeps the own value and shows a notice with "Take over" and "Keep mine"; a save refused as stale (412) reads the
// delta, merges and sends again, three attempts in all. It stops when the merge finds a conflict the person has not seen: the notice
// shows first, and the next save stores the own value. The field of a person who edits it is marked with the name.
const props = defineProps<{ solutionId: string; entityId: number; delta?: SolutionDelta; fetchFn?: typeof fetch }>()
// `reload`: the delta was changed by someone else (412); the page closes the dialog and reads the deltas again
const emit = defineEmits<{ saved: [delta: SolutionDelta]; completed: []; cancel: []; reload: [] }>()
const { t } = useI18n()

const NAME_MAX = 255
const DESCRIPTION_MAX = 2000

/** The candidates of a reference: the entities of the baseline whose metatype the property references. */
function searchBaseline(mapping: PropertyMapping): (term: string) => Promise<ReferenceChoice[]> {
  return async (term) => {
    const refMetatype = mapping.propertyDefinition.refMetatype?.id
    if (!refMetatype) return []
    const outcome = await fetchSolutionLandscape(props.solutionId, { q: term, metatypeId: refMetatype, pageSize: 50 }, props.fetchFn)
    return outcome.ok ? outcome.value.items.map((entry) => ({ label: entry.name, value: String(entry.id) })) : []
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
const saving = ref(false)
const loaded = ref(false)
const stale = ref(false)
// the delta being edited: it changes when someone else captured one meanwhile, and it is gone when someone removed it
const editing = ref<SolutionDelta | undefined>(props.delta)
// what the dialog last took from the server, by field (`name`, `description`, the ID of a property)
let base: Values = {}
let baseVersion = props.delta?.version ?? 0
let readSeq = 0
let unmounted = false
interface Notice extends FieldConflict {
  /** the other value as the person reads it: a reference by its name */
  shown?: string
  /** who changed it, when the attribute names the person or the delta was the only save in between */
  by?: string
}
const notices = ref<Record<string, Notice>>({})
const announcement = ref('')
const removedNotice = ref(false)
const highlight = useLiveHighlight()
const form = ref<HTMLFormElement>()
const presence = usePresence({ path: () => `/solutions/${props.solutionId}/entities/${props.entityId}/presence` })

const canSave = computed(() => loaded.value && !saving.value)

function display(value: SolutionDeltaValue | null | undefined): string | undefined {
  if (!value) return undefined
  const shown = value.valueRef?.name ?? value.valueText ?? value.valueEnum ?? value.valueDate ?? value.valueInt ?? value.valueBool
  return shown === undefined || shown === null ? undefined : String(shown)
}

/** The value as the input holds it: text, a reference as its entity ID. */
function asInput(value: SolutionDeltaValue | null | undefined): string {
  if (!value) return ''
  if (value.valueRef) return String(value.valueRef.id)
  return display(value) ?? ''
}

function current(propertyDefId: string): string {
  const value = entity.value?.properties.find((candidate) => candidate.propertyDefId === propertyDefId)
  if (!value) return t('solutions.deltas.modify.noValue')
  if (value.redacted) return t('solutions.deltas.modify.hidden')
  return display(value) ?? t('solutions.deltas.modify.noValue')
}

onMounted(async () => {
  try {
    entity.value = await fetchSolutionLandscapeEntity(props.solutionId, props.entityId, props.fetchFn)
    const detail = await fetchMetatype(entity.value.metatypeId, props.fetchFn)
    mappings.value = (detail.propertyMappings ?? [])
      .filter((mapping) => mapping.state === undefined || mapping.state === 'active')
      .sort((a, b) => a.sortOrder - b.sortOrder)
    if (props.delta) {
      const theirs = fromDelta(props.delta)
      setOwn(theirs)
      base = { ...theirs }
      baseVersion = props.delta.version
    }
    loaded.value = true
  } catch {
    failure.value = t('solutions.deltas.modify.loadFailed')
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
function editorOf(key: string, fresh: SolutionDelta): string | undefined {
  const change = fresh.changes.find((candidate) => (candidate.field === 'property' ? candidate.propertyDefId === key : candidate.field === key))
  if (change) return change.lastEditedBy?.name
  return fresh.version === baseVersion + 1 ? fresh.lastEditedBy.name : undefined
}

/** The value of a field in the delta read now, for the notice. */
function shownIn(key: string, fresh: SolutionDelta): string | undefined {
  const change = fresh.changes.find((candidate) => (candidate.field === 'property' ? candidate.propertyDefId === key : candidate.field === key))
  return change ? (display(change.after) ?? '') : undefined
}

/** The delta was removed: the input stays, and the next save captures it again. */
function forgetDelta() {
  editing.value = undefined
  base = {}
  baseVersion = 0
  notices.value = {}
  removedNotice.value = true
}

/** Merges a delta read now with what the person typed; the own value wins, a conflict is reported. Synchronous, so no input is lost. */
function applyFresh(fresh: SolutionDelta): void {
  const before = ownValues()
  const merged = mergeDelta(base, before, fromDelta(fresh))
  setOwn(merged.values)
  const fingerprints = (fields: Values) => new Map(Object.entries(fields).map(([key, value]) => [key, value ?? '']))
  const taken = [...changedKeys(fingerprints(before), fingerprints(merged.values)), ...Object.keys(before).filter((key) => !(key in merged.values))]
  highlight.mark(taken)
  const next: Record<string, Notice> = {}
  for (const conflict of merged.conflicts) {
    next[conflict.key] = { ...conflict, by: editorOf(conflict.key, fresh), shown: shownIn(conflict.key, fresh) }
  }
  // a notice stays until the person decides, as long as the values still differ
  for (const [key, notice] of Object.entries(notices.value)) {
    if (!(key in next) && merged.values[key] !== merged.base[key]) next[key] = notice
  }
  notices.value = next
  if (merged.conflicts.length > 0) {
    announcement.value = t('solutions.deltas.modify.concurrent.announce', { count: merged.conflicts.length }, merged.conflicts.length)
  } else if (taken.length > 0) {
    announcement.value = t('live.updatedFields', { count: taken.length }, taken.length)
  }
  removedNotice.value = false
  base = merged.base
  baseVersion = fresh.version
  editing.value = fresh
}

/**
 * Reads the delta again; `merged` after a newer state was applied, `gone` for a removed delta, `stale` for a read that lost
 * the race, `other` for a delta that is no modification (someone retires the entity).
 */
async function readFresh(fetchFn: typeof fetch | undefined, id = editing.value?.id): Promise<'merged' | 'gone' | 'stale' | 'failed' | 'other'> {
  if (!id) return 'stale'
  const seq = ++readSeq
  const outcome = await fetchSolutionDelta(props.solutionId, id, fetchFn)
  // the dialog was closed meanwhile, or a later read started: its answer counts
  if (unmounted || seq !== readSeq) return 'stale'
  if (!outcome.ok) {
    if (outcome.rejection.status === 404) {
      forgetDelta()
      return 'gone'
    }
    return 'failed'
  }
  if (outcome.value.deltaType !== 'modified') return 'other'
  // an older read arriving later must not undo a newer one
  if (outcome.value.id === editing.value?.id && outcome.value.version < baseVersion) return 'stale'
  applyFresh(outcome.value)
  return 'merged'
}

useLiveView({
  concerns: (event) => event.type === 'changes' && editing.value !== undefined && (event.all || event.solutions.includes(props.solutionId)),
  async reload() {
    const result = await readFresh(backgroundFetch(props.fetchFn))
    if (result === 'failed') throw new RetryLater(30_000)
    return 1
  },
  // the first load and a running save finish first; one read follows
  busy: () => saving.value || !loaded.value,
})
onBeforeUnmount(() => {
  unmounted = true
})

function takeOver(key: string) {
  const notice = notices.value[key]
  if (!notice) return
  const fields = ownValues()
  if (notice.theirs === undefined) delete fields[key]
  else fields[key] = notice.theirs
  setOwn(fields)
  dismiss(key)
}

/** Closes the notice; the button that had the focus goes with it, so the field gets it. */
function dismiss(key: string) {
  const { [key]: _gone, ...rest } = notices.value
  notices.value = rest
  void nextTick(() => form.value?.querySelector<HTMLElement>(`[data-field="${key}"] :is(input, textarea, button, [tabindex="0"])`)?.focus())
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

function showRejection(rejection: Rejection, sent: { propertyDefId: string }[]) {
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

/** Attempts of one save in a row before the notice for a changed delta shows (design D6). */
const SAVE_ATTEMPTS = 3

async function save() {
  failure.value = undefined
  stale.value = false
  fieldErrors.value = {}
  if (!canSave.value) return
  saving.value = true
  // what the person has seen when saving: only these may be overwritten without asking
  const seen = new Map(Object.entries(notices.value).map(([key, notice]) => [key, notice.theirs]))
  const unseenConflict = () => Object.entries(notices.value).some(([key, notice]) => !seen.has(key) || seen.get(key) !== notice.theirs)
  try {
    for (let attempt = 0; attempt < SAVE_ATTEMPTS; attempt++) {
      const properties = written()
      const changes = {
        ...(name.value !== undefined && name.value !== entity.value?.name ? { name: name.value } : {}),
        ...(description.value !== undefined && description.value !== entity.value?.description ? { description: description.value } : {}),
        properties,
      }
      const target = editing.value
      const outcome = target
        ? await updateSolutionDelta(props.solutionId, target.id, changes, target.version, props.fetchFn)
        : await createSolutionDelta(props.solutionId, { deltaType: 'modified', entityId: props.entityId, ...changes }, props.fetchFn)
      if (unmounted) return
      if (outcome.ok) {
        emit('saved', outcome.value)
        return
      }
      const rejection = outcome.rejection
      if (rejection.status === 412 && target) {
        // changed meanwhile: read, merge (the own value wins) and send again
        const result = await readFresh(props.fetchFn)
        if (result === 'failed') {
          failure.value = t('solutions.deltas.modify.loadFailed')
          return
        }
        // removed, or changed in a field the person changed too: the person decides with the next save
        if (result === 'gone' || unseenConflict()) return
        continue
      }
      if (rejection.status === 404 && target) {
        // removed meanwhile (or the solution is gone): the notice shows, the next save captures the changes again
        forgetDelta()
        return
      }
      if (rejection.status === 422 && !target && rejection.errors?.some((error) => error.code === 'DELTA_EXISTS')) {
        // someone captured a delta for this entity meanwhile: edit that one; without its ID the capture ran at the same moment
        if (!rejection.deltaId) continue
        const result = await readFresh(props.fetchFn, rejection.deltaId)
        if (result === 'failed') {
          failure.value = t('solutions.deltas.modify.loadFailed')
          return
        }
        if (result === 'other') {
          showRejection(rejection, properties)
          return
        }
        if (unseenConflict()) return
        continue
      }
      showRejection(rejection, properties)
      return
    }
    // still changed by others after the retries
    stale.value = true
  } catch {
    failure.value = t('common.backendUnreachable')
  } finally {
    saving.value = false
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
          <DeltaFieldStatus field="name" :label="fieldLabel('name')" :editors="editors('name')" :notice="notices['name']" @take-over="takeOver('name')" @keep="dismiss('name')" />
        </UFormField>
      </div>
      <div role="group" data-field="description" :aria-label="fieldLabel('description')" :aria-describedby="notices['description'] ? 'modify-notice-description' : undefined" :class="{ 'oea-live-changed': highlight.isMarked('description') }" @focusin="presence.focus('description')" @focusout="presence.focus(null)">
        <UFormField :label="t('solutions.deltas.description')" :error="fieldErrors.description" data-testid="modify-field-description">
          <p class="text-sm text-muted" data-testid="modify-current">
            {{ t('solutions.deltas.modify.current', { value: entity.description || t('solutions.deltas.modify.noValue') }) }}
          </p>
          <SpellTextarea v-model="description" data-testid="modify-description" class="w-full" :rows="2" :maxlength="DESCRIPTION_MAX" autoresize :fetch-fn="fetchFn" />
          <DeltaFieldStatus field="description" :label="fieldLabel('description')" :editors="editors('description')" :notice="notices['description']" @take-over="takeOver('description')" @keep="dismiss('description')" />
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
          <DeltaFieldStatus :field="mapping.propertyDefinition.id" :label="fieldLabel(mapping.propertyDefinition.id)" :editors="editors(mapping.propertyDefinition.id)" :notice="notices[mapping.propertyDefinition.id]" @take-over="takeOver(mapping.propertyDefinition.id)" @keep="dismiss(mapping.propertyDefinition.id)" />
        </UFormField>
      </div>
    </fieldset>

    <StaleVersionNotice v-if="stale" @reload="emit('reload')" />
    <UAlert v-if="failure" data-testid="modify-failure" color="error" variant="subtle" :description="failure" />

    <div class="flex justify-end gap-2">
      <UButton color="neutral" variant="ghost" :label="t('common.cancel')" @click="emit('cancel')" />
      <UButton type="submit" data-testid="modify-save" :disabled="!canSave" :loading="saving" :label="t('solutions.deltas.modify.save')" />
    </div>
  </form>
</template>
