<script setup lang="ts">
import { computed, nextTick, provide, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRouter } from 'vue-router'
import { searchEntities } from '../../../shared/api/entityDetails'
import EntityName, { SELECT_ON_CLICK } from '../../../shared/components/EntityName.vue'
import ImportedBadge from '../../../shared/components/ImportedBadge.vue'
import PropertyValueText from '../../../shared/components/PropertyValueText.vue'
import FieldNotice from '../../../shared/editing/FieldNotice.vue'
import LiveStatus from '../../../shared/live/LiveStatus.vue'
import { useEntityDetails } from '../../../shared/state/entityDetails'
import { jumpState } from '../../../shared/state/jump'
import { historyTarget, type EntitySelection } from '../../../shared/state/selection'
import { useFieldRequest } from '../../../shared/state/useFieldRequest'
import SpellTextarea from '../../documentation/components/SpellTextarea.vue'
import type { PropertyMapping } from '../../metamodel/api/metamodel'
import { fetchSolutionLandscape } from '../../solution/api/solutions'
import { ENTITY_PATCH_LIMITS } from '../../../shared/api/entityDetails'
import { readableField, shownOf, inputOf } from '../state/panelFields'
import { useEntityPanel } from '../state/entityPanel'
import MissingConnections from './MissingConnections.vue'
import PropertyInput, { type ReferenceChoice } from './PropertyInput.vue'

// The properties of the selected entity (US-170 AC2, design D5 of us-170-main-window) and their change (US-174, design D1, D2 and D4 to D7
// of us-174-edit-in-properties-panel): name, metatype, version, lifecycle in a solution, description, values, the missing mandatory values,
// and "Restricted" for a value the reader may not read. It reads like the details modal (`getEntityDetails`, `getSolutionEntityDetails`),
// so visibility and audit are the same. Where the server marks a field as writable (`nameWritable`, `fields`), an input shows at once; there
// is no edit mode. "Save" stores all changed fields as one version, in a solution as a change of the solution. A collapsed or closed panel
// (`visible` false) reads nothing, and expanding it reads the selection and merges it with the inputs. Showing an entity here is not having
// it open: the panel joins no presence.
const props = defineProps<{ subject: EntitySelection; visible: boolean; fetchFn?: typeof fetch }>()
const { t } = useI18n()
const router = useRouter()
const { open: showDetails } = useEntityDetails()
// a click on a name in the panel keeps its content; a double click or Enter opens the history
provide(SELECT_ON_CLICK, false)

const root = ref<HTMLElement>()
const form = ref<HTMLElement>()
const panel = useEntityPanel({
  subject: () => props.subject,
  visible: () => props.visible,
  fetchFn: () => props.fetchFn,
  form,
})
const { details, state, own, messages, notices, saving, dirty, canEdit, highlight } = panel

watch(
  [panel.key, () => props.visible],
  ([, visible]) => {
    if (!visible) return
    if (panel.loadedKey() !== panel.key.value) void panel.load()
  },
  { immediate: true },
)
// a selection made while the panel was hidden is not read; its old content must not show on expanding
watch(panel.key, () => {
  if (!props.visible) {
    details.value = undefined
    state.value = 'idle'
  }
})

const solution = panel.solution
const proposed = panel.proposed
const heading = computed(() => (solution.value ? t('mainWindow.properties.stateIn', { name: solution.value.name }) : t('mainWindow.properties.currentState')))
const lifecycleLabel = computed(() => (details.value?.lifecycle ? t(`entityDetails.lifecycle.${details.value.lifecycle}`) : ''))
const canOpenHistory = computed(() => historyTarget(props.subject, '/') !== undefined)

function openHistory() {
  const target = historyTarget(props.subject, router.currentRoute.value.fullPath)
  if (target) void router.push(target)
}

function details_() {
  showDetails(
    { entityId: props.subject.entityId, deltaId: props.subject.deltaId, name: props.subject.name, connection: props.subject.connection },
    { ...(solution.value ? { solution: solution.value } : {}) },
  )
}

// ---- the form ----

// the request of the log to put the cursor in a field (US-172, design D8 of us-172-message-log)
useFieldRequest({
  root: () => root.value,
  matches: (request) =>
    request.deltaId !== undefined
      ? props.subject.deltaId === request.deltaId
      : props.subject.entityId === request.entityId && props.subject.deltaId === undefined && (request.solutionId ?? undefined) === (props.subject.solution?.id ?? undefined),
  state: () => (state.value === 'ready' ? 'ready' : state.value === 'idle' ? 'loading' : state.value),
  deleted: () => details.value?.deleted === true,
  readOnlyReason: () => readOnlyReason.value,
  tick: () => panel.mappings.value.length,
})

/** The inputs show where the server marks something as writable, and while inputs exist that cannot be saved any more. */
const editing = computed(() => panel.mappings.value.length > 0 || (details.value?.nameWritable === true && (canEdit.value || dirty.value)))
const nothingToSave = computed(() => !dirty.value)

/** The values without a place in the form: all of them without a form, else those the metatype read does not list (or when it failed). */
const textValues = computed(() => {
  const inForm = new Set(editing.value ? panel.mappings.value.map((mapping) => mapping.propertyDefinition.id) : [])
  return (details.value?.properties ?? []).filter((value) => !inForm.has(value.propertyDefId))
})

function label(mapping: PropertyMapping): string {
  return mapping.propertyDefinition.label ?? mapping.propertyDefinition.name
}

function stored(defId: string) {
  return details.value?.properties.find((value) => value.propertyDefId === defId)
}

function restricted(mapping: PropertyMapping): boolean {
  const defId = mapping.propertyDefinition.id
  return !readableField(details.value, defId) || stored(defId)?.redacted === true
}

/** Whether the property has an input: writable now, or changed by the person while it was (then it stays until discarded). */
function hasInput(mapping: PropertyMapping): boolean {
  const defId = mapping.propertyDefinition.id
  return !restricted(mapping) && (panel.writable(defId) || panel.lostWritable.value.has(defId))
}

function valueOf(defId: string): string {
  return own.value[defId] ?? inputOf(stored(defId))
}

/** The name of a stored reference; undefined while the input holds another one, whose name the search knows. */
function storedLabel(defId: string): string | undefined {
  return valueOf(defId) === inputOf(stored(defId)) ? shownOf(stored(defId)) : undefined
}

function searchFor(mapping: PropertyMapping): (term: string) => Promise<ReferenceChoice[]> {
  return async (term) => {
    const refMetatype = mapping.propertyDefinition.refMetatype?.id
    if (!refMetatype) return []
    if (solution.value) {
      const outcome = await fetchSolutionLandscape(solution.value.id, { q: term, metatypeId: refMetatype, pageSize: 50 }, props.fetchFn)
      return outcome.ok ? outcome.value.items.map((entry) => ({ label: entry.name, value: String(entry.id) })) : []
    }
    const outcome = await searchEntities(term, { metatypeId: refMetatype, pageSize: 50 }, props.fetchFn)
    return outcome.ok ? outcome.value.items.map((entry) => ({ label: entry.name, value: String(entry.id) })) : []
  }
}

function notice(field: string) {
  return notices.value[field]
}

function fieldLabel(field: string): string {
  if (field === 'name') return t('mainWindow.properties.edit.name')
  if (field === 'description') return t('mainWindow.properties.edit.description')
  const mapping = panel.mappings.value.find((candidate) => candidate.propertyDefinition.id === field)
  return mapping ? label(mapping) : field
}

/** Why nothing can be changed, where the reason is not the permission. */
const readOnlyReason = computed(() => {
  const value = details.value
  if (!value || !solution.value) return undefined
  if (value.solution?.completed) return t('mainWindow.properties.edit.solutionCompleted')
  if (value.connection) return t('mainWindow.properties.edit.connectionInSolution')
  if (value.lifecycle === 'retiring') return t('mainWindow.properties.edit.retiring')
  if (proposed.value && !value.ownDelta) return t('mainWindow.properties.edit.otherProposal')
  return undefined
})

const saveLabel = computed(() => (solution.value ? t('mainWindow.properties.edit.saveInSolution') : t('mainWindow.properties.edit.save')))

/** The buttons go with the last input: the focus stays in the panel, so that the keyboard does not start at the page again. */
async function keepFocus() {
  await nextTick()
  if (!document.activeElement || document.activeElement === document.body) root.value?.focus()
}

async function onSubmit() {
  if (await panel.save()) await keepFocus()
}

/** The connection exists: the panel reads the entity again and keeps its inputs. */
async function connectionAdded() {
  await panel.refresh()
  await keepFocus()
}

async function onDiscard() {
  panel.discard()
  await keepFocus()
}
</script>

<template>
  <section ref="root" tabindex="-1" class="flex min-h-full flex-col gap-3 text-sm outline-none" data-testid="entity-properties" :aria-label="heading" :aria-busy="state === 'loading'">
    <div class="flex flex-col gap-1">
      <p class="text-xs font-medium text-muted" data-testid="properties-heading">{{ heading }}</p>
      <h3 class="break-words text-base font-semibold text-highlighted" :data-field="editing ? undefined : 'name'" :tabindex="editing ? undefined : -1" data-testid="properties-name">
        <EntityName :entity-id="subject.entityId" :delta-id="subject.deltaId" :name="details?.name ?? subject.name" :connection="subject.connection" :solution="solution" :lineage="false" />
      </h3>
    </div>
    <div class="flex flex-wrap gap-2">
      <UButton v-if="canOpenHistory" data-testid="properties-history" size="xs" color="neutral" variant="outline" icon="i-lucide-history" :label="t('entityDetails.tabs.history')" @click="openHistory" />
      <UButton data-testid="properties-details" size="xs" color="neutral" variant="outline" icon="i-lucide-info" :label="t('entityDetails.show')" @click="details_" />
    </div>

    <LiveStatus :announcement="highlight.announcement.value" />
    <p role="status" class="sr-only" data-testid="properties-announcement">{{ panel.saved.value ? t(panel.keptOffline.value ? 'solutions.offline.notTransferred' : 'mainWindow.properties.edit.saved') : panel.announcement.value }}</p>
    <p role="status" class="sr-only" data-testid="properties-jump">{{ jumpState.announcement }}</p>
    <p v-if="state === 'loading'" class="text-muted" data-testid="properties-loading">{{ t('entityDetails.loading') }}</p>
    <UAlert v-else-if="state === 'failed'" color="error" variant="subtle" data-testid="properties-failed" :description="t('entityDetails.failed')" />
    <UAlert v-else-if="state === 'gone'" color="neutral" variant="subtle" data-testid="properties-gone" :description="t('entityDetails.gone')" />

    <template v-else-if="details">
      <UAlert v-if="details.deleted" color="warning" variant="subtle" icon="i-lucide-trash-2" data-testid="properties-deleted" :title="t('entityDetails.deleted', { time: details.deletedAt ? new Date(details.deletedAt).toLocaleString() : '' })" />
      <UAlert v-if="panel.goneMeanwhile.value" color="warning" variant="subtle" data-testid="properties-gone-meanwhile" :description="t('mainWindow.properties.edit.goneMeanwhile')" />
      <UAlert v-if="panel.completedMeanwhile.value" color="warning" variant="subtle" data-testid="properties-completed-meanwhile" :description="t('mainWindow.properties.edit.completedMeanwhile')" />
      <p v-if="readOnlyReason" class="text-muted" data-testid="properties-read-only-reason">{{ readOnlyReason }}</p>
      <div class="flex flex-wrap items-center gap-2">
        <UBadge v-if="lifecycleLabel && details.lifecycle !== 'active'" color="neutral" variant="outline" data-testid="properties-lifecycle" :label="lifecycleLabel" />
        <ImportedBadge :source-package="details.sourcePackage" />
        <UBadge v-if="panel.keptOffline.value" color="warning" variant="subtle" icon="i-lucide-cloud-off" data-testid="properties-not-transferred" :label="t('solutions.offline.notTransferred')" />
      </div>
      <p v-if="details.missingMandatory.length > 0" class="flex items-center gap-1 text-warning" data-testid="properties-incomplete">
        <UIcon name="i-lucide-triangle-alert" class="size-4 shrink-0" />
        {{ t('entityDetails.incomplete', { properties: details.missingMandatory.join(', ') }) }}
      </p>
      <p v-if="proposed" class="text-muted" data-testid="properties-proposed">{{ t('entityDetails.proposed', { name: details.changedBy?.name ?? solution?.name ?? '' }) }}</p>
      <p v-if="details.sourcePackage && canEdit" class="text-xs text-muted" data-testid="properties-imported-hint">{{ t('mainWindow.properties.edit.importedHint') }}</p>
      <dl class="grid grid-cols-[max-content_1fr] gap-x-4 gap-y-2">
        <dt class="text-muted">{{ t('entityDetails.metatype') }}</dt>
        <dd data-testid="properties-metatype">{{ details.metatype.name }}</dd>
        <dt class="text-muted">{{ t('entityDetails.version') }}</dt>
        <dd data-testid="properties-version" :class="{ 'oea-live-changed': highlight.isMarked('version') }">{{ details.version }}</dd>
        <template v-if="details.source && details.target">
          <dt class="text-muted">{{ t('entityDetails.source') }}</dt>
          <dd><EntityName :entity-id="details.source.id" :name="details.source.name" :solution="solution" :lineage="false" /></dd>
          <dt class="text-muted">{{ t('entityDetails.target') }}</dt>
          <dd><EntityName :entity-id="details.target.id" :name="details.target.name" :solution="solution" :lineage="false" /></dd>
        </template>
        <template v-if="!editing">
          <dt class="text-muted">{{ t('entityDetails.descriptionLabel') }}</dt>
          <dd data-field="description" tabindex="-1" data-testid="properties-description" :class="{ 'oea-live-changed': highlight.isMarked('description') }">{{ details.description || t('diagrams.details.noValue') }}</dd>
        </template>
        <template v-for="value in textValues" :key="value.propertyDefId">
          <dt class="text-muted">{{ value.label ?? value.propertyName }}</dt>
          <dd :data-field="value.propertyDefId" tabindex="-1" :data-testid="`properties-value-${value.propertyName}`" :class="{ 'oea-live-changed': highlight.isMarked(`property:${value.propertyName}`) }"><PropertyValueText :value="value" /></dd>
        </template>
      </dl>

      <MissingConnections v-if="details.id !== null && panel.missingRules.value.length > 0" :entity-id="details.id" :rules="panel.missingRules.value" :fetch-fn="fetchFn" @added="connectionAdded" />

      <form v-if="editing" ref="form" class="flex flex-1 flex-col gap-3" novalidate data-testid="properties-form" @submit.prevent="onSubmit">
        <UAlert v-if="messages.general" color="error" variant="subtle" role="alert" data-testid="properties-message" :description="messages.general" />
        <UAlert v-if="panel.staleNotice.value" color="warning" variant="subtle" data-testid="properties-changed-again" :description="t('mainWindow.properties.edit.changedAgain')" />
        <p v-if="panel.nothingLeft.value" class="text-muted" role="status" data-testid="properties-nothing-left">{{ t('mainWindow.properties.edit.nothingLeft') }}</p>

        <fieldset class="flex min-w-0 flex-col gap-3 border-0 p-0" :disabled="!canEdit">
          <div role="group" tabindex="-1" data-field="name" :aria-label="fieldLabel('name')" :aria-describedby="notice('name') ? 'edit-notice-name' : undefined" :class="{ 'oea-live-changed': panel.highlight.isMarked('name') }">
            <UFormField :label="t('mainWindow.properties.edit.name')" :error="messages.fields.name" data-testid="properties-field-name">
              <UInput
                v-if="details.nameWritable || panel.lostWritable.value.has('name')"
                :model-value="own.name ?? details.name"
                class="w-full"
                :maxlength="ENTITY_PATCH_LIMITS.name"
                :highlight="!!messages.fields.name"
                data-testid="properties-name-input"
                @update:model-value="(value: string | number | undefined) => panel.setValue('name', String(value ?? ''))"
              />
              <p v-else data-testid="properties-name-text">{{ details.name }}</p>
              <FieldNotice field="name" :label="fieldLabel('name')" :notice="notice('name')" @take-over="panel.takeOver('name')" @keep="panel.dismiss('name')" />
            </UFormField>
          </div>
          <div role="group" tabindex="-1" data-field="description" :aria-label="fieldLabel('description')" :aria-describedby="notice('description') ? 'edit-notice-description' : undefined" :class="{ 'oea-live-changed': panel.highlight.isMarked('description') }">
            <UFormField :label="t('mainWindow.properties.edit.description')" :error="messages.fields.description" data-testid="properties-field-description">
              <SpellTextarea
                v-if="details.nameWritable || panel.lostWritable.value.has('description')"
                :model-value="own.description ?? details.description"
                class="w-full"
                :rows="2"
                :maxlength="ENTITY_PATCH_LIMITS.description"
                autoresize
                :highlight="!!messages.fields.description"
                :fetch-fn="fetchFn"
                data-testid="properties-description-input"
                @update:model-value="(value: string | undefined) => panel.setValue('description', String(value ?? ''))"
              />
              <p v-else data-testid="properties-description">{{ details.description || t('diagrams.details.noValue') }}</p>
              <FieldNotice field="description" :label="fieldLabel('description')" :notice="notice('description')" @take-over="panel.takeOver('description')" @keep="panel.dismiss('description')" />
            </UFormField>
          </div>
          <div
            v-for="mapping in panel.mappings.value"
            :key="mapping.propertyDefinition.id"
            role="group"
            tabindex="-1"
            :data-field="mapping.propertyDefinition.id"
            :aria-label="label(mapping)"
            :aria-describedby="notice(mapping.propertyDefinition.id) ? `edit-notice-${mapping.propertyDefinition.id}` : undefined"
            :class="{ 'oea-live-changed': panel.highlight.isMarked(mapping.propertyDefinition.id) || highlight.isMarked(`property:${mapping.propertyDefinition.name}`) }"
          >
            <UFormField
              :label="label(mapping)"
              :required="mapping.necessity === 'mandatory'"
              :error="messages.fields[mapping.propertyDefinition.id]"
              :data-testid="`properties-field-${mapping.propertyDefinition.name}`"
            >
              <PropertyInput
                v-if="hasInput(mapping)"
                :model-value="valueOf(mapping.propertyDefinition.id)"
                :mapping="mapping"
                :search-references="searchFor(mapping)"
                :selected-label="storedLabel(mapping.propertyDefinition.id)"
                :disabled="!canEdit || !panel.writable(mapping.propertyDefinition.id)"
                :invalid="!!messages.fields[mapping.propertyDefinition.id]"
                :fetch-fn="fetchFn"
                @update:model-value="(value: string | undefined) => panel.setValue(mapping.propertyDefinition.id, value)"
              />
              <p v-else-if="restricted(mapping)" class="text-muted" :data-testid="`properties-restricted-${mapping.propertyDefinition.name}`"><PropertyValueText restricted /></p>
              <p v-else :data-testid="`properties-value-${mapping.propertyDefinition.name}`"><PropertyValueText :value="stored(mapping.propertyDefinition.id)" /></p>
              <p v-if="panel.lostWritable.value.has(mapping.propertyDefinition.id)" class="mt-1 text-xs text-warning" data-testid="properties-lost-writable">{{ t('mainWindow.properties.edit.noLongerWritable') }}</p>
              <FieldNotice :field="mapping.propertyDefinition.id" :label="label(mapping)" :notice="notice(mapping.propertyDefinition.id)" @take-over="panel.takeOver(mapping.propertyDefinition.id)" @keep="panel.dismiss(mapping.propertyDefinition.id)" />
            </UFormField>
          </div>
        </fieldset>

        <!-- Save and Discard show with the first change and stay at the lower end of the panel -->
        <div v-if="dirty" class="sticky bottom-0 mt-auto flex flex-wrap justify-end gap-2 bg-default py-2" data-testid="properties-buttons">
          <UButton color="neutral" variant="ghost" :disabled="saving" :label="t('mainWindow.properties.edit.discard')" data-testid="properties-discard" @click="onDiscard" />
          <UButton type="submit" :disabled="saving || !canEdit || nothingToSave" :loading="saving" :label="saveLabel" data-testid="properties-save" />
        </div>
      </form>
    </template>
  </section>
</template>
