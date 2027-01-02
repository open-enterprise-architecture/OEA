<script setup lang="ts">
import { computed, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { rateLimitMessage, type Rejection } from '../../../shared/api/problem'
import {
  hasMetamodelFileExtension,
  importMetamodelFile,
  METAMODEL_FILE,
  previewMetamodelFile,
  type MetamodelFileEntry,
  type MetamodelFileEntryKind,
  type MetamodelFileEntryStatus,
  type MetamodelFileImportResult,
  type MetamodelFilePreview,
} from '../api/metamodel'
import { blockedBy, byKey, choosable, choose, keepChoice, preselection, remove } from '../state/fileChoice'
import { reloadMetamodel } from '../state/store'

// The tab "Import" of SCR-030 (design D10 of us-033-metamodel-file-import; US-033, REQ-033): a file of the export (or a metamodel package) is
// chosen and previewed at once, the entries are listed by kind with status and reason, the chosen ones are imported in one transaction.
// Choosing an entry chooses what it needs, removing one removes what needs it, and a status line says which. An import that deletes data
// asks for a confirmation naming the numbers. The lock mode does not block the tab: an import is the way to change a locked metamodel.
const props = defineProps<{ fetchFn?: typeof fetch }>()
const { t, te } = useI18n()

const KINDS: MetamodelFileEntryKind[] = [
  'package',
  'architectureLayer',
  'propertyCategory',
  'propertyDefinition',
  'metatype',
  'viewpoint',
  'documentCollection',
  'packageAddition',
  'mandatoryConnection',
  'packageLabels',
  'organizationModel',
  'lineageModel',
  'continuumModel',
]
const STATUSES: MetamodelFileEntryStatus[] = ['new', 'changed', 'unchanged', 'blocked']
const STATUS_ICONS: Record<MetamodelFileEntryStatus, string> = {
  new: 'i-lucide-circle-plus',
  changed: 'i-lucide-pencil',
  unchanged: 'i-lucide-equal',
  blocked: 'i-lucide-ban',
}
const STATUS_COLORS: Record<MetamodelFileEntryStatus, 'success' | 'warning' | 'neutral' | 'error'> = {
  new: 'success',
  changed: 'warning',
  unchanged: 'neutral',
  blocked: 'error',
}
const ALL = 'all'

const file = ref<File>()
const preview = ref<MetamodelFilePreview>()
const result = ref<MetamodelFileImportResult>()
const chosen = ref<Set<string>>(new Set())
const choiceNote = ref('')
const filter = ref<string>(ALL)
const busy = ref(false)
const message = ref<{ kind: 'error' | 'warning'; text: string } | null>(null)
const rejected = ref<Rejection>()
const confirmOpen = ref(false)
const dragging = ref(false)
const input = ref<HTMLInputElement>()

const entries = computed(() => preview.value?.entries ?? [])
const entryMap = computed(() => byKey(entries.value))
const visible = computed(() => entries.value.filter((entry) => filter.value === ALL || entry.status === filter.value))
const groups = computed(() =>
  KINDS.map((kind) => ({ kind, entries: visible.value.filter((entry) => entry.kind === kind) })).filter((group) => group.entries.length > 0),
)
const filterItems = computed(() => [
  { label: t('metamodel.import.filterAll'), value: ALL },
  ...STATUSES.map((status) => ({ label: t(`metamodel.import.status.${status}`), value: status })),
])

/** What the chosen packages delete, summed. */
const losses = computed(() => {
  const sum = { entitiesWithRemovedValues: 0, viewpointsDeleted: 0, diagramsDeleted: 0, organizationMappingsRemoved: 0, layerAssignmentsCleared: 0 }
  for (const entry of entries.value) {
    if (chosen.value.has(entry.key) && entry.losses) {
      for (const field of Object.keys(sum) as (keyof typeof sum)[]) {
        sum[field] += entry.losses[field]
      }
    }
  }
  return sum
})
const deletes = computed(() => Object.values(losses.value).some((count) => count > 0))

function describe(rejection: Rejection): string {
  const limited = rateLimitMessage(rejection)
  if (limited) return limited
  if (rejection.status === 413) return t('metamodel.import.failures.tooLarge')
  if (rejection.status === 403) return t('metamodel.import.failures.forbidden')
  return t('metamodel.import.failures.failed')
}

/** A rejection: the error table for a file or choice that is invalid (422), a message for the other answers. */
function reject(rejection: Rejection) {
  message.value = null
  rejected.value = undefined
  if (rejection.status === 422 && rejection.problemType === 'invalid-metamodel-file') {
    rejected.value = rejection
  } else {
    message.value = { kind: 'error', text: describe(rejection) }
  }
}

function reset() {
  file.value = undefined
  preview.value = undefined
  result.value = undefined
  chosen.value = new Set()
  choiceNote.value = ''
  filter.value = ALL
  message.value = null
  rejected.value = undefined
  if (input.value) input.value.value = ''
}

async function load(next: File, keep?: ReadonlySet<string>): Promise<boolean> {
  busy.value = true
  rejected.value = undefined
  try {
    const outcome = await previewMetamodelFile(next, props.fetchFn)
    if (!outcome.ok) {
      preview.value = undefined
      reject(outcome.rejection)
      return false
    }
    file.value = next
    result.value = undefined
    preview.value = outcome.value
    chosen.value = keep ? keepChoice(byKey(outcome.value.entries), keep) : preselection(outcome.value.entries)
    choiceNote.value = ''
    return true
  } catch {
    message.value = { kind: 'error', text: t('common.backendUnreachable') }
    return false
  } finally {
    busy.value = false
  }
}

async function take(next: File | undefined) {
  message.value = null
  rejected.value = undefined
  if (!next) return
  if (!hasMetamodelFileExtension(next.name)) {
    message.value = { kind: 'error', text: t('metamodel.import.failures.type') }
    preview.value = undefined
    if (input.value) input.value.value = ''
    return
  }
  filter.value = ALL
  await load(next)
}

function onChoose(event: Event) {
  void take((event.target as HTMLInputElement).files?.[0])
}

function onDrop(event: DragEvent) {
  dragging.value = false
  void take(event.dataTransfer?.files?.[0])
}

function nameOf(key: string): string {
  return entryMap.value.get(key)?.name ?? key
}

function toggle(entry: MetamodelFileEntry, on: boolean | 'indeterminate') {
  const change = on === true ? choose(entryMap.value, chosen.value, entry.key) : remove(entryMap.value, chosen.value, entry.key)
  chosen.value = change.chosen
  const names = change.also.map(nameOf).join(', ')
  choiceNote.value = change.also.length === 0 ? '' : t(on === true ? 'metamodel.import.alsoChosen' : 'metamodel.import.alsoRemoved', { names }, change.also.length)
}

function setGroup(group: { entries: MetamodelFileEntry[] }, on: boolean) {
  let next = chosen.value
  const touched = new Set<string>()
  for (const entry of group.entries) {
    if (!choosable(entry) || blockedBy(entryMap.value, entry.key)) continue
    const change = on ? choose(entryMap.value, next, entry.key) : remove(entryMap.value, next, entry.key)
    change.also.forEach((key) => touched.add(key))
    next = change.chosen
  }
  chosen.value = next
  const outside = [...touched].filter((key) => !group.entries.some((entry) => entry.key === key))
  choiceNote.value =
    outside.length === 0 ? '' : t(on ? 'metamodel.import.alsoChosen' : 'metamodel.import.alsoRemoved', { names: outside.map(nameOf).join(', ') }, outside.length)
}

function unavailable(entry: MetamodelFileEntry): string | undefined {
  const needs = blockedBy(entryMap.value, entry.key)
  return needs ? t('metamodel.import.needsBlocked', { name: needs.name }) : undefined
}

type Losses = { entitiesWithRemovedValues: number; viewpointsDeleted: number; diagramsDeleted: number; organizationMappingsRemoved: number; layerAssignmentsCleared: number }

/** The section whose names of the parts a model entry uses. */
const MODEL_PARTS: Partial<Record<MetamodelFileEntryKind, string>> = {
  organizationModel: 'metamodel.organization.part',
  lineageModel: 'metamodel.lineage.part',
  continuumModel: 'metamodel.continuum.part',
}

/** The changed fields by the names the screens use. */
function fieldNames(entry: MetamodelFileEntry): string {
  const base = MODEL_PARTS[entry.kind] ?? 'metamodel.import.field'
  return entry.changedFields.map((field) => (te(`${base}.${field}`) ? t(`${base}.${field}`) : field)).join(', ')
}

/** The numbers of what an import deletes, as sentences; none for a zero. */
function linesOf(loss: Losses | null): string[] {
  if (!loss) return []
  const lines: string[] = []
  if (loss.entitiesWithRemovedValues > 0) lines.push(t('metamodel.import.loss.entities', loss.entitiesWithRemovedValues))
  if (loss.viewpointsDeleted > 0) lines.push(t('metamodel.import.loss.viewpoints', loss.viewpointsDeleted))
  if (loss.diagramsDeleted > 0) lines.push(t('metamodel.import.loss.diagrams', loss.diagramsDeleted))
  if (loss.organizationMappingsRemoved > 0) lines.push(t('metamodel.import.loss.mappings', loss.organizationMappingsRemoved))
  if (loss.layerAssignmentsCleared > 0) lines.push(t('metamodel.import.loss.layers', loss.layerAssignmentsCleared))
  return lines
}

function ask() {
  if (chosen.value.size === 0) return
  if (deletes.value) confirmOpen.value = true
  else void run()
}

async function run() {
  const current = preview.value
  const source = file.value
  if (!current || !source || chosen.value.size === 0) return
  confirmOpen.value = false
  busy.value = true
  message.value = null
  rejected.value = undefined
  try {
    const outcome = await importMetamodelFile(source, current.fingerprint, [...chosen.value], props.fetchFn)
    if (outcome.ok) {
      result.value = outcome.value
      preview.value = undefined
      chosen.value = new Set()
      try {
        await reloadMetamodel(props.fetchFn)
      } catch {
        // the import is done; the lists load again with the next visit
      }
      return
    }
    if (outcome.rejection.status === 409 && outcome.rejection.problemType === 'preview-outdated') {
      const keep = new Set(chosen.value)
      busy.value = false
      if (await load(source, keep)) {
        message.value = { kind: 'warning', text: t('metamodel.import.outdated') }
      }
      return
    }
    reject(outcome.rejection)
  } catch {
    message.value = { kind: 'error', text: t('common.backendUnreachable') }
  } finally {
    busy.value = false
  }
}

function lineOf(line: number | null | undefined): string {
  return line === undefined || line === null ? t('metamodel.import.errors.unknownLine') : String(line)
}

function when(value: string | null): string {
  return value ? new Date(value).toLocaleString() : ''
}
</script>

<template>
  <section class="flex flex-col gap-4" data-testid="import-section">
    <div class="flex flex-col gap-1">
      <h2 class="text-lg font-semibold text-highlighted">{{ t('metamodel.import.title') }}</h2>
      <p class="text-sm text-muted">{{ t('metamodel.import.intro') }}</p>
    </div>

    <div
      class="flex flex-col gap-2 rounded-md border border-dashed p-4"
      :class="dragging ? 'border-primary bg-elevated' : 'border-default'"
      data-testid="import-drop"
      @dragover.prevent="dragging = true"
      @dragleave="dragging = false"
      @drop.prevent="onDrop"
    >
      <label class="flex flex-col gap-1 text-sm font-medium text-highlighted">
        {{ t('metamodel.import.choose') }}
        <input ref="input" type="file" accept=".json,.yaml,.yml" class="text-sm" data-testid="import-file" :disabled="busy" @change="onChoose" />
      </label>
      <p class="text-sm text-muted">{{ t('metamodel.import.hint') }}</p>
    </div>

    <UAlert
      v-if="message"
      data-testid="import-message"
      :color="message.kind === 'error' ? 'error' : 'warning'"
      variant="subtle"
      role="alert"
      :description="message.text"
    />

    <section v-if="rejected" class="flex flex-col gap-3" data-testid="import-errors">
      <h3 class="font-semibold text-highlighted">{{ t('metamodel.import.errors.title') }}</h3>
      <div class="overflow-x-auto">
        <table class="w-full text-left text-sm">
          <thead>
            <tr class="border-b border-default text-toned">
              <th scope="col" class="py-1 pr-3">{{ t('metamodel.import.errors.line') }}</th>
              <th scope="col" class="py-1 pr-3">{{ t('metamodel.import.errors.field') }}</th>
              <th scope="col" class="py-1 pr-3">{{ t('metamodel.import.errors.code') }}</th>
              <th scope="col" class="py-1">{{ t('metamodel.import.errors.message') }}</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="(error, row) in rejected.errors" :key="row" class="border-b border-default align-top" :data-testid="`import-error-${row}`">
              <td class="py-1 pr-3">{{ lineOf(error.line) }}</td>
              <td class="py-1 pr-3 font-mono">{{ error.field }}</td>
              <td class="py-1 pr-3 font-mono">{{ error.code }}</td>
              <td class="py-1">{{ error.message }}</td>
            </tr>
          </tbody>
        </table>
      </div>
      <p v-if="rejected.truncated" class="text-sm text-toned" data-testid="import-truncated">
        {{ t('metamodel.import.errors.truncated', { count: METAMODEL_FILE.errors }) }}
      </p>
    </section>

    <section v-if="preview" class="flex flex-col gap-4" data-testid="import-preview">
      <div class="flex flex-col gap-1 text-sm">
        <p class="text-muted" data-testid="import-source">
          <template v-if="preview.kind === 'export'">
            {{ t('metamodel.import.source', { instance: preview.sourceInstance ?? '-', date: when(preview.exportedAt), version: preview.oeaVersion ?? '-' }) }}
          </template>
          <template v-else>{{ t('metamodel.import.sourcePackage') }}</template>
        </p>
        <p class="font-medium text-highlighted" data-testid="import-counts">
          {{ t('metamodel.import.counts', { new: preview.counts.new, changed: preview.counts.changed, unchanged: preview.counts.unchanged, blocked: preview.counts.blocked }) }}
        </p>
      </div>

      <div class="flex flex-wrap items-end gap-3">
        <UFormField :label="t('metamodel.import.filter')">
          <USelect v-model="filter" :items="filterItems" class="w-48" data-testid="import-filter" />
        </UFormField>
      </div>

      <p v-if="entries.length === 0" class="text-sm text-muted" data-testid="import-empty">{{ t('metamodel.import.empty') }}</p>
      <p v-else-if="groups.length === 0" class="text-sm text-muted" data-testid="import-filtered-empty">{{ t('metamodel.import.filteredEmpty') }}</p>

      <section v-for="group in groups" :key="group.kind" class="flex flex-col gap-2" :data-testid="`import-group-${group.kind}`">
        <div class="flex flex-wrap items-center justify-between gap-2">
          <h3 class="font-semibold text-highlighted">{{ t(`metamodel.import.kind.${group.kind}`) }} ({{ group.entries.length }})</h3>
          <div class="flex gap-2">
            <UButton
              color="neutral"
              variant="outline"
              size="xs"
              :label="t('metamodel.import.chooseAll')"
              :aria-label="t('metamodel.import.chooseAllOf', { kind: t(`metamodel.import.kind.${group.kind}`) })"
              :data-testid="`import-all-${group.kind}`"
              @click="setGroup(group, true)"
            />
            <UButton
              color="neutral"
              variant="outline"
              size="xs"
              :label="t('metamodel.import.chooseNone')"
              :aria-label="t('metamodel.import.chooseNoneOf', { kind: t(`metamodel.import.kind.${group.kind}`) })"
              :data-testid="`import-none-${group.kind}`"
              @click="setGroup(group, false)"
            />
          </div>
        </div>
        <ul class="flex flex-col divide-y divide-default rounded-md border border-default">
          <li v-for="entry in group.entries" :key="entry.key" class="flex flex-col gap-1 p-2 text-sm" :data-testid="`import-entry-${entry.key}`">
            <div class="flex flex-wrap items-center gap-3">
              <UCheckbox
                :model-value="chosen.has(entry.key)"
                :disabled="busy || !choosable(entry) || !!unavailable(entry)"
                :label="entry.name"
                :data-testid="`import-check-${entry.key}`"
                @update:model-value="toggle(entry, $event)"
              />
              <UBadge
                :color="STATUS_COLORS[entry.status]"
                variant="subtle"
                :icon="STATUS_ICONS[entry.status]"
                :label="t(`metamodel.import.status.${entry.status}`)"
                :data-testid="`import-status-${entry.key}`"
              />
              <span v-if="entry.kind === 'package' && entry.version" class="text-muted" :data-testid="`import-version-${entry.key}`">
                {{
                  entry.installedVersion
                    ? t('metamodel.import.versions', { file: entry.version, installed: entry.installedVersion })
                    : t('metamodel.import.versionNew', { file: entry.version })
                }}
              </span>
            </div>
            <p v-if="entry.reason" class="text-muted" :data-testid="`import-reason-${entry.key}`">
              {{ t(`metamodel.import.reason.${entry.reason}`) }}<template v-if="entry.message"> – {{ entry.message }}</template>
            </p>
            <p v-else-if="unavailable(entry)" class="text-muted" :data-testid="`import-needs-${entry.key}`">{{ unavailable(entry) }}</p>
            <p v-else-if="entry.changedFields.length > 0" class="text-muted" :data-testid="`import-fields-${entry.key}`">
              {{ t('metamodel.import.changedFields', { fields: fieldNames(entry) }) }}
            </p>
            <ul v-if="linesOf(entry.losses).length > 0" class="list-inside list-disc text-warning" :data-testid="`import-losses-${entry.key}`">
              <li v-for="line in linesOf(entry.losses)" :key="line">{{ line }}</li>
            </ul>
          </li>
        </ul>
      </section>

      <p class="text-sm text-muted" role="status" aria-live="polite" data-testid="import-choice-note">{{ choiceNote }}</p>

      <div class="flex flex-wrap gap-2">
        <UButton
          icon="i-lucide-upload"
          :loading="busy"
          :disabled="chosen.size === 0"
          :label="t('metamodel.import.button', chosen.size)"
          data-testid="import-run"
          @click="ask"
        />
        <UButton color="neutral" variant="outline" :label="t('common.cancel')" data-testid="import-cancel" @click="reset" />
      </div>
    </section>

    <section v-if="result" class="flex flex-col gap-3" data-testid="import-result">
      <UAlert color="success" variant="subtle" role="status" data-testid="import-done" :title="t('metamodel.import.result.title')" :description="t('metamodel.import.result.batch', { id: result.batchId })" />
      <div class="overflow-x-auto">
        <table class="w-full text-left text-sm">
          <thead>
            <tr class="border-b border-default text-toned">
              <th scope="col" class="py-1 pr-3">{{ t('metamodel.import.result.kind') }}</th>
              <th scope="col" class="py-1 pr-3">{{ t('metamodel.import.result.created') }}</th>
              <th scope="col" class="py-1">{{ t('metamodel.import.result.updated') }}</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="row in result.counts" :key="row.kind" class="border-b border-default" :data-testid="`import-result-${row.kind}`">
              <th scope="row" class="py-1 pr-3 font-normal">{{ t(`metamodel.import.kind.${row.kind}`) }}</th>
              <td class="py-1 pr-3">{{ row.created }}</td>
              <td class="py-1">{{ row.updated }}</td>
            </tr>
          </tbody>
        </table>
      </div>
      <ul v-if="result.entitiesWithRemovedValues + result.entitiesMarked + result.viewpointsDeleted + result.diagramsDeleted > 0" class="list-inside list-disc text-sm" data-testid="import-result-effects">
        <li v-if="result.entitiesWithRemovedValues > 0">{{ t('metamodel.import.loss.entities', result.entitiesWithRemovedValues) }}</li>
        <li v-if="result.entitiesMarked > 0">{{ t('metamodel.import.result.marked', result.entitiesMarked) }}</li>
        <li v-if="result.viewpointsDeleted > 0">{{ t('metamodel.import.loss.viewpoints', result.viewpointsDeleted) }}</li>
        <li v-if="result.diagramsDeleted > 0">{{ t('metamodel.import.loss.diagrams', result.diagramsDeleted) }}</li>
      </ul>
      <div>
        <UButton color="neutral" variant="outline" :label="t('metamodel.import.result.another')" data-testid="import-another" @click="reset" />
      </div>
    </section>

    <UModal v-model:open="confirmOpen" :title="t('metamodel.import.confirm.title')" :description="t('metamodel.import.confirm.description')">
      <template #body>
        <div class="flex flex-col gap-4" data-testid="import-confirm">
          <ul class="list-inside list-disc text-sm" data-testid="import-confirm-lines">
            <li v-for="line in linesOf(losses)" :key="line">{{ line }}</li>
          </ul>
          <div class="flex justify-end gap-2">
            <UButton color="neutral" variant="ghost" :label="t('common.cancel')" data-testid="import-confirm-cancel" @click="confirmOpen = false" />
            <UButton color="error" :loading="busy" :label="t('metamodel.import.confirm.button')" data-testid="import-confirm-run" @click="run" />
          </div>
        </div>
      </template>
    </UModal>
  </section>
</template>
