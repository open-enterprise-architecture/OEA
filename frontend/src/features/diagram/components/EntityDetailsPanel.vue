<script setup lang="ts">
import { computed, provide, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import {
  fetchDiagramEntityDetails,
  searchDiagramReferenceTargets,
  type DiagramEntityDetails,
} from '../api/diagramView'
import { fetchMetatype, type PropertyMapping } from '../../metamodel/api/metamodel'
import { CANVAS_LIMITS } from '../api/diagramView'
import type { components } from '../../../shared/api/generated/schema'
import { enumLabel } from '../../../i18n/labels'
import { jumpState } from '../../../shared/state/jump'
import { useFieldRequest } from '../../../shared/state/useFieldRequest'
import EntityName, { SELECT_ON_CLICK } from '../../../shared/components/EntityName.vue'
import ImportedBadge from '../../../shared/components/ImportedBadge.vue'
import SpellTextarea from '../../documentation/components/SpellTextarea.vue'
import MissingConnections from '../../entity/components/MissingConnections.vue'
import { ruleLabel, type MandatoryConnection } from '../../entity/state/mandatoryConnections'
import PropertyInput, { type ReferenceChoice } from '../../entity/components/PropertyInput.vue'
import PropertyValueText from '../../../shared/components/PropertyValueText.vue'
import type { AssignmentField, ShownAssignment } from '../state/assignments'
import { AFFECTED_ATTRIBUTES_ID, MAX_TAG_LENGTH, MAX_TAGS, type TagRefusal } from '../state/dataObjects'
import type { EntityEdit, FieldChange } from '../state/canvasModel'
import type { DetailsSubject } from '../state/edgeModel'

// The details panel of the canvas (SCR-021, US-074 step 6; design D3 of
// us-074-diagram-entity-details): name, description, metatype, version and the values of the
// selected shape's entity in the form of its metatype, with the inputs of the dialogs of SCR-061
// (PropertyInput). Holders of `entity:write` change what the server marks as writable; the changes
// go to the canvas, which keeps them with the unsaved changes of the diagram. A reader sees the
// values read-only; a value the reader may not read shows as "Restricted".
type PropertyValue = components['schemas']['PropertyValue']

const props = withDefaults(defineProps<{
  diagramId: string
  /** the shape or the edge whose entity or connection is shown */
  shape: DetailsSubject
  editable: boolean
  /** the changes made to a saved entity */
  edit?: EntityEdit
  /** the messages of a rejected save, keyed `<entity ID or new entity key>|<field>` */
  errors?: Map<string, string>
  /** raised by the canvas to read the entity again (after a version conflict) */
  reloadToken?: number
  /** the assignments of the shape that the panel lists: "Required role" and "Responsible person" (us-075-lane-assignments D6) */
  assignmentFields?: AssignmentField[]
  fetchFn?: typeof fetch
  /** `false` in the properties panel of the main window, which has no close button (US-170, design D7) */
  closable?: boolean
}>(), { closable: true })
const emit = defineEmits<{
  change: [change: FieldChange, version: number]
  close: []
  loaded: [details: DiagramEntityDetails | undefined]
  assign: [part: AssignmentField['part']]
  unassign: [assignment: ShownAssignment]
  /** the required values still missing and the fields that hold an input, of the entity of the panel (pending inputs, design D11 of us-162-diagram-co-editing) */
  completeness: [owner: string, missing: string[], fields: string[]]
}>()
const { t } = useI18n()
// a click on a name here keeps the content of the panel; a double click or Enter opens the history (US-170, design D4)
provide(SELECT_ON_CLICK, false)

const details = ref<DiagramEntityDetails>()
const mappings = ref<PropertyMapping[]>([])
/** the mandatory connections of the type (US-069, design D6 of us-069-capture-entity-in-catalog) */
const rules = ref<MandatoryConnection[]>([])
const state = ref<'loading' | 'ready' | 'failed' | 'gone'>('loading')
let generation = 0

/** A saved entity is read from the server; a new one has only its metatype and what was entered. */
const saved = computed(() => props.shape.entityId !== undefined)

// the request of the log to put the cursor in a field (US-172, design D8 of us-172-message-log)
const aside = ref<HTMLElement>()
useFieldRequest({
  root: () => aside.value,
  matches: (request) => request.deltaId === undefined && request.solutionId === undefined && request.entityId === props.shape.entityId,
  state: () => state.value,
  deleted: () => false,
  readOnlyReason: () => (props.editable ? undefined : t('diagrams.details.readOnly')),
  tick: () => mappings.value.length,
})
const owner = computed(() => String(props.shape.entityId ?? props.shape.newEntity?.key))
const canEdit = computed(() => props.editable)
/** The name and the description of an imported entity are locked, as the server marks it (design D7 of us-108-sbb-governance-protection). */
const nameEditable = computed(() => canEdit.value && (!saved.value || details.value?.nameWritable !== false))

async function load() {
  const current = ++generation
  state.value = 'loading'
  try {
    const metatype = await fetchMetatype(props.shape.metatypeId, props.fetchFn)
    const read = saved.value ? await fetchDiagramEntityDetails(props.diagramId, props.shape.entityId!, props.fetchFn) : undefined
    if (current !== generation) return
    mappings.value = (metatype.propertyMappings ?? [])
      .filter((mapping) => mapping.state === undefined || mapping.state === 'active')
      .sort((a, b) => a.sortOrder - b.sortOrder)
    rules.value = metatype.mandatoryConnections ?? []
    details.value = read
    state.value = saved.value && !read ? 'gone' : 'ready'
    emit('loaded', read)
  } catch {
    if (current === generation) state.value = 'failed'
  }
}

watch(() => [owner.value, props.reloadToken], load, { immediate: true })

function definitionLabel(mapping: PropertyMapping): string {
  return mapping.propertyDefinition.label ?? mapping.propertyDefinition.name
}

function stored(defId: string): PropertyValue | undefined {
  return details.value?.properties.find((value) => value.propertyDefId === defId)
}

/** The text a value has as an input holds it: a reference as its entity ID. */
function asInput(value: PropertyValue | undefined): string {
  if (!value || value.redacted) return ''
  if (value.valueRef) return String(value.valueRef.id)
  const shown = value.valueText ?? value.valueEnum ?? value.valueDate ?? value.valueInt ?? value.valueBool
  return shown === undefined || shown === null ? '' : String(shown)
}

/** The value as shown to a reader: the name of a reference, else the text. */
function display(value: PropertyValue | undefined): string {
  if (!value) return ''
  if (value.valueRef) return value.valueRef.name ?? String(value.valueRef.id)
  // an enumeration value shows in the language of the person; the input keeps the stored one (US-172, design D9)
  if (value.valueEnum !== undefined && value.valueEnum !== null && (value.valueText === undefined || value.valueText === null)) return enumLabel(value.propertyDefId, value.valueEnum)
  return asInput(value)
}

function fieldOf(defId: string) {
  return details.value?.fields.find((field) => field.propertyDefId === defId)
}

function restricted(mapping: PropertyMapping): boolean {
  const defId = mapping.propertyDefinition.id
  return saved.value ? fieldOf(defId)?.readable === false || stored(defId)?.redacted === true : false
}

/** Where the server marks the property as writable; a new entity has no such mark, so everything but a connection-scoped property. */
function writable(mapping: PropertyMapping): boolean {
  if (!canEdit.value) return false
  if (saved.value) return fieldOf(mapping.propertyDefinition.id)?.writable === true
  return mapping.propertyDefinition.visibility?.visibilityMode !== 'connection-scoped'
}

function entered(defId: string): string | undefined {
  return saved.value ? props.edit?.properties[defId] : props.shape.newEntity?.properties?.[defId]
}

/** The value of the input: what was entered, else the value read. */
function valueOf(defId: string): string {
  return entered(defId) ?? (saved.value ? asInput(stored(defId)) : '')
}

function setValue(defId: string, text: string | undefined) {
  const value = text ?? ''
  const baseline = saved.value ? asInput(stored(defId)) : ''
  emit('change', { field: 'property', propertyDefId: defId, value: value === baseline ? undefined : value }, details.value?.version ?? 0)
}

const name = computed(() => (saved.value ? (props.edit?.name ?? details.value?.name ?? props.shape.name) : props.shape.name))
const description = computed(() => (saved.value ? (props.edit?.description ?? details.value?.description ?? '') : (props.shape.newEntity?.description ?? '')))

function setName(text: string | undefined) {
  const value = text ?? ''
  emit('change', { field: 'name', value: value === details.value?.name ? undefined : value }, details.value?.version ?? 0)
}

function setDescription(text: string | undefined) {
  const value = text ?? ''
  emit('change', { field: 'description', value: value === (saved.value ? (details.value?.description ?? '') : '') ? undefined : value }, details.value?.version ?? 0)
}

/** Whether a mandatory property has no value now: what was entered, else what the entity has. */
function missing(mapping: PropertyMapping): boolean {
  if (mapping.necessity !== 'mandatory') return false
  const defId = mapping.propertyDefinition.id
  const text = entered(defId)
  if (text !== undefined) return text === ''
  return saved.value ? (details.value?.missingMandatory ?? []).includes(mapping.propertyDefinition.name) : true
}

/**
 * The rules a saved entity does not fulfil. Like a mandatory value they hold its inputs back; a new entity is created without them,
 * because a connection needs the entity first.
 */
const missingRules = computed(() => rules.value.filter((rule) => (details.value?.missingConnections ?? []).includes(rule.id)))

/** Reads the entity again without a loading state, so that the inputs and the focus stay: after a connection was added. */
async function readAgain() {
  const current = generation
  const read = await fetchDiagramEntityDetails(props.diagramId, props.shape.entityId!, props.fetchFn).catch(() => undefined)
  if (!read || current !== generation) return
  details.value = read
  emit('loaded', read)
}

// the connection was drawn on the canvas, or someone else added or removed it
watch(
  () => props.shape.missingMandatory?.join('|'),
  (now) => {
    if (saved.value && state.value === 'ready' && now !== undefined && now !== details.value?.missingMandatory.join('|')) void readAgain()
  },
)

const missingNames = computed(() => [...mappings.value.filter(missing).map(definitionLabel), ...missingRules.value.map(ruleLabel)])

/** The fields that hold an input, by name: what the person entered and the diagram has not stored yet. */
const enteredFields = computed(() => {
  const fields: string[] = []
  if (saved.value ? props.edit?.name !== undefined : props.shape.name.trim() !== '') fields.push(t('diagrams.details.name'))
  if (saved.value ? props.edit?.description !== undefined : (props.shape.newEntity?.description ?? '') !== '') fields.push(t('diagrams.details.description'))
  for (const mapping of mappings.value) {
    const text = entered(mapping.propertyDefinition.id)
    if (text !== undefined && text !== '') fields.push(definitionLabel(mapping))
  }
  return fields
})
/** Nothing is stored while a mandatory value is missing: the inputs stay on the page until the last one is filled (design D11). */
const pending = computed(() => missingNames.value.length > 0 && enteredFields.value.length > 0)
watch(
  [missingNames, enteredFields, owner, state],
  () => emit('completeness', owner.value, !saved.value && state.value === 'loading' ? [t('diagrams.collab.pendingLoading')] : missingNames.value, enteredFields.value),
  { immediate: true },
)

function error(field: string): string | undefined {
  return props.errors?.get(`${owner.value}|${field}`)
}

function searchFor(mapping: PropertyMapping): (term: string) => Promise<ReferenceChoice[]> {
  return async (term) => {
    const outcome = await searchDiagramReferenceTargets(props.diagramId, mapping.propertyDefinition.id, term, props.fetchFn)
    return outcome.ok ? outcome.value.items.map((entry) => ({ label: entry.name, value: String(entry.id) })) : []
  }
}

/** why the last tag entered was refused (design D5 of us-083-bpmn-data-objects); cleared by the next accepted change */
const tagRefusal = ref<TagRefusal>()

const metatypeName = computed(() => details.value?.metatype.name ?? '')
</script>

<template>
  <aside
    ref="aside"
    tabindex="-1"
    class="flex w-full flex-col gap-3 outline-none rounded-md border border-accented bg-default p-3 text-sm @3xl:w-80 @3xl:shrink-0"
    role="complementary"
    :aria-label="t('diagrams.details.label')"
    data-testid="entity-details"
    @keydown.esc.stop="emit('close')"
  >
    <div class="flex items-start gap-2">
      <div class="min-w-0 flex-1">
        <h2 class="truncate text-base font-semibold text-highlighted" data-testid="details-title">
          <EntityName v-if="saved" :entity-id="shape.entityId" :name="name" :connection="shape.connection" />
          <template v-else>{{ name }}</template>
        </h2>
        <p class="text-xs text-muted" data-testid="details-meta">
          <span v-if="metatypeName">{{ metatypeName }}</span>
          <span v-else-if="shape.newEntity">{{ t('diagrams.details.newEntity') }}</span>
          <span v-if="details"> · {{ t('diagrams.details.version', { version: details.version }) }}</span>
        </p>
        <ImportedBadge v-if="details?.sourcePackage" :source-package="details.sourcePackage" class="mt-1" />
      </div>
      <UButton v-if="closable" color="neutral" variant="ghost" size="xs" icon="i-lucide-x" :aria-label="t('diagrams.details.close')" data-testid="details-close" @click="emit('close')" />
    </div>

    <p role="status" class="sr-only" data-testid="details-jump">{{ jumpState.announcement }}</p>
    <p v-if="state === 'loading'" class="text-muted" data-testid="details-loading">{{ t('diagrams.details.loading') }}</p>
    <UAlert v-else-if="state === 'failed'" color="error" variant="subtle" data-testid="details-failure" :description="t('diagrams.details.loadFailed')" />
    <UAlert v-else-if="state === 'gone'" color="neutral" variant="subtle" data-testid="details-gone" :description="t('diagrams.details.gone')" />

    <template v-else>
      <UAlert v-if="error('')" color="error" variant="subtle" data-testid="details-error" :description="error('')" />
      <p v-if="missingNames.length > 0" class="flex items-center gap-1 text-xs text-warning" data-testid="details-missing">
        <UIcon name="i-lucide-triangle-alert" class="size-4 shrink-0" />
        <span>{{ t('diagrams.details.missing', { properties: missingNames.join(', ') }) }}</span>
      </p>
      <p v-if="pending && canEdit" class="text-xs text-warning" role="status" data-testid="details-pending">{{ t('diagrams.collab.pendingNote') }}</p>
      <p v-if="!canEdit" class="text-xs text-muted" data-testid="details-read-only">{{ t('diagrams.details.readOnly') }}</p>
      <p v-else-if="details?.sourcePackage" class="text-xs text-muted" data-testid="details-imported-hint">{{ t('governance.importedReadOnly') }}</p>

      <MissingConnections v-if="canEdit && saved && missingRules.length > 0" :entity-id="shape.entityId!" :rules="missingRules" :fetch-fn="fetchFn" @added="readAgain" />

      <UFormField v-if="saved" data-field="name" tabindex="-1" :label="t('diagrams.details.name')" :error="error('name')" data-testid="details-field-name">
        <UInput v-if="nameEditable" :model-value="name" class="w-full" :maxlength="CANVAS_LIMITS.entityName" :highlight="!!error('name')" data-testid="details-name" @update:model-value="(value: string | number | undefined) => setName(String(value ?? ''))" />
        <p v-else data-testid="details-name-text">{{ name }}</p>
      </UFormField>
      <UFormField data-field="description" tabindex="-1" :label="t('diagrams.details.description')" :error="error('description')" data-testid="details-field-description">
        <SpellTextarea
          v-if="nameEditable"
          :model-value="description"
          class="w-full"
          :rows="2"
          :maxlength="CANVAS_LIMITS.entityDescription"
          autoresize
          :highlight="!!error('description')"
          :fetch-fn="fetchFn"
          data-testid="details-description"
          @update:model-value="(value: string | undefined) => setDescription(String(value ?? ''))"
        />
        <p v-else data-testid="details-description-text">{{ description || t('diagrams.details.noValue') }}</p>
      </UFormField>

      <UFormField
        v-for="field in assignmentFields ?? []"
        :key="field.part"
        :label="field.label"
        :data-testid="`details-assignments-${field.part}`"
      >
        <ul v-if="field.items.length > 0" class="mb-1 flex flex-wrap gap-1" :aria-label="field.label">
          <li
            v-for="item in field.items"
            :key="`${item.entityId ?? item.newEntityKey}`"
            class="inline-flex items-center gap-1 rounded-full border border-accented bg-elevated px-2 py-0.5 text-xs"
            :data-pending="item.pending ? 'true' : undefined"
            data-testid="details-assignment"
          >
            <span>{{ item.name }}</span>
            <button
              v-if="canEdit && field.removable(item)"
              type="button"
              class="rounded-full leading-none text-muted hover:text-highlighted"
              :aria-label="t('diagrams.assignments.remove', { name: item.name })"
              data-testid="details-assignment-remove"
              @click="emit('unassign', item)"
            >
              ×
            </button>
          </li>
        </ul>
        <p v-else class="text-muted" data-testid="details-assignment-none">{{ t('diagrams.details.noValue') }}</p>
        <p v-if="field.several" class="flex items-center gap-1 text-xs text-warning" role="status" data-testid="details-assignment-warning">
          <UIcon name="i-lucide-triangle-alert" class="size-4 shrink-0" />
          <span>{{ t('diagrams.assignments.severalPersons') }}</span>
        </p>
        <UButton
          v-if="canEdit && field.mayAdd"
          class="mt-1"
          size="xs"
          color="neutral"
          variant="outline"
          icon="i-lucide-plus"
          :label="t('diagrams.assignments.add')"
          :data-testid="`details-assignment-add-${field.part}`"
          @click="emit('assign', field.part)"
        />
      </UFormField>

      <UFormField
        v-for="mapping in mappings"
        :key="mapping.propertyDefinition.id"
        :label="definitionLabel(mapping)"
        :required="mapping.necessity === 'mandatory'"
        :data-field="mapping.propertyDefinition.id"
        tabindex="-1"
        :error="error(mapping.propertyDefinition.id)"
        :help="missing(mapping) && !error(mapping.propertyDefinition.id) ? t('diagrams.details.valueMissing') : undefined"
        :data-testid="`details-field-${mapping.propertyDefinition.name}`"
      >
        <PropertyInput
          v-if="writable(mapping)"
          :model-value="valueOf(mapping.propertyDefinition.id)"
          :mapping="mapping"
          :search-references="searchFor(mapping)"
          :selected-label="display(stored(mapping.propertyDefinition.id))"
          :tags="mapping.propertyDefinition.id === AFFECTED_ATTRIBUTES_ID"
          :fetch-fn="fetchFn"
          @tag-refused="(reason: TagRefusal | undefined) => (tagRefusal = reason)"
          :invalid="!!error(mapping.propertyDefinition.id)"
          @update:model-value="(value: string | undefined) => setValue(mapping.propertyDefinition.id, value)"
        />
        <p v-else-if="restricted(mapping)" class="text-muted" data-testid="details-restricted"><PropertyValueText restricted /></p>
        <p v-else :data-testid="`details-value-${mapping.propertyDefinition.name}`">
          <PropertyValueText :value="stored(mapping.propertyDefinition.id)" />
          <span v-if="canEdit && mapping.necessity === 'mandatory' && missing(mapping)" class="text-xs text-muted"> ({{ t('diagrams.details.notChangeable') }})</span>
        </p>
        <p v-if="mapping.propertyDefinition.id === AFFECTED_ATTRIBUTES_ID && tagRefusal && writable(mapping)" class="mt-1 text-xs text-warning" role="status" data-testid="details-tag-refused">
          {{ t(`diagrams.dataObjects.tagRefused.${tagRefusal}`, { max: MAX_TAGS, length: MAX_TAG_LENGTH }) }}
        </p>
      </UFormField>
    </template>
  </aside>
</template>
