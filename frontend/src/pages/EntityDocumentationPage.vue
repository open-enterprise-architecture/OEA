<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { onBeforeRouteLeave, useRouter } from 'vue-router'
import { fetchEntityDetails } from '../api/entityDetails'
import {
  ALIAS_PATTERN,
  createDocumentChapter,
  deleteDocumentChapter,
  DOCUMENTATION_LIMITS,
  fetchDocumentChapter,
  fetchEntityDocument,
  moveDocumentChapter,
  startEntityDocument,
  treeOf,
  updateDocumentChapter,
  type DocumentChapter,
  type EntityDocument,
  type NewChapter,
} from '../api/entityDocumentation'
import { rateLimitMessage, type Rejection } from '../api/problem'
import ChapterEditor from '../components/documentation/ChapterEditor.vue'
import ChapterTree from '../components/documentation/ChapterTree.vue'
import MarkdownView from '../components/documentation/MarkdownView.vue'
import VersionsPanel from '../components/documentation/VersionsPanel.vue'
import { useEntityDetails } from '../entity-details/store'
import { currentLanguage } from '../i18n'
import { resetCapabilities } from '../rendering/capabilities'
import { refreshSession, session } from '../session/store'

// SCR-069 "Entity documentation" (US-071 AC3, US-129, US-130; design D8 of us-071-entity-documentation): the document of
// one entity in one collection. The left side holds the chapter tree with "New chapter", "New subchapter", "Rename" and
// "Delete"; the right side the selected chapter with its guiding question, the editor, "Save" and "Versions". Without
// `entity:write`, or for a read-only document, the page renders the content without actions. Leaving a chapter with
// unsaved changes asks first; a save or a structure change on a stale version offers "Reload".
const props = defineProps<{ id: string; collectionId: string; fetchFn?: typeof fetch }>()
const { t } = useI18n()
const router = useRouter()
const { open: showDetails } = useEntityDetails()

const entityId = computed(() => Number(props.id))
const permissions = computed(() => new Set((session.me?.permissions ?? []).map((entry) => entry.permission)))
const canWrite = computed(() => permissions.value.has('entity:write'))

const state = ref<'loading' | 'ready' | 'none' | 'gone' | 'failed'>('loading')
const entityName = ref('')
const doc = ref<EntityDocument>()
const selectedId = ref<string>()
const chapter = ref<DocumentChapter>()
const draft = ref({ title: '', alias: '', content: '' })
const editorKey = ref(0)
const saving = ref(false)
const savedAt = ref(false)
const message = ref<string>()
const titleError = ref<string>()
const aliasError = ref<string>()
const starting = ref(false)
const startFailure = ref(false)

const writable = computed(() => canWrite.value && doc.value !== undefined && !doc.value.readOnly)
const tree = computed(() => treeOf(doc.value?.chapters ?? []))
const selected = computed(() => tree.value.find((node) => node.id === selectedId.value))
const dirty = computed(
  () =>
    chapter.value !== undefined &&
    (draft.value.title !== chapter.value.title || draft.value.alias !== (chapter.value.alias ?? '') || draft.value.content !== chapter.value.content),
)
const aliasInvalid = computed(() => draft.value.alias !== '' && (draft.value.alias.length > DOCUMENTATION_LIMITS.alias || !ALIAS_PATTERN.test(draft.value.alias)))
const titleInvalid = computed(() => draft.value.title.trim() === '' || draft.value.title.length > DOCUMENTATION_LIMITS.title)
const canSubchapter = computed(() => selected.value !== undefined && selected.value.level < DOCUMENTATION_LIMITS.depth)
const chapterCountReached = computed(() => (doc.value?.chapters.length ?? 0) >= DOCUMENTATION_LIMITS.chapters)

function fail(rejection: Rejection | undefined) {
  message.value = rateLimitMessage(rejection) ?? t('documentation.errors.generic')
}

// ── loading ──
async function loadDocument(): Promise<boolean> {
  const outcome = await fetchEntityDocument(entityId.value, props.collectionId, currentLanguage(), props.fetchFn)
  if (outcome.ok) {
    doc.value = outcome.value
    state.value = 'ready'
    return true
  }
  state.value = outcome.rejection.status === 404 ? 'none' : 'failed'
  return false
}

async function loadChapter(id: string) {
  const outcome = await fetchDocumentChapter(entityId.value, props.collectionId, id, currentLanguage(), props.fetchFn)
  if (!outcome.ok) {
    chapter.value = undefined
    fail(outcome.rejection)
    return
  }
  chapter.value = outcome.value
  draft.value = { title: outcome.value.title, alias: outcome.value.alias ?? '', content: outcome.value.content }
  editorKey.value++
  titleError.value = aliasError.value = message.value = undefined
  savedAt.value = false
}

async function select(id: string | undefined) {
  if (id === selectedId.value && chapter.value) return
  if (dirty.value && !(await confirmDiscard())) return
  selectedId.value = id
  chapter.value = undefined
  if (id) {
    await router.replace({ query: { ...router.currentRoute.value.query, chapter: id } })
    await loadChapter(id)
  }
}

async function load() {
  state.value = 'loading'
  // the rendering capabilities are read once per document load (design D4 of us-078-plantuml-drawio)
  resetCapabilities()
  const [details] = await Promise.all([fetchEntityDetails(entityId.value, props.fetchFn), refreshSession(props.fetchFn)])
  entityName.value = details.ok ? details.value.name : `#${entityId.value}`
  if (details.ok === false && details.rejection.status === 404) {
    state.value = 'gone'
    return
  }
  if (await loadDocument()) {
    const wanted = router.currentRoute.value.query.chapter
    const first = tree.value.find((node) => node.id === wanted) ?? tree.value[0]
    selectedId.value = undefined
    await select(first?.id)
  }
}
onMounted(load)

// ── unsaved changes ──
const leaving = ref<((leave: boolean) => void) | undefined>()

function confirmDiscard(): Promise<boolean> {
  return new Promise((resolve) => {
    leaving.value = resolve
  })
}

function answerLeave(leave: boolean) {
  leaving.value?.(leave)
  leaving.value = undefined
}

onBeforeRouteLeave(() => (dirty.value ? confirmDiscard() : true))
const warnBeforeUnload = (event: BeforeUnloadEvent) => {
  if (dirty.value) event.preventDefault()
}
window.addEventListener('beforeunload', warnBeforeUnload)
onBeforeUnmount(() => window.removeEventListener('beforeunload', warnBeforeUnload))

// ── a stale version ──
const stale = ref(false)

async function reload() {
  stale.value = false
  const keep = selectedId.value
  chapter.value = undefined
  selectedId.value = undefined
  if (await loadDocument()) {
    await select(tree.value.find((node) => node.id === keep)?.id ?? tree.value[0]?.id)
  }
}

/** Applies a rejected write: 412 asks for a reload, the other problems name their field. */
function rejected(rejection: Rejection) {
  if (rejection.status === 412) {
    stale.value = true
  } else if (rejection.status === 409 && rejection.invalidFields.includes('readOnlyReason')) {
    message.value = t('documentation.errors.readOnly')
    void loadDocument()
  } else if (rejection.status === 409 && rejection.invalidFields.includes('alias')) {
    aliasError.value = t('documentation.errors.aliasTaken')
  } else if (rejection.invalidFields.includes('title')) {
    titleError.value = t('documentation.errors.title')
  } else if (rejection.invalidFields.includes('chapters')) {
    message.value = t('documentation.errors.chapters')
  } else if (rejection.invalidFields.includes('parentId')) {
    message.value = t('documentation.errors.parent')
  } else if (rejection.invalidFields.includes('position')) {
    message.value = t('documentation.errors.position')
  } else if (rejection.invalidFields.includes('templateId')) {
    message.value = t('documentation.errors.template')
  } else {
    fail(rejection)
  }
}

// ── save ──
async function save() {
  if (!chapter.value || !writable.value || titleInvalid.value || aliasInvalid.value) return
  saving.value = true
  message.value = titleError.value = aliasError.value = undefined
  const outcome = await updateDocumentChapter(
    entityId.value,
    props.collectionId,
    chapter.value.id,
    { title: draft.value.title.trim(), alias: draft.value.alias === '' ? null : draft.value.alias, content: draft.value.content },
    chapter.value.version,
    currentLanguage(),
    props.fetchFn,
  )
  saving.value = false
  if (outcome.ok) {
    chapter.value = outcome.value
    draft.value = { title: outcome.value.title, alias: outcome.value.alias ?? '', content: outcome.value.content }
    savedAt.value = true
    await loadDocument()
  } else {
    rejected(outcome.rejection)
  }
}

// ── the structure ──
async function applyStructure(outcome: Awaited<ReturnType<typeof moveDocumentChapter>>, afterwards?: string) {
  if (!outcome.ok) {
    rejected(outcome.rejection)
    return
  }
  message.value = undefined
  doc.value = outcome.value
  const keep = afterwards ?? selectedId.value
  if (!tree.value.some((node) => node.id === keep)) {
    selectedId.value = undefined
    chapter.value = undefined
    await select(tree.value[0]?.id)
  } else if (afterwards) {
    selectedId.value = undefined
    await select(afterwards)
  }
}

async function move(id: string, parentId: string | null, position: number) {
  if (!doc.value || !writable.value) return
  await applyStructure(await moveDocumentChapter(entityId.value, props.collectionId, id, { parentId, position }, doc.value.version, currentLanguage(), props.fetchFn))
}

const dialog = ref<{ kind: 'new' | 'sub'; parentId?: string }>()
const dialogOpen = computed({
  get: () => dialog.value !== undefined,
  set: (value: boolean) => {
    if (!value) dialog.value = undefined
  },
})
const newChapter = ref({ title: '', alias: '' })
const newError = ref<string>()

function openNew(kind: 'new' | 'sub') {
  newChapter.value = { title: '', alias: '' }
  newError.value = undefined
  dialog.value = { kind, parentId: kind === 'sub' ? selectedId.value : undefined }
}

const newInvalid = computed(
  () =>
    newChapter.value.title.trim() === '' ||
    newChapter.value.title.length > DOCUMENTATION_LIMITS.title ||
    (newChapter.value.alias !== '' && (newChapter.value.alias.length > DOCUMENTATION_LIMITS.alias || !ALIAS_PATTERN.test(newChapter.value.alias))),
)

async function create(body: NewChapter): Promise<boolean> {
  if (!doc.value) return false
  const before = new Set(doc.value.chapters.map((node) => node.id))
  const outcome = await createDocumentChapter(entityId.value, props.collectionId, body, doc.value.version, currentLanguage(), props.fetchFn)
  if (!outcome.ok) {
    if (outcome.rejection.invalidFields.includes('alias')) {
      newError.value = t('documentation.errors.aliasTaken')
    } else {
      rejected(outcome.rejection)
    }
    return false
  }
  const created = outcome.value.chapters.find((node) => !before.has(node.id))
  await applyStructure(outcome, created?.id)
  return true
}

async function submitNew() {
  if (newInvalid.value || !dialog.value) return
  const body: NewChapter = { title: newChapter.value.title.trim(), ...(newChapter.value.alias ? { alias: newChapter.value.alias } : {}), ...(dialog.value.parentId ? { parentId: dialog.value.parentId } : {}) }
  if (await create(body)) dialog.value = undefined
}

const newChapterItems = computed(() => [
  [{ label: t('documentation.tree.emptyChapter'), icon: 'i-lucide-file-plus', onSelect: () => openNew('new') }],
  ...(doc.value && doc.value.availableTemplates.length > 0
    ? [doc.value.availableTemplates.map((template) => ({ label: template.title, icon: 'i-lucide-file-text', onSelect: () => void create({ templateId: template.id }) }))]
    : []),
])

const titleField = ref<{ inputRef?: HTMLInputElement }>()
function rename() {
  titleField.value?.inputRef?.focus()
  titleField.value?.inputRef?.select()
}

const deleting = ref(false)
async function confirmDelete() {
  if (!doc.value || !selected.value) return
  if (dirty.value) draft.value = { title: chapter.value?.title ?? '', alias: chapter.value?.alias ?? '', content: chapter.value?.content ?? '' }
  const outcome = await deleteDocumentChapter(entityId.value, props.collectionId, selected.value.id, doc.value.version, currentLanguage(), props.fetchFn)
  deleting.value = false
  await applyStructure(outcome)
}

// ── versions ──
const versionsOpen = ref(false)

async function restored(value: DocumentChapter) {
  chapter.value = value
  draft.value = { title: value.title, alias: value.alias ?? '', content: value.content }
  editorKey.value++
  await loadDocument()
}

// ── without a document ──
async function start() {
  starting.value = true
  startFailure.value = false
  const outcome = await startEntityDocument(entityId.value, props.collectionId, currentLanguage(), props.fetchFn)
  starting.value = false
  if (outcome.ok) {
    await load()
  } else {
    startFailure.value = true
  }
}

watch(() => props.collectionId, () => void load())
const readOnlyReason = computed(() => (doc.value?.readOnlyReason ? t(`documentation.readOnly.${doc.value.readOnlyReason}`) : undefined))
</script>

<template>
  <div class="flex flex-col gap-4 p-4" data-testid="entity-documentation">
    <p v-if="state === 'loading'" class="text-sm text-muted" data-testid="documentation-loading">{{ t('documentation.loading') }}</p>
    <UAlert v-else-if="state === 'failed'" color="error" variant="subtle" :description="t('documentation.failed')" data-testid="documentation-failed" />
    <UAlert v-else-if="state === 'gone'" color="neutral" variant="subtle" :description="t('documentation.gone')" data-testid="documentation-gone" />

    <template v-else>
      <header class="flex flex-wrap items-center gap-3">
        <h1 class="text-xl font-semibold" data-testid="documentation-title">
          {{ t('documentation.title', { entity: entityName, collection: doc?.collectionName ?? '' }) }}
        </h1>
        <UButton size="xs" color="neutral" variant="outline" icon="i-lucide-info" :label="t('documentation.showDetails')" data-testid="documentation-details" @click="showDetails({ entityId, name: entityName })" />
        <template v-if="doc">
          <UBadge color="neutral" variant="subtle" :label="t('documentation.progress', { written: doc.progress.written, total: doc.progress.total })" data-testid="documentation-progress" />
          <UBadge v-if="readOnlyReason" color="warning" variant="subtle" icon="i-lucide-lock" :label="readOnlyReason" data-testid="documentation-readonly" />
        </template>
      </header>

      <div v-if="state === 'none'" class="flex flex-col items-start gap-3" data-testid="documentation-none">
        <p class="font-medium">{{ t('documentation.notDocumented') }}</p>
        <p class="text-sm text-muted">{{ t('documentation.notDocumentedHint') }}</p>
        <UButton v-if="canWrite" :loading="starting" :label="t('documentation.start')" data-testid="documentation-start" @click="start" />
        <p v-if="startFailure" class="text-sm text-error" role="alert">{{ t('documentation.startFailed') }}</p>
      </div>

      <div v-else-if="doc" class="grid gap-4 lg:grid-cols-[18rem_1fr]">
        <aside class="flex flex-col gap-3" data-testid="documentation-tree">
          <div v-if="writable" class="flex flex-wrap gap-1">
            <UDropdownMenu :items="newChapterItems">
              <UButton size="xs" icon="i-lucide-plus" :disabled="chapterCountReached" :label="t('documentation.tree.newChapter')" data-testid="tree-new-chapter" />
            </UDropdownMenu>
            <UButton size="xs" color="neutral" variant="outline" icon="i-lucide-corner-down-right" :disabled="!canSubchapter || chapterCountReached" :title="selected && !canSubchapter ? t('documentation.tree.maxDepth') : undefined" :label="t('documentation.tree.newSubchapter')" data-testid="tree-new-subchapter" @click="openNew('sub')" />
            <UButton size="xs" color="neutral" variant="outline" icon="i-lucide-pencil" :disabled="!selected" :label="t('documentation.tree.rename')" data-testid="tree-rename" @click="rename" />
            <UButton size="xs" color="error" variant="outline" icon="i-lucide-trash-2" :disabled="!selected" :label="t('documentation.tree.delete')" data-testid="tree-delete" @click="deleting = true" />
          </div>
          <p v-if="!writable && canWrite === false" class="text-sm text-muted" data-testid="documentation-reader">{{ t('documentation.readerNote') }}</p>
          <ChapterTree :chapters="doc.chapters" :selected-id="selectedId" :writable="writable" @select="select" @move="move" />
          <p v-if="writable" class="text-xs text-muted">{{ t('documentation.tree.moveHint') }}</p>
          <p v-if="doc.chapters.length === 0" class="text-sm text-muted" data-testid="documentation-empty">{{ t('documentation.noChapters') }}</p>
        </aside>

        <main class="flex min-w-0 flex-col gap-3" data-testid="documentation-chapter">
          <UAlert v-if="message" color="error" variant="subtle" :description="message" data-testid="documentation-message" />
          <p v-if="!chapter" class="text-sm text-muted">{{ t('documentation.selectChapter') }}</p>
          <template v-else>
            <template v-if="writable">
              <div class="grid gap-3 md:grid-cols-[1fr_16rem]">
                <UFormField :label="t('documentation.chapter.title')" :error="titleError">
                  <UInput ref="titleField" v-model="draft.title" class="w-full" :maxlength="DOCUMENTATION_LIMITS.title" data-testid="chapter-title" />
                </UFormField>
                <UFormField :label="t('documentation.chapter.alias')" :hint="t('documentation.dialog.aliasHint')" :error="aliasError ?? (aliasInvalid ? t('documentation.dialog.aliasInvalid') : undefined)">
                  <UInput v-model="draft.alias" class="w-full" :maxlength="DOCUMENTATION_LIMITS.alias" data-testid="chapter-alias" />
                </UFormField>
              </div>
            </template>
            <h2 v-else class="text-lg font-semibold" data-testid="chapter-heading">{{ chapter.title }}</h2>

            <p v-if="chapter.prompt" class="rounded-md bg-elevated px-3 py-2 text-sm text-toned" data-testid="guiding-question">
              <span class="font-medium">{{ t('documentation.chapter.guiding') }}:</span> {{ chapter.prompt }}
            </p>

            <ChapterEditor v-if="writable" :key="editorKey" v-model="draft.content" :editable="true" :fetch-fn="fetchFn" />
            <MarkdownView v-else :source="chapter.content" :fetch-fn="fetchFn" />

            <div class="flex flex-wrap items-center gap-2">
              <template v-if="writable">
                <UButton :loading="saving" :disabled="!dirty || titleInvalid || aliasInvalid" :label="saving ? t('documentation.chapter.saving') : t('documentation.chapter.save')" data-testid="chapter-save" @click="save" />
                <UBadge v-if="dirty" color="warning" variant="subtle" :label="t('documentation.chapter.unsaved')" data-testid="chapter-unsaved" />
                <span v-else-if="savedAt" class="text-sm text-muted" data-testid="chapter-saved">{{ t('documentation.chapter.saved') }}</span>
                <span class="ms-auto text-xs text-muted">{{ t('documentation.chapter.count', { count: draft.content.length }) }}</span>
              </template>
              <UButton :class="writable ? '' : 'ms-auto'" size="sm" color="neutral" variant="outline" icon="i-lucide-history" :label="t('documentation.chapter.versions')" data-testid="chapter-versions" @click="versionsOpen = true" />
            </div>
          </template>
        </main>
      </div>
    </template>

    <VersionsPanel
      v-if="chapter"
      v-model:open="versionsOpen"
      :entity-id="entityId"
      :collection-id="collectionId"
      :chapter-id="chapter.id"
      :chapter-title="chapter.title"
      :chapter-version="chapter.version"
      :writable="writable"
      :fetch-fn="fetchFn"
      @restored="restored"
      @stale="stale = true"
    />

    <UModal v-model:open="dialogOpen" :title="dialog?.kind === 'sub' ? t('documentation.dialog.newSubchapter', { parent: selected?.title ?? '' }) : t('documentation.dialog.newChapter')" :description="t('documentation.dialog.title')">
      <template #body>
        <form class="flex flex-col gap-3" data-testid="new-chapter-form" @submit.prevent="submitNew">
          <UFormField :label="t('documentation.dialog.title')" :error="newChapter.title !== '' && newInvalid && newChapter.title.trim() === '' ? t('documentation.dialog.titleRequired') : undefined">
            <UInput v-model="newChapter.title" class="w-full" autofocus :maxlength="DOCUMENTATION_LIMITS.title" data-testid="new-chapter-title" />
          </UFormField>
          <UFormField :label="t('documentation.dialog.alias')" :hint="t('documentation.dialog.aliasHint')" :error="newError">
            <UInput v-model="newChapter.alias" class="w-full" :maxlength="DOCUMENTATION_LIMITS.alias" data-testid="new-chapter-alias" />
          </UFormField>
          <div class="flex justify-end gap-2">
            <UButton color="neutral" variant="ghost" :label="t('common.cancel')" @click="dialog = undefined" />
            <UButton type="submit" :disabled="newInvalid" :label="t('documentation.dialog.create')" data-testid="new-chapter-submit" />
          </div>
        </form>
      </template>
    </UModal>

    <UModal v-model:open="deleting" :title="t('documentation.delete.title')" :description="t('documentation.delete.body', { title: selected?.title ?? '' })">
      <template #body>
        <div class="flex flex-col gap-3" data-testid="delete-chapter-dialog">
          <p>{{ t('documentation.delete.body', { title: selected?.title ?? '' }) }}</p>
          <p v-if="(selected?.descendants ?? 0) > 0" class="font-medium text-error" data-testid="delete-subchapters">{{ t('documentation.delete.subchapters', { count: selected?.descendants ?? 0 }) }}</p>
          <div class="flex justify-end gap-2">
            <UButton color="neutral" variant="ghost" :label="t('common.cancel')" @click="deleting = false" />
            <UButton color="error" :label="t('documentation.delete.confirm')" data-testid="delete-chapter-confirm" @click="confirmDelete" />
          </div>
        </div>
      </template>
    </UModal>

    <UModal :open="leaving !== undefined" :dismissible="false" :title="t('documentation.leave.title')" :description="t('documentation.leave.body')" @update:open="(value: boolean) => !value && answerLeave(false)">
      <template #body>
        <div class="flex justify-end gap-2" data-testid="leave-dialog">
          <UButton color="neutral" variant="ghost" :label="t('documentation.leave.stay')" data-testid="leave-stay" @click="answerLeave(false)" />
          <UButton color="error" :label="t('documentation.leave.discard')" data-testid="leave-discard" @click="answerLeave(true)" />
        </div>
      </template>
    </UModal>

    <UModal v-model:open="stale" :dismissible="false" :title="t('documentation.stale.title')" :description="t('documentation.stale.body')">
      <template #body>
        <div class="flex flex-col gap-3" data-testid="stale-dialog">
          <p>{{ t('documentation.stale.body') }}</p>
          <div class="flex justify-end">
            <UButton :label="t('documentation.stale.reload')" data-testid="stale-reload" @click="reload" />
          </div>
        </div>
      </template>
    </UModal>
  </div>
</template>
