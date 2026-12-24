<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import type { Rejection } from '../../../shared/api/problem'
import { rateLimitMessage } from '../../../shared/api/problem'
import { session } from '../../../shared/state/session'
import ContinuumTabs from '../components/ContinuumTabs.vue'
import {
  hasPackageExtension,
  importShippedPackage,
  importUploadedPackage,
  listContinuumPackages,
  PACKAGE_LIMITS,
  previewShippedPackage,
  previewUploadedPackage,
  type ContinuumPackageConflict,
  type ContinuumPackageImportLog,
  type ContinuumPackagePreview,
  type ContinuumPackageSummary,
} from '../api/packages'

// Import of content packages (SCR-035, UC-17, US-112 to US-114; design D7 of us-112-continuum-content-import): the steps Choose, Preview
// (with the conflicts) and Result. A conflict is skipped unless the user chooses "Update" for it; the import sends exactly the chosen
// IDs. Needs metamodel:write; not part of the web portal.
const props = defineProps<{ fetchFn?: typeof fetch }>()
const { t } = useI18n()

type Step = 'choose' | 'preview' | 'result'
type Source = { kind: 'shipped'; id: string } | { kind: 'upload'; file: File }

const permissions = computed(() => new Set(session.me?.permissions.map((entry) => entry.permission) ?? []))
const allowed = computed(() => permissions.value.has('metamodel:write'))

const step = ref<Step>('choose')
const packages = ref<ContinuumPackageSummary[]>([])
const loading = ref(true)
const failure = ref<string>()
const busy = ref(false)
const source = ref<Source>()
const preview = ref<ContinuumPackagePreview>()
const log = ref<ContinuumPackageImportLog>()
const update = ref<Set<string>>(new Set())
const rejected = ref<Rejection>()
const message = ref<string>()
const fileInput = ref<HTMLInputElement>()

const conflicts = computed(() => preview.value?.conflicts ?? [])
const updatable = computed(() => conflicts.value.filter((conflict) => conflict.updatable))
const steps = computed(() => [
  { id: 'choose', label: t('packageImport.steps.choose') },
  { id: 'preview', label: t('packageImport.steps.preview') },
  { id: 'result', label: t('packageImport.steps.result') },
])

function kindLabel(kind: string): string {
  return t(`packageImport.kinds.${kind}`)
}

async function load() {
  loading.value = true
  failure.value = undefined
  const outcome = await listContinuumPackages(props.fetchFn)
  if (outcome.ok) packages.value = outcome.value
  else failure.value = t('packageImport.loadFailed')
  loading.value = false
}

function describe(rejection: Rejection): string | undefined {
  const limited = rateLimitMessage(rejection)
  if (limited) return limited
  if (rejection.status === 413) return t('packageImport.failures.tooLarge')
  if (rejection.status === 409) return t('packageImport.failures.conflict')
  if (rejection.status === 404) return t('packageImport.failures.notFound')
  if (rejection.status === 403) return t('packageImport.failures.forbidden')
  if (rejection.status === 422 && rejection.errors?.some((error) => error.code === 'PACKAGE_UPDATE_NOT_ALLOWED')) {
    return t('packageImport.failures.updateNotAllowed')
  }
  return undefined
}

/** A rejection of the preview or the import: the error table for a 422, a message for the other answers. */
function reject(rejection: Rejection) {
  message.value = undefined
  rejected.value = undefined
  if (rejection.status === 422 && rejection.problemType === 'invalid-package' && !describe(rejection)) {
    rejected.value = rejection
  } else {
    message.value = describe(rejection) ?? t('packageImport.failures.failed')
  }
}

function reset() {
  step.value = 'choose'
  source.value = undefined
  preview.value = undefined
  log.value = undefined
  update.value = new Set()
  rejected.value = undefined
  message.value = undefined
  if (fileInput.value) fileInput.value.value = ''
}

async function previewShipped(id: string) {
  busy.value = true
  rejected.value = undefined
  message.value = undefined
  const outcome = await previewShippedPackage(id, props.fetchFn)
  busy.value = false
  if (!outcome.ok) return reject(outcome.rejection)
  source.value = { kind: 'shipped', id }
  show(outcome.value)
}

async function chooseFile(event: Event) {
  const input = event.target as HTMLInputElement
  const file = input.files?.[0]
  rejected.value = undefined
  message.value = undefined
  if (!file) return
  if (!hasPackageExtension(file.name)) {
    message.value = t('packageImport.upload.type')
    input.value = ''
    return
  }
  busy.value = true
  const outcome = await previewUploadedPackage(file, props.fetchFn)
  busy.value = false
  if (!outcome.ok) return reject(outcome.rejection)
  source.value = { kind: 'upload', file }
  show(outcome.value)
}

function show(next: ContinuumPackagePreview) {
  preview.value = next
  update.value = new Set()
  step.value = 'preview'
}

function choose(conflict: ContinuumPackageConflict, action: string) {
  const next = new Set(update.value)
  if (action === 'update') next.add(conflict.id)
  else next.delete(conflict.id)
  update.value = next
}

function updateAll() {
  update.value = new Set(updatable.value.map((conflict) => conflict.id))
}

function skipAll() {
  update.value = new Set()
}

async function runImport() {
  if (!source.value || !preview.value) return
  busy.value = true
  message.value = undefined
  rejected.value = undefined
  const ids = [...update.value]
  const outcome =
    source.value.kind === 'shipped' ? await importShippedPackage(source.value.id, ids, props.fetchFn) : await importUploadedPackage(source.value.file, ids, props.fetchFn)
  busy.value = false
  if (!outcome.ok) return reject(outcome.rejection)
  log.value = outcome.value
  step.value = 'result'
  void load()
}

function lineOf(line: number | undefined): string {
  return line === undefined || line === null ? t('packageImport.errors.unknownLine') : String(line)
}

onMounted(() => {
  if (allowed.value) void load()
  else loading.value = false
})
</script>

<template>
  <main class="mx-auto flex max-w-[70rem] flex-col gap-4 p-4 @xl:p-8" data-testid="import-page">
    <div class="flex flex-wrap items-start justify-between gap-2">
      <div class="flex flex-col gap-1">
        <h1 class="text-2xl font-semibold text-highlighted">{{ t('packageImport.title') }}</h1>
        <p class="text-sm text-toned">{{ t('packageImport.intro') }}</p>
      </div>
      <UButton to="/continuum" color="neutral" variant="outline" icon="i-lucide-arrow-left" :label="t('packageImport.back')" data-testid="import-back" />
    </div>
    <ContinuumTabs />

    <UAlert v-if="!allowed" color="warning" variant="subtle" icon="i-lucide-lock" data-testid="import-no-permission" :description="t('packageImport.noPermission')" />

    <template v-else>
      <ol class="flex flex-wrap gap-2 text-sm" :aria-label="t('packageImport.steps.label')" data-testid="import-steps">
        <li
          v-for="(entry, number) in steps"
          :key="entry.id"
          class="rounded-md border border-default px-3 py-1"
          :class="step === entry.id ? 'bg-elevated font-medium text-highlighted' : 'text-toned'"
          :aria-current="step === entry.id ? 'step' : undefined"
          :data-testid="`import-step-${entry.id}`"
        >
          {{ number + 1 }}. {{ entry.label }}
        </li>
      </ol>

      <UAlert v-if="failure" color="error" variant="subtle" data-testid="import-failure" :description="failure">
        <template #actions>
          <UButton color="neutral" variant="outline" size="xs" :label="t('packageImport.retry')" data-testid="import-retry" @click="load" />
        </template>
      </UAlert>
      <UAlert v-if="message" color="warning" variant="subtle" role="alert" data-testid="import-message" :description="message" />

      <section v-if="rejected" class="flex flex-col gap-3" data-testid="import-errors">
        <h2 class="text-lg font-semibold text-highlighted">{{ t('packageImport.errors.title') }}</h2>
        <div class="overflow-x-auto">
          <table class="w-full text-left text-sm">
            <thead>
              <tr class="border-b border-default text-toned">
                <th scope="col" class="py-1 pr-3">{{ t('packageImport.errors.line') }}</th>
                <th scope="col" class="py-1 pr-3">{{ t('packageImport.errors.field') }}</th>
                <th scope="col" class="py-1 pr-3">{{ t('packageImport.errors.code') }}</th>
                <th scope="col" class="py-1">{{ t('packageImport.errors.message') }}</th>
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
        <p v-if="rejected.truncated" class="text-sm text-toned" data-testid="import-truncated">{{ t('packageImport.errors.truncated', { count: PACKAGE_LIMITS.errors }) }}</p>
        <div>
          <UButton color="neutral" variant="outline" :label="t('packageImport.errors.chooseOther')" data-testid="import-choose-other" @click="reset" />
        </div>
      </section>

      <template v-else-if="step === 'choose'">
        <p v-if="loading" class="text-sm text-toned" data-testid="import-loading">{{ t('packageImport.upload.loading') }}</p>
        <section class="flex flex-col gap-3" data-testid="import-shipped">
          <h2 class="text-lg font-semibold text-highlighted">{{ t('packageImport.shipped.title') }}</h2>
          <p v-if="!loading && !failure && packages.length === 0" class="text-sm text-toned">{{ t('packageImport.shipped.none') }}</p>
          <div class="grid gap-4 @3xl:grid-cols-2">
            <UCard v-for="entry in packages" :key="entry.packageId" :data-testid="`import-card-${entry.packageId}`">
              <div class="flex flex-col gap-2">
                <h3 class="font-semibold text-highlighted">{{ entry.name }}</h3>
                <p class="text-sm text-toned">{{ entry.description }}</p>
                <p class="text-sm" :data-testid="`import-counts-${entry.packageId}`">
                  {{ t('packageImport.shipped.counts', { abb: entry.counts.abb, trm: entry.counts.trmCategory, connections: entry.counts.connections }) }}
                </p>
                <p v-if="entry.mainCategories.length" class="text-sm text-toned">{{ t('packageImport.shipped.categories', { list: entry.mainCategories.join(', ') }) }}</p>
                <p class="text-sm text-toned">{{ t('packageImport.preview.version', { version: entry.version }) }} · {{ t('packageImport.preview.publisher', { publisher: entry.publisher }) }}</p>
                <p class="text-sm text-toned">{{ t('packageImport.shipped.source') }}: {{ entry.source }}</p>
                <p class="text-sm font-medium" :data-testid="`import-state-${entry.packageId}`">
                  {{ entry.importedVersion ? t('packageImport.shipped.imported', { version: entry.importedVersion }) : t('packageImport.shipped.notImported') }}
                </p>
                <div>
                  <UButton :label="t('packageImport.shipped.preview')" :loading="busy" :data-testid="`import-preview-${entry.packageId}`" @click="previewShipped(entry.packageId)" />
                </div>
              </div>
            </UCard>
          </div>
        </section>
        <section class="flex flex-col gap-2" data-testid="import-upload">
          <h2 class="text-lg font-semibold text-highlighted">{{ t('packageImport.upload.title') }}</h2>
          <p class="text-sm text-toned">{{ t('packageImport.upload.hint') }}</p>
          <label class="flex flex-col gap-1 text-sm font-medium text-highlighted">
            {{ t('packageImport.upload.choose') }}
            <input ref="fileInput" type="file" accept=".json,.yaml,.yml" class="text-sm" data-testid="import-file" @change="chooseFile" />
          </label>
        </section>
      </template>

      <section v-else-if="step === 'preview' && preview" class="flex flex-col gap-4" data-testid="import-preview">
        <div class="flex flex-col gap-1">
          <h2 class="text-lg font-semibold text-highlighted">{{ preview.name }}</h2>
          <p class="text-sm text-toned">{{ t('packageImport.preview.version', { version: preview.version }) }} · {{ t('packageImport.preview.publisher', { publisher: preview.publisher }) }}</p>
          <p v-if="preview.importedVersion" class="text-sm text-toned" data-testid="import-imported-version">{{ t('packageImport.preview.importedVersion', { version: preview.importedVersion }) }}</p>
          <p v-if="preview.source" class="text-sm text-toned">{{ t('packageImport.preview.source', { source: preview.source }) }}</p>
        </div>
        <dl class="grid grid-cols-2 gap-2 text-sm @xl:grid-cols-3" data-testid="import-contents">
          <div v-for="key in ['abb', 'sbb', 'pattern', 'referenceArchitecture', 'trmCategory', 'connections'] as const" :key="key">
            <dt class="text-toned">{{ t(`packageImport.preview.${key}`) }}</dt>
            <dd class="font-medium text-highlighted" :data-testid="`import-count-${key}`">{{ preview.counts[key] }}</dd>
          </div>
        </dl>

        <p v-if="preview.conflictCount === 0" class="text-sm" data-testid="import-no-conflicts">{{ t('packageImport.preview.noConflicts') }}</p>
        <section v-else class="flex flex-col gap-2" data-testid="import-conflicts">
          <h3 class="font-semibold text-highlighted">{{ t('packageImport.preview.conflictsTitle', { count: preview.conflictCount }) }}</h3>
          <p class="text-sm text-toned">{{ t('packageImport.preview.conflictsHint') }} {{ t('packageImport.preview.updatable', { count: updatable.length }) }}</p>
          <div class="flex flex-wrap gap-2">
            <UButton color="neutral" variant="outline" size="sm" :label="t('packageImport.preview.skipAll')" data-testid="import-skip-all" @click="skipAll" />
            <UButton color="neutral" variant="outline" size="sm" :disabled="updatable.length === 0" :label="t('packageImport.preview.updateAll')" data-testid="import-update-all" @click="updateAll" />
          </div>
          <div class="overflow-x-auto">
            <table class="w-full text-left text-sm">
              <thead>
                <tr class="border-b border-default text-toned">
                  <th scope="col" class="py-1 pr-3">{{ t('packageImport.preview.kind') }}</th>
                  <th scope="col" class="py-1 pr-3">{{ t('packageImport.preview.name') }}</th>
                  <th scope="col" class="py-1 pr-3">{{ t('packageImport.preview.existing') }}</th>
                  <th scope="col" class="py-1">{{ t('packageImport.preview.action') }}</th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="conflict in conflicts" :key="conflict.id" class="border-b border-default align-top" :data-testid="`import-conflict-${conflict.id}`">
                  <td class="py-1 pr-3">{{ kindLabel(conflict.kind) }}</td>
                  <td class="py-1 pr-3">{{ conflict.name }}</td>
                  <td class="py-1 pr-3">
                    {{ conflict.existingName }}
                    <span v-if="conflict.reason" class="block text-toned" :data-testid="`import-reason-${conflict.id}`">{{ t(`packageImport.reason.${conflict.reason}`) }}</span>
                  </td>
                  <td class="py-1">
                    <select
                      class="rounded-md border border-default bg-default px-2 py-1"
                      :aria-label="`${t('packageImport.preview.action')}: ${conflict.name}`"
                      :value="update.has(conflict.id) ? 'update' : 'skip'"
                      :data-testid="`import-action-${conflict.id}`"
                      @change="choose(conflict, ($event.target as HTMLSelectElement).value)"
                    >
                      <option value="skip">{{ t('packageImport.preview.skip') }}</option>
                      <option value="update" :disabled="!conflict.updatable">{{ t('packageImport.preview.update') }}</option>
                    </select>
                  </td>
                </tr>
              </tbody>
            </table>
          </div>
        </section>

        <div v-if="preview.noLongerInPackageCount > 0" class="text-sm" data-testid="import-no-longer">
          <p>{{ t('packageImport.preview.noLonger', { count: preview.noLongerInPackageCount }) }}</p>
          <p class="text-toned">{{ t('packageImport.preview.noLongerNames') }}: {{ preview.noLongerInPackage.join(', ') }}</p>
        </div>

        <div class="flex flex-wrap gap-2">
          <UButton :label="t('packageImport.preview.import')" :loading="busy" data-testid="import-run" @click="runImport" />
          <UButton color="neutral" variant="outline" :label="t('packageImport.preview.cancel')" data-testid="import-cancel" @click="reset" />
        </div>
      </section>

      <section v-else-if="step === 'result' && log" class="flex flex-col gap-4" data-testid="import-result">
        <UAlert color="success" variant="subtle" data-testid="import-done" :title="t('packageImport.result.title')" :description="t('packageImport.result.summary', { package: log.name, version: log.version })" />
        <div class="overflow-x-auto">
          <table class="w-full text-left text-sm">
            <thead>
              <tr class="border-b border-default text-toned">
                <th scope="col" class="py-1 pr-3">{{ t('packageImport.result.kind') }}</th>
                <th scope="col" class="py-1 pr-3">{{ t('packageImport.result.created') }}</th>
                <th scope="col" class="py-1 pr-3">{{ t('packageImport.result.updated') }}</th>
                <th scope="col" class="py-1 pr-3">{{ t('packageImport.result.unchanged') }}</th>
                <th scope="col" class="py-1 pr-3">{{ t('packageImport.result.skipped') }}</th>
                <th scope="col" class="py-1 pr-3">{{ t('packageImport.result.incomplete') }}</th>
                <th scope="col" class="py-1">{{ t('packageImport.result.noLonger') }}</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="row in log.kinds" :key="row.kind" class="border-b border-default" :data-testid="`import-kind-${row.kind}`">
                <th scope="row" class="py-1 pr-3 font-normal">{{ kindLabel(row.kind) }}</th>
                <td class="py-1 pr-3">{{ row.created }}</td>
                <td class="py-1 pr-3">{{ row.updated }}</td>
                <td class="py-1 pr-3">{{ row.unchanged }}</td>
                <td class="py-1 pr-3">{{ row.skipped }}</td>
                <td class="py-1 pr-3">{{ row.incomplete }}</td>
                <td class="py-1">{{ row.noLongerInPackage }}</td>
              </tr>
            </tbody>
          </table>
        </div>
        <section v-if="log.skippedCount > 0" class="flex flex-col gap-1" data-testid="import-skipped">
          <h2 class="text-lg font-semibold text-highlighted">{{ t('packageImport.result.skippedTitle', { count: log.skippedCount }) }}</h2>
          <ul class="text-sm">
            <li v-for="item in log.skipped" :key="item.id">{{ kindLabel(item.kind) }} {{ item.name }} – {{ t(`packageImport.result.skippedKinds.${item.reason}`) }}</li>
          </ul>
        </section>
        <div class="flex flex-wrap gap-2">
          <UButton to="/continuum" :label="t('packageImport.result.toLibrary')" data-testid="import-to-library" />
          <UButton color="neutral" variant="outline" :label="t('packageImport.result.another')" data-testid="import-another" @click="reset" />
        </div>
      </section>
    </template>
  </main>
</template>
