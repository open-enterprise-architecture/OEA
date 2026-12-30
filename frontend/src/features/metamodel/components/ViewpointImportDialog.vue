<script setup lang="ts">
import { computed, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { rateLimitMessage, type Rejection } from '../../../shared/api/problem'
import {
  hasMetamodelFileExtension,
  importViewpointFile,
  METAMODEL_FILE,
  previewViewpointFile,
  VIEWPOINT_IMPORT_NAME_MAX,
  type Viewpoint,
  type ViewpointFilePreview,
} from '../api/metamodel'

// The dialog "Import viewpoint" of SCR-031 (design D6 of us-079-viewpoint-exchange; US-079, REQ-059): a file of the viewpoint export
// is chosen and previewed at once (button and drop area as on the tab "Import"), the preview names the viewpoint, the types of the file
// and how each is matched, and the missing ones. A viewpoint that exists already (by its ID or its name) asks for a choice without a
// preselection: overwriting (not offered for a package viewpoint or an identical one, and the changed fields and diagrams named) or
// another name (prefilled with the proposal). The import creates an own viewpoint, also from the file of a package viewpoint.
const props = defineProps<{ fetchFn?: typeof fetch }>()
const emit = defineEmits<{ imported: [result: { viewpoint: Viewpoint; created: boolean }]; cancel: [] }>()
const { t, te } = useI18n()

type Choice = 'rename' | 'overwrite'

const file = ref<File>()
const preview = ref<ViewpointFilePreview>()
const choice = ref<Choice>()
const name = ref('')
const busy = ref(false)
const message = ref<{ kind: 'error' | 'warning'; text: string } | null>(null)
const rejected = ref<Rejection>()
const dragging = ref(false)
const input = ref<HTMLInputElement>()

const existing = computed(() => preview.value?.existing ?? null)
const conflict = computed(() => existing.value !== null || preview.value?.suggestedName != null)
/** The viewpoint of the instance is the same as the file's: overwriting would change nothing. */
const identical = computed(() => existing.value !== null && existing.value.overwritable && existing.value.changedFields.length === 0)
const canOverwrite = computed(() => existing.value !== null && existing.value.overwritable && existing.value.changedFields.length > 0)
const missing = computed(() => (preview.value?.types ?? []).filter((type) => type.match.missing))
const choices = computed(() => {
  const items: { value: Choice; label: string; description?: string }[] = []
  if (canOverwrite.value && existing.value) {
    items.push({
      value: 'overwrite',
      label: t('metamodel.viewpoint.exchange.overwrite'),
      description: overwriteHint(existing.value),
    })
  }
  items.push({ value: 'rename', label: t('metamodel.viewpoint.exchange.rename') })
  return items
})
const nameValid = computed(() => name.value.trim().length >= 1 && name.value.length <= VIEWPOINT_IMPORT_NAME_MAX)
const ready = computed(() => {
  if (!preview.value?.importable || busy.value) return false
  if (!conflict.value) return true
  return choice.value === 'overwrite' ? canOverwrite.value : choice.value === 'rename' && nameValid.value
})

function fieldName(field: string): string {
  return te(`metamodel.viewpoint.exchange.field.${field}`) ? t(`metamodel.viewpoint.exchange.field.${field}`) : field
}

function overwriteHint(target: NonNullable<ViewpointFilePreview['existing']>): string {
  const fields = target.changedFields.map(fieldName).join(', ')
  const diagrams = target.diagramCount > 0 ? ` ${t('metamodel.viewpoint.exchange.diagramsStay', { count: target.diagramCount }, target.diagramCount)}` : ''
  return `${t('metamodel.viewpoint.exchange.overwriteHint', { name: target.name, fields })}${diagrams}`
}

function describe(rejection: Rejection): string {
  const limited = rateLimitMessage(rejection)
  if (limited) return limited
  if (rejection.status === 413) return t('metamodel.import.failures.tooLarge')
  if (rejection.status === 403) return t('metamodel.viewpoint.exchange.forbidden')
  return t('metamodel.viewpoint.exchange.failed')
}

function reject(rejection: Rejection) {
  message.value = null
  rejected.value = undefined
  if (rejection.status === 422 && rejection.problemType === 'invalid-metamodel-file') {
    rejected.value = rejection
  } else {
    message.value = { kind: 'error', text: describe(rejection) }
  }
}

function start(next: NonNullable<typeof preview.value>) {
  preview.value = next
  choice.value = undefined
  name.value = (next.suggestedName ?? next.viewpoint.name).slice(0, VIEWPOINT_IMPORT_NAME_MAX)
}

async function load(next: File): Promise<boolean> {
  busy.value = true
  rejected.value = undefined
  try {
    const outcome = await previewViewpointFile(next, props.fetchFn)
    if (!outcome.ok) {
      preview.value = undefined
      reject(outcome.rejection)
      return false
    }
    file.value = next
    start(outcome.value)
    return true
  } catch {
    preview.value = undefined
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
  await load(next)
}

function onChoose(event: Event) {
  void take((event.target as HTMLInputElement).files?.[0])
}

function onDrop(event: DragEvent) {
  dragging.value = false
  void take(event.dataTransfer?.files?.[0])
}

async function run() {
  const source = file.value
  const current = preview.value
  if (!source || !current || !ready.value) return
  busy.value = true
  message.value = null
  rejected.value = undefined
  try {
    const request =
      conflict.value && choice.value === 'overwrite' && existing.value
        ? ({ mode: 'overwrite', targetId: existing.value.id, targetVersion: existing.value.version } as const)
        : ({ mode: 'create', name: conflict.value ? name.value.trim() : undefined } as const)
    const outcome = await importViewpointFile(source, request, props.fetchFn)
    if (outcome.ok) {
      emit('imported', outcome.value)
      return
    }
    if (outcome.rejection.status === 409) {
      busy.value = false
      if (await load(source)) {
        message.value = { kind: 'warning', text: t('metamodel.viewpoint.exchange.outdated') }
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

function when(value: string): string {
  return new Date(value).toLocaleString()
}

function typeOrigin(type: ViewpointFilePreview['types'][number]): string {
  if (type.packageId) return type.packageVersion ? `${type.packageId} ${type.packageVersion}` : type.packageId
  return t('metamodel.viewpoint.exchange.organizationType')
}

function reasonOf(target: NonNullable<ViewpointFilePreview['existing']>): string {
  if (!target.reason) return ''
  const reason = t(`metamodel.viewpoint.exchange.reason.${target.reason}`, { name: preview.value?.viewpoint.name ?? '' })
  // only the rule an overwrite would break is known to the server alone
  return target.reason === 'invalid' && target.message ? `${reason} ${target.message}` : reason
}
</script>

<template>
  <div class="flex flex-col gap-4" data-testid="viewpoint-import">
    <p class="text-sm text-muted">{{ t('metamodel.viewpoint.exchange.intro') }}</p>

    <div
      class="flex flex-col gap-2 rounded-md border border-dashed p-4"
      :class="dragging ? 'border-primary bg-elevated' : 'border-default'"
      data-testid="viewpoint-import-drop"
      @dragover.prevent="dragging = true"
      @dragleave="dragging = false"
      @drop.prevent="onDrop"
    >
      <label class="flex flex-col gap-1 text-sm font-medium text-highlighted">
        {{ t('metamodel.viewpoint.exchange.choose') }}
        <input ref="input" type="file" accept=".json,.yaml,.yml" class="text-sm" data-testid="viewpoint-import-file" :disabled="busy" @change="onChoose" />
      </label>
      <p class="text-sm text-muted">{{ t('metamodel.viewpoint.exchange.hint') }}</p>
    </div>

    <UAlert
      v-if="message"
      data-testid="viewpoint-import-message"
      :color="message.kind === 'error' ? 'error' : 'warning'"
      variant="subtle"
      role="alert"
      :description="message.text"
    />

    <section v-if="rejected" class="flex flex-col gap-2" data-testid="viewpoint-import-errors">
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
            <tr v-for="(error, row) in rejected.errors" :key="row" class="border-b border-default align-top" :data-testid="`viewpoint-import-error-${row}`">
              <td class="py-1 pr-3">{{ lineOf(error.line) }}</td>
              <td class="py-1 pr-3 font-mono">{{ error.field }}</td>
              <td class="py-1 pr-3 font-mono">{{ error.code }}</td>
              <td class="py-1">{{ error.message }}</td>
            </tr>
          </tbody>
        </table>
      </div>
      <p v-if="rejected.truncated" class="text-sm text-toned" data-testid="viewpoint-import-truncated">
        {{ t('metamodel.import.errors.truncated', { count: METAMODEL_FILE.errors }) }}
      </p>
    </section>

    <section v-if="preview" class="flex flex-col gap-3" data-testid="viewpoint-import-preview">
      <div class="flex flex-col gap-1 text-sm">
        <h3 class="flex flex-wrap items-center gap-2 font-semibold text-highlighted" data-testid="viewpoint-import-name">
          {{ preview.viewpoint.name }}
          <UBadge color="primary" variant="subtle" size="sm" :label="t(`metamodel.viewpoint.notations.${preview.viewpoint.notation}`)" />
        </h3>
        <p v-if="preview.viewpoint.description" class="text-muted">{{ preview.viewpoint.description }}</p>
        <p class="text-muted" data-testid="viewpoint-import-source">
          {{ t('metamodel.import.source', { instance: preview.sourceInstance, date: when(preview.exportedAt), version: preview.oeaVersion }) }}
        </p>
        <p class="font-medium text-highlighted" data-testid="viewpoint-import-counts">
          {{ t('metamodel.viewpoint.exchange.counts', { elements: preview.viewpoint.metatypeCount, connections: preview.viewpoint.connectionTypeCount, mappings: preview.viewpoint.mappingCount, sizes: preview.viewpoint.sizeCount }) }}
        </p>
        <p v-if="preview.viewpoint.packageId" class="text-muted" data-testid="viewpoint-import-package">
          {{ t('metamodel.viewpoint.exchange.fromPackage', { id: preview.viewpoint.packageId }) }}
        </p>
      </div>

      <ul class="flex flex-col divide-y divide-default rounded-md border border-default" data-testid="viewpoint-import-types">
        <li v-for="type in preview.types" :key="type.id" class="flex flex-wrap items-center gap-2 p-2 text-sm" :data-testid="`viewpoint-import-type-${type.id}`">
          <span class="font-medium text-highlighted">{{ type.name }}</span>
          <span class="text-muted">{{ type.isConnection ? t('metamodel.viewpoint.exchange.connectionType') : t('metamodel.viewpoint.exchange.entityType') }}, {{ typeOrigin(type) }}</span>
          <UBadge v-if="type.match.missing" color="error" variant="subtle" icon="i-lucide-ban" :label="t('metamodel.viewpoint.exchange.missing')" data-testid="viewpoint-import-missing" />
          <UBadge
            v-else-if="type.match.byName"
            color="warning"
            variant="subtle"
            icon="i-lucide-equal"
            :label="t('metamodel.viewpoint.exchange.byName', { name: type.match.name ?? type.name })"
            data-testid="viewpoint-import-by-name"
          />
          <UBadge v-else color="success" variant="subtle" icon="i-lucide-check" :label="t('metamodel.viewpoint.exchange.found')" />
        </li>
      </ul>

      <UAlert
        v-if="missing.length > 0"
        color="error"
        variant="subtle"
        role="alert"
        data-testid="viewpoint-import-missing-note"
        :description="t('metamodel.viewpoint.exchange.missingNote', { count: missing.length, names: missing.map((type) => `${type.name} (${typeOrigin(type)})`).join(', ') }, missing.length)"
      />
      <UAlert
        v-else-if="!preview.importable && preview.message"
        color="error"
        variant="subtle"
        role="alert"
        data-testid="viewpoint-import-invalid"
        :description="preview.message"
      />

      <template v-if="preview.importable && conflict">
        <UAlert
          v-if="existing"
          :color="identical ? 'neutral' : 'warning'"
          variant="subtle"
          role="status"
          data-testid="viewpoint-import-conflict"
          :description="
            identical
              ? t('metamodel.viewpoint.exchange.identical', { name: existing.name })
              : existing.overwritable
                ? t('metamodel.viewpoint.exchange.exists', { name: existing.name })
                : reasonOf(existing)
          "
        />
        <UAlert v-else color="warning" variant="subtle" role="status" data-testid="viewpoint-import-conflict" :description="t('metamodel.viewpoint.exchange.nameTaken', { name: preview.viewpoint.name })" />
        <UFormField :label="t('metamodel.viewpoint.exchange.choice')">
          <URadioGroup v-model="choice" data-testid="viewpoint-import-choice" :items="choices" />
        </UFormField>
        <UFormField v-if="choice === 'rename'" :label="t('metamodel.viewpoint.exchange.newName')" :hint="`${name.length}/${VIEWPOINT_IMPORT_NAME_MAX}`">
          <UInput v-model="name" data-testid="viewpoint-import-new-name" class="w-full" :maxlength="VIEWPOINT_IMPORT_NAME_MAX" />
        </UFormField>
      </template>

      <div class="flex justify-end gap-2">
        <UButton color="neutral" variant="ghost" :label="t('common.cancel')" data-testid="viewpoint-import-cancel" @click="emit('cancel')" />
        <UButton icon="i-lucide-upload" :loading="busy" :disabled="!ready" :label="t('metamodel.viewpoint.exchange.run')" data-testid="viewpoint-import-run" @click="run" />
      </div>
    </section>
    <div v-else class="flex justify-end">
      <UButton color="neutral" variant="ghost" :label="t('common.cancel')" data-testid="viewpoint-import-cancel" @click="emit('cancel')" />
    </div>
  </div>
</template>
