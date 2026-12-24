<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, shallowRef, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRoute, useRouter } from 'vue-router'
import type { Diagram } from '../api/diagrams'
import { fetchDiagramView, type DiagramView } from '../api/diagramView'
import { rateLimitMessage, RequestRejected } from '../../../shared/api/problem'
import { createCollaborationSession, type CollaborationSession } from '../collab/session'
import DiagramCanvas from '../components/DiagramCanvas.vue'
import DiagramDelete from '../components/DiagramDelete.vue'
import DiagramForm from '../components/DiagramForm.vue'
import DiagramHistoryPanel from '../components/DiagramHistoryPanel.vue'
import DiagramRestoreDialog from '../components/DiagramRestoreDialog.vue'
import DiagramComparisonMarks from '../comparison/DiagramComparisonMarks.vue'
import DiagramComparisonPanel from '../comparison/DiagramComparisonPanel.vue'
import { itemsOf, type Item } from '../comparison/comparisonModel'
import { compareState, type DiagramComparison, type StateRef } from '../api/diagramCheckpoints'
import DiagramParticipants from '../components/DiagramParticipants.vue'
import ThreadPanel from '../threads/ThreadPanel.vue'
import type { ThreadAnchor } from '../threads/threadApi'
import { createThreadState } from '../threads/threadState'
import PlaceInNavigation from '../../../shared/components/PlaceInNavigation.vue'
import { currentLanguage } from '../../../i18n'
import { refreshSession, session } from '../../../shared/state/session'
import { usePageInView } from '../../../shared/workspace/inView'
import { onObjectSaved } from '../../../shared/editing/objectSaved'
import { usePageTitle } from '../../../shared/workspace/pageTitle'
import { useUnsavedInputs } from '../../../shared/workspace/unsaved'

// One diagram (UC-10, US-074; design D6 of us-074-diagrams and us-074-diagram-canvas): name,
// description and viewpoint, and the canvas with its shapes (SCR-021). Leaving the page with unsaved
// changes of the layout asks first.
// `startSession` opens the collaboration session (US-161, design D7 of us-161-collaboration-presence); a story or a spec passes its own.
const props = defineProps<{ id: string; fetchFn?: typeof fetch; startSession?: (diagramId: string) => CollaborationSession }>()
const router = useRouter()
const route = useRoute()
const { t } = useI18n()

const diagram = ref<Diagram>()
// the properties panel renamed this diagram: the page that holds the version the save started from takes name, description and the new
// version over and keeps its unsaved shapes, as after its own form (US-174, design D8)
const offSaved = onObjectSaved((saved) => {
  if (saved.kind === 'diagram' && saved.id === props.id && diagram.value?.version === saved.from) {
    diagram.value = { ...diagram.value, name: saved.name, description: saved.description, version: saved.to }
  }
})
onBeforeUnmount(offSaved)
const view = ref<DiagramView>()
/** the inputs of incomplete entities that were not stored: the only changes a leave can lose (design D11 of us-162-diagram-co-editing) */
const pendingEntries = ref<string[]>([])
const dirty = computed(() => pendingEntries.value.length > 0)
const loaded = ref(false)
const failure = ref<string>()
const renaming = ref(false)
const showHistory = ref(false)
const deleting = ref(false)

// the comparison of a state with the current state and the restore of a state (US-166, design D5 and D6 of us-166-diagram-checkpoints)
const canvas = ref<InstanceType<typeof DiagramCanvas>>()
const comparing = ref<{ state: StateRef; name: string; seq: number }>()
const comparison = ref<DiagramComparison>()
const comparisonItems = computed<Item[]>(() => {
  if (!comparison.value) return []
  const boxes = new Map((view.value?.shapes ?? []).map((shape) => [shape.entity.id, { x: shape.x, y: shape.y, width: shape.width, height: shape.height }]))
  return itemsOf(comparison.value, (id) => boxes.get(id))
})
const chosen = ref<string>()
const compareNotice = ref<string>()
const compareFailure = ref<string>()
const restoring = ref<{ state: StateRef; name: string }>()
const restoreOpen = ref(false)

async function startCompare(state: StateRef, name: string) {
  compareFailure.value = undefined
  compareNotice.value = undefined
  const seq = collaboration.value?.state.operationSeq ?? 0
  try {
    const outcome = await compareState(props.id, state, props.fetchFn)
    if (!outcome.ok) {
      const type = outcome.rejection.problemType
      compareFailure.value =
        type === 'comparison-too-large' ? t('comparison.tooLarge') : type === 'state-not-reconstructable' ? t('comparison.notReconstructable') : outcome.rejection.status === 403 ? t('comparison.forbidden') : (rateLimitMessage(outcome.rejection) ?? t('comparison.failed'))
      return
    }
    comparison.value = outcome.value
    comparing.value = { state, name, seq }
    chosen.value = undefined
  } catch {
    compareFailure.value = t('comparison.failed')
  }
}

function endComparison(notice?: string) {
  comparing.value = undefined
  comparison.value = undefined
  chosen.value = undefined
  compareNotice.value = notice
}

function choose(item: Item) {
  chosen.value = item.key
  if (item.box) canvas.value?.centreOn(item.box)
}

function askRestore(state: StateRef, name: string) {
  restoring.value = { state, name }
  restoreOpen.value = true
}


const granted = computed(() => (session.me?.permissions ?? []).map((entry) => entry.permission))
const canRead = computed(() => granted.value.includes('entity:read'))
const canWrite = computed(() => granted.value.includes('entity:write'))
// deleting an entity from the repository on the canvas (REQ-146; design D6 of s17-entity-delete)
const canDelete = computed(() => granted.value.includes('entity:delete'))
// placing the diagram in the navigation tree needs viewpoint:manage and entity:read (US-095; design D5 of us-074-diagrams)
const canPlace = computed(() => granted.value.includes('viewpoint:manage') && granted.value.includes('entity:read'))

// the live session of the diagram: participants, pointers and selections of the others
const collaboration = shallowRef<CollaborationSession>()

// the comment threads (US-165, design D3 and D7 of us-165-diagram-notes-and-threads): the summaries follow the `thread` messages of the session
const threads = createThreadState(props.id, props.fetchFn)
const panelOpen = ref(false)
const newAnchor = ref<ThreadAnchor>()
const online = computed(() => collaboration.value?.state.status === 'live')
const selfId = computed(() => (session.me?.principal.principalType === 'person' ? (session.me.principal.id ?? undefined) : undefined))

let unmounted = false
function startCollaboration() {
  // the page may be gone before its first read has answered: a session joined now would never be left
  if (unmounted) return
  collaboration.value ??= props.startSession ? props.startSession(props.id) : createCollaborationSession({ diagramId: props.id, fetchFn: props.fetchFn })
  collaboration.value.handlers.thread = (message) => threads.handle(message)
  // a page that left the view while it loaded schedules its pause now that it has a session
  schedulePause()
}

/** The thread of the query `thread` (a link of a notification) opens in the panel. */
async function openQueried() {
  const id = typeof route.query.thread === 'string' ? route.query.thread : undefined
  if (!id) return
  panelOpen.value = true
  await threads.openThread(id)
}

function commentAt(anchor: ThreadAnchor) {
  newAnchor.value = anchor
  threads.close()
  panelOpen.value = true
}

async function openThread(id: string) {
  newAnchor.value = undefined
  panelOpen.value = true
  await threads.openThread(id)
}

function closePanel() {
  panelOpen.value = false
  newAnchor.value = undefined
  threads.close()
}

// after a reconnect the threads are read again: messages in between were missed
watch(
  () => collaboration.value?.state.status,
  (status, before) => {
    if (status === 'live' && before !== undefined && before !== 'live') void threads.load()
  },
)
watch(() => route.query.thread, () => void openQueried())

// another person's change, or a restore, ends the comparison: it shows a state that is no longer the current one
watch(
  () => collaboration.value?.state.operationSeq,
  (seq) => {
    if (comparing.value && seq !== undefined && seq > comparing.value.seq) endComparison(t('comparison.changedAgain'))
  },
)
// after a restore the threads are read again: the restore moved or detached some of them
watch(
  () => collaboration.value?.state.lastRestore,
  (restored) => {
    if (restored) void threads.load()
  },
)

async function load() {
  try {
    const read = await fetchDiagramView(props.id, props.fetchFn)
    view.value = read
    diagram.value = view.value?.diagram
    failure.value = undefined
    if (diagram.value) {
      startCollaboration()
      collaboration.value?.viewRead(read?.operationSeq ?? 0)
      await threads.load()
      await openQueried()
    }
  } catch (error) {
    failure.value = rateLimitMessage(error instanceof RequestRejected ? error.rejection : undefined) ?? t('diagrams.loadFailed')
  } finally {
    loaded.value = true
  }
}

// the tab asks before it closes and the browser before the page unloads (design D6 of us-173-work-area-tabs); no `save`, because required values are missing
useUnsavedInputs({ dirty: () => dirty.value, names: () => pendingEntries.value })
usePageTitle(() => diagram.value?.name)

// A page out of view for 60 s leaves the session, unless a change is on its way or kept offline, an input is pending or the
// properties panel shows its canvas (design D7); it joins again when shown, and one read follows when operations were missed.
const inView = usePageInView()
const PAUSE_AFTER_MS = 60_000
let pauseTimer: ReturnType<typeof setTimeout> | undefined
let pauseCheck: ReturnType<typeof setInterval> | undefined
function canPause(): boolean {
  return !dirty.value && !canvas.value?.ownsPanels?.() && !(collaboration.value?.holdsChanges?.() ?? false)
}
function stopPauseTimers() {
  clearTimeout(pauseTimer)
  clearInterval(pauseCheck)
  pauseTimer = undefined
  pauseCheck = undefined
}
function schedulePause() {
  stopPauseTimers()
  if (inView.value || !collaboration.value) return
  pauseTimer = setTimeout(() => {
    pauseTimer = undefined
    if (canPause()) return void collaboration.value?.pause?.()
    // the conditions are checked again until the last of them ends
    pauseCheck = setInterval(() => {
      if (inView.value) return stopPauseTimers()
      if (canPause()) {
        stopPauseTimers()
        collaboration.value?.pause?.()
      }
    }, 1000)
  }, PAUSE_AFTER_MS)
}
watch(inView, (shownNow) => {
  stopPauseTimers()
  if (shownNow) collaboration.value?.resume?.()
  else schedulePause()
})

onBeforeUnmount(() => {
  unmounted = true
  stopPauseTimers()
  collaboration.value?.close()
})

onMounted(async () => {
  await refreshSession(props.fetchFn)
  if (canRead.value) {
    await load()
  } else {
    loaded.value = true
  }
})

function shown(at: string): string {
  return new Date(at).toLocaleString(currentLanguage(), { dateStyle: 'medium', timeStyle: 'short' })
}

async function renamed(updated: Diagram) {
  renaming.value = false
  diagram.value = updated
}

function pendingChanged(_count: number, entries: string[]) {
  pendingEntries.value = entries
}

function saved(next: DiagramView) {
  view.value = next
  diagram.value = next.diagram
}

async function removed() {
  pendingEntries.value = []
  await router.replace('/diagrams')
}
</script>

<template>
  <div class="flex min-h-full flex-col gap-6 p-4 @xl:p-8">
    <RouterLink to="/diagrams" class="text-sm text-muted hover:underline" data-testid="diagram-back">{{ t('diagrams.back') }}</RouterLink>

    <UAlert
      v-if="session.loaded && !session.me"
      data-testid="not-logged-in"
      color="neutral"
      variant="subtle"
      :description="t('profile.notLoggedIn')"
      :actions="[{ label: t('login.submit'), to: '/login' }]"
    />
    <UAlert v-else-if="session.me && !canRead" data-testid="no-diagram-access" color="neutral" variant="subtle" :description="t('diagrams.noAccess')" />
    <UAlert v-if="failure" data-testid="diagram-load-failure" color="error" variant="subtle" :description="failure" />
    <UAlert v-else-if="loaded && canRead && !diagram" data-testid="diagram-not-found" color="neutral" variant="subtle" :description="t('diagrams.gone')" />

    <template v-if="diagram">
      <div class="flex flex-wrap items-center gap-3">
        <h1 data-testid="diagram-title" class="text-2xl font-semibold text-highlighted">{{ diagram.name }}</h1>
        <div class="ms-auto flex flex-wrap items-center gap-2">
          <DiagramParticipants v-if="collaboration" :participants="collaboration.state.participants" :status="collaboration.state.status" :offline="collaboration.state.offlineEditing" />
          <PlaceInNavigation
            v-if="canPlace"
            :placement="{ itemType: 'diagram', referenceId: diagram.id, name: diagram.name }"
            :fetch-fn="fetchFn"
          />
          <UButton data-testid="diagram-history-toggle" color="neutral" variant="outline" icon="i-lucide-history" :aria-expanded="showHistory" :label="t('diagrams.history')" @click="showHistory = !showHistory" />
          <template v-if="canWrite">
            <UButton data-testid="diagram-rename" color="neutral" variant="outline" icon="i-lucide-pencil" :label="t('diagrams.renameAction')" @click="renaming = true" />
            <UButton data-testid="diagram-delete" color="error" variant="outline" icon="i-lucide-trash-2" :label="t('diagrams.delete')" @click="deleting = true" />
          </template>
        </div>
      </div>
      <dl class="grid grid-cols-[max-content_1fr] gap-x-6 gap-y-2 text-sm">
        <dt class="text-muted">{{ t('diagrams.viewpoint') }}</dt>
        <dd data-testid="diagram-viewpoint-name">
          {{ diagram.viewpoint.name }}
          <UBadge color="neutral" variant="outline" :label="diagram.viewpoint.notation" />
        </dd>
        <dt class="text-muted">{{ t('diagrams.description') }}</dt>
        <dd data-testid="diagram-description-text">{{ diagram.description || t('diagrams.noDescription') }}</dd>
        <dt class="text-muted">{{ t('diagrams.createdBy') }}</dt>
        <dd>{{ diagram.createdBy.displayName }}</dd>
        <dt class="text-muted">{{ t('diagrams.lastChange') }}</dt>
        <dd>{{ shown(diagram.updatedAt) }}</dd>
      </dl>
      <UAlert v-if="compareFailure" color="error" variant="subtle" :description="compareFailure" data-testid="comparison-failure" />
      <UAlert v-if="compareNotice && !comparing" color="warning" variant="subtle" :description="compareNotice" data-testid="comparison-ended" />
      <DiagramHistoryPanel v-if="showHistory" :diagram-id="diagram.id" :can-write="canWrite" :fetch-fn="fetchFn" @compare="startCompare" @restore="askRestore" />
      <div v-if="view" class="flex flex-1 flex-col gap-4 @3xl:flex-row">
      <DiagramCanvas
        ref="canvas"
        class="min-w-0 flex-1 @3xl:self-stretch"
        :view="view"
        :version="diagram.version"
        :interactive="!comparing"
        :stencils="canWrite && !comparing"
        :editable="!comparing && canWrite && (collaboration ? (collaboration.state.canEdit && collaboration.state.status === 'live') || collaboration.state.offlineEditing : true)"
        :can-delete="canDelete"
        :fetch-fn="fetchFn"
        :presence="collaboration"
        :threads="threads"
        :open-thread-id="threads.open.value?.summary.id"
        panels-in-properties
        @saved="saved"
        @reload="load"
        @pending="pendingChanged"
        @comment-at="commentAt"
        @open-thread="openThread"
      >
        <template #overlay="{ viewport }">
          <DiagramComparisonMarks v-if="comparing" :items="comparisonItems" :viewport="viewport" :selected="chosen" />
        </template>
      </DiagramCanvas>
      <DiagramComparisonPanel v-if="comparing && comparison" :title="comparing.name" :count="comparison.differenceCount" :items="comparisonItems" :selected="chosen" :notice="compareNotice" @choose="choose" @close="endComparison()" />
      <ThreadPanel v-if="panelOpen" :diagram-id="diagram.id" :state="threads" :fetch-fn="fetchFn" :online="online" :self-id="selfId" :new-anchor="newAnchor" @close="closePanel" @new-done="newAnchor = undefined" @new-cancel="newAnchor = undefined" />
      </div>
    </template>

    <UModal v-model:open="renaming" :title="t('diagrams.renameTitle')">
      <template #body>
        <DiagramForm v-if="renaming && diagram" :diagram="diagram" :fetch-fn="fetchFn" @saved="renamed" @cancel="renaming = false" />
      </template>
    </UModal>
    <DiagramRestoreDialog v-model:open="restoreOpen" :diagram-id="id" :state="restoring?.state" :name="restoring?.name ?? ''" :fetch-fn="fetchFn" @restored="endComparison()" />
    <DiagramDelete v-model:open="deleting" :diagram="diagram" :fetch-fn="fetchFn" @done="removed" @stale="load" />
  </div>
</template>
