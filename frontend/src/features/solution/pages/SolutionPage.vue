<script setup lang="ts">
import { computed, nextTick, onMounted, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { rejectsCursor } from '../../../shared/api/cursors'
import { fetchPlateaus, type Plateau } from '../api/plateaus'
import { rateLimitMessage, RequestRejected } from '../../../shared/api/problem'
import { currentOffline, knownSolutions, mayKeep, notifySaved, readAhead } from '../offline/host'
import { failedOffline, keepsOffline } from '../offline/detect'
import { keepChange, keepProblem, keptFor } from '../offline/keeping'
import type { KeptChange } from '../offline/changes'
import { mergeStatus } from '../offline/runner'
import SolutionNotApplied from '../components/SolutionNotApplied.vue'
import {
  createSolutionDelta,
  fetchSolutionDelta,
  fetchGoLivePreview,
  fetchSolution,
  fetchSolutionDeltas,
  fetchSolutionOpenIssues,
  goLiveSolution,
  type Solution,
  type SolutionDelta,
  type SolutionGoLivePreview,
  type SolutionLandscapeEntry,
  type SolutionOpenIssue,
} from '../api/solutions'
import PlaceInNavigation from '../../../shared/components/PlaceInNavigation.vue'
import OpenIssuesDialog from '../components/OpenIssuesDialog.vue'
import DeltaMergeDialog from '../components/DeltaMergeDialog.vue'
import SolutionBaseline from '../components/SolutionBaseline.vue'
import SolutionDocumentation from '../components/SolutionDocumentation.vue'
import SolutionDeltas from '../components/SolutionDeltas.vue'
import SolutionDeltaDialog from '../components/SolutionDeltaDialog.vue'
import SolutionModifyDialog from '../components/SolutionModifyDialog.vue'
import { currentLanguage } from '../../../i18n'
import { endIssue, jumpState } from '../../../shared/state/jump'
import { refreshSession, session } from '../../../shared/state/session'
import { backgroundFetch } from '../../../shared/live/backgroundFetch'
import { changedKeys, useLiveHighlight } from '../../../shared/live/highlight'
import LiveStatus from '../../../shared/live/LiveStatus.vue'
import { readAgain } from '../../../shared/live/readAgain'
import { RetryLater, useLiveView } from '../../../shared/live/useLiveView'
import { useIds } from '../../../shared/workspace/ids'
import { usePageTitle } from '../../../shared/workspace/pageTitle'

// SCR-061 "Solution" (UC-05, US-038, US-039): name, status, owner, creation time and the
// architecture vision of one solution (design D4 of us-038-create-solution), and its baseline
// (design D5 of us-039-solution-baseline), and its entity deltas (US-040, US-042; design D9 of
// us-040-entity-deltas): the area "Changes" and "Retire" in the baseline, for solution:write while
// the solution is not completed; "Modify" in the baseline and "Edit" in the list open the dialog
// "Modify entity" (US-041; design D6 of us-041-modified-delta). The deltas load page by page
// ("Load more"); after a write, the first page and the baseline load again, whose entries carry
// the type of their delta (design D0 of us-043-diff-view). The header warns when changes concern
// other active solutions, and saving a delta that conflicts names them in a notice above the list
// until it is closed (US-044; design D4 of us-044-conflict-warning). "Go live" (US-152; design D6
// of us-152-solution-go-live) loads the preview: with field conflicts it opens the merge dialog
// SCR-063 first, then the confirmation with the counts; after the go-live the page shows the
// status `implemented` and the open issues. The area "Documentation" (US-158; design D8 of
// us-071-solution-documentation) lists the solution documents; the confirmation of the go-live
// counts the documents taken over, and documentation conflicts block it with "Resolve", which
// opens the merge window SCR-070.
const props = defineProps<{ id: string; fetchFn?: typeof fetch }>()
const { t } = useI18n()
const ids = useIds(['go-live-blocked'])

const solution = ref<Solution>()
// the tab is named after the solution (US-173, design D3)
usePageTitle(() => solution.value?.name)
// the plateaus of a solution in plateau mode, for the header and the basis of the baseline (us-084 D8)
const plateaus = ref<Plateau[]>([])
const fromPlateau = computed(() => plateaus.value.find((plateau) => plateau.id === solution.value?.fromPlateauId))
const toPlateau = computed(() => plateaus.value.find((plateau) => plateau.id === solution.value?.toPlateauId))
const basis = computed(() => {
  if (!solution.value?.toPlateauId) return undefined
  if (toPlateau.value?.basis === 'predecessor') return t('solutions.plateaus.basisPredecessor', { name: fromPlateau.value?.name ?? '' })
  return toPlateau.value ? t('solutions.plateaus.basisCatalog') : undefined
})
const loaded = ref(false)
const notFound = ref(false)
const failure = ref<string>()

const DELTA_PAGE_SIZE = 50

const deltas = ref<SolutionDelta[]>([])
const deltaTotal = ref(0)
const conflicted = ref(0)
// the delta just saved whose entity other active solutions change too
const savedConflict = ref<SolutionDelta>()
const deltaPage = ref(0)
const deltaCursor = ref<string | null>(null)
const loadingMore = ref(false)
const baselineKey = ref(0)
const documentationKey = ref(0)
const deltasFailure = ref<string>()
const completed = ref(false)
const preview = ref<SolutionGoLivePreview>()
const merging = ref(false)
const confirming = ref(false)
const goingLive = ref(false)
const goLiveFailure = ref<string>()
const openIssues = ref<SolutionOpenIssue[]>([])
const wentLive = ref(false)

const canRead = computed(() => (session.me?.permissions ?? []).some((entry) => entry.permission === 'entity:read'))
// placing the solution in the navigation tree needs viewpoint:manage and entity:read (US-097; design D7 of us-095)
const canPlace = computed(() => {
  const granted = (session.me?.permissions ?? []).map((entry) => entry.permission)
  return granted.includes('viewpoint:manage') && granted.includes('entity:read')
})
// resolving open issues needs solution:write or entity:write (US-153; owner decision 2026-11-17)
const canResolve = computed(() =>
  (session.me?.permissions ?? []).some((entry) => entry.permission === 'solution:write' || entry.permission === 'entity:write'),
)
const resolving = ref(false)
const pendingIssues = computed(() => openIssues.value.filter((issue) => issue.status === 'open'))

// values only a snapshot keeps are shown once in the merge dialog; "Resolve later" goes live
const snapshotsReviewed = ref(false)
const canWrite = computed(
  () =>
    (session.me?.permissions ?? []).some((entry) => entry.permission === 'solution:write') &&
    !completed.value &&
    solution.value !== undefined &&
    solution.value.status !== 'implemented' &&
    solution.value.status !== 'archived',
)
// the entity the dialog "Modify entity" is open for, with the delta it edits
const modifying = ref<{ entityId: number; delta?: SolutionDelta; entry?: KeptChange }>()
/** The delta `new` the dialog "Edit proposed entity" edits (US-177). */
const proposing = ref<SolutionDelta>()
/** The entry of "Changes not applied" a proposal is edited for (US-169, design D5). */
const proposingEntry = ref<KeptChange>()
/** The changes of this solution kept on the device or not applied (US-169): "Go live" waits for the kept ones. */
const keptCount = computed(() => (currentOffline()?.changesOf(props.id) ?? []).filter((change) => change.state === 'kept').length)
const notAppliedCount = computed(() => (currentOffline()?.changesOf(props.id) ?? []).filter((change) => change.state === 'not-applied').length)
const goLiveBlocked = computed(() => keptCount.value > 0 || mergeStatus.merging)
// The page follows the changes of others (US-168, design D5): a hint naming the solution or an entity it shows, e.g. after the go-live of
// another solution. Not while a dialog is open or a go-live runs; one read follows. As many deltas as shown are read again.
const liveKey = ref(0)
const baselineIds = ref<number[]>([])
const highlight = useLiveHighlight()
// a read or write of the person counts more than a background read that started before
let deltaReads = 0
const fingerprints = (items: SolutionDelta[]) => new Map(items.map((delta) => [delta.id, JSON.stringify([delta.version, delta.name, delta.entityDeleted, delta.conflicts])]))
useLiveView({
  concerns(event) {
    if (!canRead.value || !solution.value) return false
    if (event.type !== 'changes') return event.type === 'metamodel_updated' || event.type === 'access_changed'
    const shown = new Set([...baselineIds.value, ...deltas.value.flatMap((delta) => (delta.entityId === null ? [] : [delta.entityId]))])
    return event.all || event.solutions.includes(props.id) || event.entities.some((entity) => shown.has(entity.id))
  },
  async reload() {
    const fetchFn = backgroundFetch(props.fetchFn)
    const started = deltaReads
    try {
      const fresh = await fetchSolution(props.id, fetchFn)
      let warned = conflicted.value
      const list = await readAgain(deltas.value.length, async (page, cursor) => {
        const value = await fetchSolutionDeltas(props.id, page === 0 ? { pageSize: DELTA_PAGE_SIZE } : { page, pageSize: DELTA_PAGE_SIZE, cursor: cursor ?? undefined }, fetchFn)
        warned = value.conflicted
        return { ok: true as const, value }
      })
      if (!list.ok) throw new RetryLater(30_000)
      const issues = fresh.status === 'implemented' || fresh.openIssueCount > 0 ? await fetchSolutionOpenIssues(props.id, fetchFn) : []
      if (started !== deltaReads) return list.requests + 1
      const changed = changedKeys(fingerprints(deltas.value), fingerprints(list.items))
      const removed = deltas.value.filter((delta) => !list.items.some((item) => item.id === delta.id)).length
      solution.value = fresh
      openIssues.value = issues
      deltas.value = list.items
      deltaTotal.value = list.total ?? list.items.length
      conflicted.value = warned
      deltaPage.value = list.page
      deltaCursor.value = list.next ?? null
      deltasFailure.value = undefined
      highlight.mark(changed)
      const count = changed.length + removed
      if (count > 0) highlight.announce(t('live.updated', { count }, count))
      liveKey.value += 1
      return list.requests + 3
    } catch (error) {
      throw error instanceof RequestRejected && error.rejection.status === 429 ? new RetryLater((error.rejection.retryAfterSeconds ?? 30) * 1000) : error
    }
  },
  busy: () => modifying.value !== undefined || proposing.value !== undefined || proposingEntry.value !== undefined || merging.value || confirming.value || goingLive.value || resolving.value || loadingMore.value,
})
const modifyOpen = computed({
  get: () => modifying.value !== undefined,
  set: (open: boolean) => {
    if (!open) modifying.value = undefined
  },
})

const proposeOpen = computed({
  get: () => proposing.value !== undefined || proposingEntry.value !== undefined,
  set: (open: boolean) => {
    if (!open) {
      proposing.value = undefined
      proposingEntry.value = undefined
    }
  },
})

/** The edit action of a delta: a modification opens "Modify entity", a proposed entity "Edit proposed entity". */
function onEdit(delta: SolutionDelta) {
  if (delta.deltaType === 'new') proposing.value = delta
  else modifying.value = { entityId: delta.entityId!, delta }
}

/** "Reload" of the stale-version notice of the dialog: it closes and the deltas are read again (ADR-052). */
async function onModifyReload() {
  modifying.value = undefined
  proposing.value = undefined
  await onChanged()
}

/** An entry of "Changes not applied" was edited and saved: it is replaced by the saved change. */
async function discardEditedEntry() {
  const entry = modifying.value?.entry ?? proposingEntry.value
  if (entry) await currentOffline()?.discard(props.id, entry.id)
}

/** The dialog kept the change on the device (US-169): nothing is read again, the list shows it as not transferred. */
function onKept() {
  modifying.value = undefined
  proposing.value = undefined
  proposingEntry.value = undefined
  deltasFailure.value = undefined
}

/** "Edit" of an entry of "Changes not applied", or of a kept change without a delta: the dialog opens with the own values (design D5). */
async function onEditEntry(entry: KeptChange) {
  if (entry.action === 'propose') {
    proposingEntry.value = entry
    return
  }
  let delta = deltas.value.find((candidate) => candidate.id === entry.deltaId)
  if (!delta && entry.deltaId) {
    const read = await fetchSolutionDelta(props.id, entry.deltaId, props.fetchFn).catch(() => undefined)
    if (read?.ok) delta = read.value
  }
  if (entry.action === 'edit-proposal') {
    if (!delta) {
      deltasFailure.value = t('solutions.offline.needsConnection')
      return
    }
    proposing.value = delta
    proposingEntry.value = entry
  } else if (entry.entityId !== undefined) modifying.value = { entityId: entry.entityId, delta, entry }
}

async function onModified(delta: SolutionDelta) {
  await discardEditedEntry()
  modifying.value = undefined
  proposing.value = undefined
  proposingEntry.value = undefined
  deltasFailure.value = undefined
  await onChanged(delta)
}

/**
 * After a write: the first page of the deltas and the shown page of the baseline load again; a
 * saved delta with conflicts is named in the notice.
 */
async function onChanged(delta?: SolutionDelta) {
  savedConflict.value = delta && delta.conflicts.length > 0 ? delta : undefined
  baselineKey.value += 1
  // a save went through: the connection is there, so the kept changes are tried (US-169, design D4)
  if (delta) notifySaved()
  await loadDeltas()
}

const savedConflictText = computed(() =>
  savedConflict.value
    ? t('solutions.conflicts.saved', {
        name: savedConflict.value.name,
        solutions: savedConflict.value.conflicts.map((conflict) => conflict.solutionName).join(', '),
      })
    : '',
)

async function loadDeltas() {
  deltaReads += 1
  try {
    const first = await fetchSolutionDeltas(props.id, { pageSize: DELTA_PAGE_SIZE }, props.fetchFn)
    deltas.value = first.items
    deltaTotal.value = first.page.totalElements
    conflicted.value = first.conflicted
    deltaPage.value = 0
    deltaCursor.value = first.nextCursor
    deltasFailure.value = undefined
  } catch (error) {
    const rejection = error instanceof RequestRejected ? error.rejection : undefined
    deltasFailure.value = rateLimitMessage(rejection) ?? t('solutions.deltas.loadFailed')
  }
}

async function loadMore() {
  if (!deltaCursor.value) return
  deltaReads += 1
  loadingMore.value = true
  const page = deltaPage.value + 1
  try {
    let next
    try {
      next = await fetchSolutionDeltas(props.id, { page, pageSize: DELTA_PAGE_SIZE, cursor: deltaCursor.value }, props.fetchFn)
    } catch (error) {
      // the cursor is no longer valid, e.g. after a restart of the backend: the page number applies
      if (!(error instanceof RequestRejected && rejectsCursor(error.rejection))) throw error
      next = await fetchSolutionDeltas(props.id, { page, pageSize: DELTA_PAGE_SIZE }, props.fetchFn)
    }
    const known = new Set(deltas.value.map((delta) => delta.id))
    deltas.value = [...deltas.value, ...next.items.filter((delta) => !known.has(delta.id))]
    deltaTotal.value = next.page.totalElements
    conflicted.value = next.conflicted
    deltaPage.value = page
    deltaCursor.value = next.nextCursor
    deltasFailure.value = undefined
  } catch (error) {
    const rejection = error instanceof RequestRejected ? error.rejection : undefined
    deltasFailure.value = rateLimitMessage(rejection) ?? t('solutions.deltas.loadFailed')
  } finally {
    loadingMore.value = false
  }
}

async function retire(entry: SolutionLandscapeEntry) {
  try {
    const outcome = await createSolutionDelta(props.id, { deltaType: 'retiring', entityId: entry.id! }, props.fetchFn)
    if (outcome.ok) {
      deltasFailure.value = undefined
      await onChanged(outcome.value)
    } else if (outcome.rejection.status === 409) {
      onCompleted()
    } else if (keepsOffline(outcome.rejection)) {
      await keepRetirement(entry)
    } else {
      deltasFailure.value = rateLimitMessage(outcome.rejection) ?? outcome.rejection.detail ?? t('solutions.deltas.createFailed')
    }
  } catch (error) {
    if (failedOffline(error)) await keepRetirement(entry)
    else deltasFailure.value = t('common.backendUnreachable')
  }
}

/** No answer of the application, or the session ended: the retirement is kept on the device (US-169, design D1). */
async function keepRetirement(entry: SolutionLandscapeEntry) {
  if (keptFor(props.id, { entityId: entry.id })) return
  const outcome = await keepChange(props.id, { action: 'retire', entityId: entry.id!, name: entry.name, metatypeId: entry.metatypeId, metatypeName: entry.metatypeName, base: {}, own: {}, labels: {} })
  deltasFailure.value = outcome === undefined ? t('common.backendUnreachable') : keepProblem(outcome)
}

/** Loads the preview; field conflicts open the merge dialog, otherwise the confirmation. */
async function startGoLive() {
  goLiveFailure.value = undefined
  try {
    preview.value = await fetchGoLivePreview(props.id, props.fetchFn)
  } catch (error) {
    const rejection = error instanceof RequestRejected ? error.rejection : undefined
    if (rejection?.status === 409) {
      onCompleted()
    } else {
      goLiveFailure.value = rateLimitMessage(rejection) ?? t('solutions.goLive.failed')
    }
    return
  }
  const fieldConflicts = preview.value.conflicts.filter((conflict) => conflict.kind !== 'not-in-metamodel')
  const snapshotValues = preview.value.conflicts.length - fieldConflicts.length
  if (fieldConflicts.length > 0 || (snapshotValues > 0 && !snapshotsReviewed.value)) {
    merging.value = true
  } else {
    confirming.value = true
  }
}

async function onMerged() {
  merging.value = false
  snapshotsReviewed.value = true
  await loadDeltas()
  await startGoLive()
}

async function confirmGoLive() {
  goingLive.value = true
  goLiveFailure.value = undefined
  try {
    const outcome = await goLiveSolution(props.id, props.fetchFn)
    if (outcome.ok) {
      confirming.value = false
      wentLive.value = true
      openIssues.value = outcome.value.openIssues
      solution.value = await fetchSolution(props.id, props.fetchFn)
      baselineKey.value += 1
      documentationKey.value += 1
      await loadDeltas()
    } else if (outcome.rejection.problemType === 'merge-required') {
      confirming.value = false
      await startGoLive()
    } else if (outcome.rejection.problemType === 'solution-completed') {
      confirming.value = false
      onCompleted()
    } else {
      goLiveFailure.value =
        rateLimitMessage(outcome.rejection) ??
        (outcome.rejection.problemType === 'entity-deleted'
          ? t('solutions.goLive.entityDeleted')
          : outcome.rejection.problemType === 'entity-blocked'
            ? t('solutions.goLive.entityBlocked')
            : t('solutions.goLive.failed'))
    }
  } finally {
    goingLive.value = false
  }
}

async function onIssuesResolved(issues: SolutionOpenIssue[]) {
  resolving.value = false
  openIssues.value = issues
  solution.value = await fetchSolution(props.id, props.fetchFn)
}

function onCompleted() {
  completed.value = true
  deltasFailure.value = t('solutions.deltas.completed')
}

onMounted(async () => {
  await refreshSession(props.fetchFn)
  if (!canRead.value) {
    loaded.value = true
    return
  }
  try {
    solution.value = await fetchSolution(props.id, props.fetchFn)
    knownSolutions[props.id] = { name: solution.value.name, completed: solution.value.status === 'implemented' || solution.value.status === 'archived' }
    // the kept changes of this solution are read once; the metatypes the dialogs need are read ahead (US-169, design D2 and D3)
    if (mayKeep()) void currentOffline()?.load(props.id)
    if (solution.value.toPlateauId) {
      // without a permission to read plateaus, the header names the mode only
      plateaus.value = await fetchPlateaus(props.fetchFn).catch(() => [])
    }
    await loadDeltas()
    void readAhead([...new Set(deltas.value.map((delta) => delta.metatypeId))], props.fetchFn)
    if (solution.value.status === 'implemented' || solution.value.openIssueCount > 0) {
      openIssues.value = await fetchSolutionOpenIssues(props.id, props.fetchFn)
    }
  } catch (error) {
    const rejection = error instanceof RequestRejected ? error.rejection : undefined
    if (rejection?.status === 404) {
      notFound.value = true
    } else {
      failure.value = rateLimitMessage(rejection) ?? t('solutions.loadOneFailed')
    }
  } finally {
    loaded.value = true
  }
})

const deletedDeltas = computed(() => deltas.value.filter((delta) => delta.entityDeleted).length)

const createdAt = computed(() =>
  solution.value ? new Date(solution.value.createdAt).toLocaleString(currentLanguage(), { dateStyle: 'medium', timeStyle: 'short' }) : '',
)

// The jump from the message log to an open issue of this solution (US-172, design D8 of us-172-message-log): with permission to resolve
// the dialog opens with the cursor in the input of the issue; without, or when the issue is not pending any more, the page shows the list
// of open issues and focuses the row of the issue, which shows its state. The request is one-time and held in memory, not in the address.
const focusIssue = ref<string>()
const issueRows = new Map<string, HTMLElement>()
function rememberIssueRow(id: string, element: unknown) {
  if (element instanceof HTMLElement) issueRows.set(id, element)
  else issueRows.delete(id)
}
async function fulfilIssueRequest() {
  const request = jumpState.issue
  if (!request || request.solutionId !== props.id || !solution.value || solution.value.id !== props.id) return
  // the issues are read together with the solution; before that the request waits
  if (!loaded.value) return
  endIssue(request.token)
  const pending = pendingIssues.value.some((issue) => issue.id === request.issueId)
  if (canResolve.value && pending) {
    focusIssue.value = request.issueId
    resolving.value = true
    return
  }
  await nextTick()
  issueRows.get(request.issueId)?.focus()
}
watch(() => [jumpState.issue, solution.value, openIssues.value, loaded.value] as const, () => void fulfilIssueRequest(), { immediate: true, flush: 'post' })
</script>

<template>
  <div class="mx-auto flex w-full max-w-3xl flex-col gap-6 p-8 @5xl:max-w-7xl">
    <RouterLink to="/solutions" data-testid="solution-back" class="text-sm text-muted hover:text-default">
      ← {{ t('solutions.title') }}
    </RouterLink>

    <UAlert
      v-if="session.me && !canRead"
      data-testid="solutions-no-access"
      color="neutral"
      variant="subtle"
      :description="t('solutions.noAccess')"
    />
    <UAlert v-if="failure" data-testid="solution-failure" color="error" variant="subtle" :description="failure" />
    <UEmpty
      v-if="notFound"
      data-testid="solution-not-found"
      icon="i-lucide-search-x"
      :title="t('solutions.notFound')"
      :description="t('solutions.notFoundHint')"
    />

    <template v-if="solution">
      <LiveStatus :announcement="highlight.announcement.value" />
      <div class="flex flex-wrap items-center gap-3">
        <h1 data-testid="solution-title" class="text-2xl font-semibold text-highlighted">{{ solution.name }}</h1>
        <UBadge
          data-testid="solution-status"
          :color="solution.status === 'draft' ? 'neutral' : 'primary'"
          variant="subtle"
          :label="t(`solutions.status.${solution.status}`)"
        />
        <div class="ms-auto flex flex-wrap items-center gap-2">
        <PlaceInNavigation
          v-if="canPlace"
          :placement="{ itemType: 'solution', referenceId: solution.id, name: solution.name }"
          :fetch-fn="fetchFn"
        />
        <UButton
          v-if="canWrite && !solution.toPlateauId"
          data-testid="solution-go-live"
          icon="i-lucide-rocket"
          :disabled="goLiveBlocked"
          :aria-describedby="goLiveBlocked ? ids['go-live-blocked'] : undefined"
          :label="t('solutions.goLive.action')"
          @click="startGoLive"
        />
        <span v-if="canWrite && !solution.toPlateauId && goLiveBlocked" :id="ids['go-live-blocked']" class="text-sm text-muted" data-testid="solution-go-live-blocked">
          {{ t('solutions.offline.goLiveBlocked', { count: keptCount }, keptCount) }}
        </span>
        <!-- a solution of a plateau goes live with its plateau (US-157 AC3) -->
        <UButton
          v-if="solution.toPlateauId && solution.status !== 'implemented' && solution.status !== 'archived'"
          data-testid="solution-goes-live-with-plateau"
          to="/plateaus"
          color="neutral"
          variant="link"
          icon="i-lucide-layers"
          :label="toPlateau ? t('solutions.plateaus.goesLiveWith', { name: toPlateau.name }) : t('solutions.plateaus.goesLiveWithPlateau')"
        />
        </div>
      </div>
      <UAlert v-if="goLiveFailure" data-testid="go-live-failure" color="error" variant="subtle" :description="goLiveFailure" />
      <UAlert
        v-if="wentLive"
        data-testid="go-live-done"
        color="success"
        variant="subtle"
        icon="i-lucide-circle-check"
        :description="t('solutions.goLive.done')"
      />
      <section v-if="openIssues.length > 0" class="flex flex-col gap-2" data-testid="solution-open-issues">
        <div class="flex flex-wrap items-center justify-between gap-2">
          <h2 class="text-lg font-semibold text-highlighted">{{ t('solutions.goLive.openIssues.title', { n: pendingIssues.length }) }}</h2>
          <UButton
            v-if="canResolve && pendingIssues.length > 0"
            data-testid="open-issues-resolve"
            icon="i-lucide-wrench"
            :label="t('solutions.openIssues.action')"
            @click="resolving = true"
          />
        </div>
        <p class="text-sm text-muted">{{ t('solutions.goLive.openIssues.intro') }}</p>
        <ul class="flex flex-col gap-1 text-sm">
          <li v-for="issue in openIssues" :key="issue.id" :ref="(element) => rememberIssueRow(issue.id, element)" :data-testid="`open-issue-${issue.id}`" tabindex="-1" class="flex flex-wrap items-center gap-2 outline-none focus-visible:outline-2 focus-visible:outline-primary">
            <span class="font-medium text-highlighted">{{ issue.entityName }}</span>
            <span>{{ issue.label }}</span>
            <UBadge color="warning" variant="subtle" :label="t(`solutions.goLive.openIssues.kind.${issue.kind}`)" />
            <UBadge
              :data-testid="`open-issue-status-${issue.id}`"
              :color="issue.status === 'open' ? 'error' : 'success'"
              variant="outline"
              :label="
                issue.status === 'open' ? t('solutions.openIssues.status.open') : t(`solutions.openIssues.resolution.${issue.resolution}`)
              "
            />
          </li>
        </ul>
      </section>
      <dl class="grid grid-cols-[max-content_1fr] gap-x-6 gap-y-2 text-sm">
        <dt class="text-muted">{{ t('solutions.owner') }}</dt>
        <dd data-testid="solution-owner">{{ solution.ownerName }}</dd>
        <dt class="text-muted">{{ t('solutions.createdAt') }}</dt>
        <dd data-testid="solution-created">{{ createdAt }}</dd>
        <dt class="text-muted">{{ t('solutions.mode') }}</dt>
        <dd v-if="solution.toPlateauId" data-testid="solution-plateaus">
          {{
            fromPlateau && toPlateau
              ? t('solutions.plateaus.mode', { from: fromPlateau.name, to: toPlateau.name })
              : t('solutions.plateaus.modeOnly')
          }}
        </dd>
        <dd v-else>{{ t('solutions.projectMode') }}</dd>
      </dl>
      <UAlert
        v-if="deletedDeltas > 0"
        data-testid="solution-deletion-conflicts"
        color="error"
        variant="subtle"
        icon="i-lucide-trash-2"
        :description="t('solutions.deltas.deletionNotice', { n: deletedDeltas }, deletedDeltas)"
      />
      <UAlert
        v-if="conflicted > 0"
        data-testid="solution-conflicts"
        color="warning"
        variant="subtle"
        icon="i-lucide-triangle-alert"
        :description="t('solutions.conflicts.notice', { n: conflicted }, conflicted)"
      />
      <section class="flex flex-col gap-2">
        <h2 class="text-lg font-semibold text-highlighted">{{ t('solutions.vision') }}</h2>
        <p v-if="solution.description" data-testid="solution-vision" class="whitespace-pre-line">{{ solution.description }}</p>
        <p v-else data-testid="solution-no-vision" class="text-muted">{{ t('solutions.noVision') }}</p>
      </section>
      <UAlert
        v-if="savedConflict"
        data-testid="delta-saved-conflict"
        color="warning"
        variant="subtle"
        icon="i-lucide-triangle-alert"
        :description="savedConflictText"
        close
        @update:open="(open: boolean) => !open && (savedConflict = undefined)"
      />
      <SolutionNotApplied :solution-id="solution.id" :fetch-fn="props.fetchFn" @edit="onEditEntry" @changed="onChanged" />
      <SolutionDeltas :highlighted="highlight.marked"
        :solution-id="solution.id"
        :solution-name="solution.name"
        :deltas="deltas"
        :total="deltaTotal"
        :has-more="deltaCursor !== null"
        :loading-more="loadingMore"
        :can-write="canWrite"
        :failure="deltasFailure"
        :fetch-fn="props.fetchFn"
        @changed="onChanged"
        @more="loadMore"
        @completed="onCompleted"
        @edit="onEdit"
        @edit-kept="onEditEntry"
      />
      <SolutionDocumentation :live-key="liveKey"
        v-if="!solution.toPlateauId"
        :solution-id="solution.id"
        :can-write="canWrite"
        :reload-key="documentationKey"
        :fetch-fn="props.fetchFn"
      />
      <SolutionBaseline :live-key="liveKey" @shown="(ids: number[]) => (baselineIds = ids)"
        :solution-id="solution.id"
        :solution-name="solution.name"
        :can-write="canWrite"
        :reload-key="baselineKey"
        :basis="basis"
        :fetch-fn="props.fetchFn"
        @retire="retire"
        @modify="(entry: SolutionLandscapeEntry) => (modifying = { entityId: entry.id! })"
      />
      <UModal
        :open="resolving"
        :title="t('solutions.openIssues.title')"
        @update:open="(open: boolean) => !open && (resolving = false)"
      >
        <template #body>
          <OpenIssuesDialog
            v-if="resolving"
            :solution-id="solution.id"
            :issues="pendingIssues"
            :focus-issue="focusIssue"
            :fetch-fn="props.fetchFn"
            @resolved="onIssuesResolved"
            @cancel="resolving = false"
          />
        </template>
      </UModal>
      <UModal
        :open="merging"
        :title="t('solutions.goLive.merge.title')"
        @update:open="(open: boolean) => !open && (merging = false)"
      >
        <template #body>
          <DeltaMergeDialog
            v-if="merging && preview"
            :solution-id="solution.id"
            :conflicts="preview.conflicts"
            :fetch-fn="props.fetchFn"
            @resolved="onMerged"
            @reload="onMerged"
            @cancel="merging = false"
          />
        </template>
      </UModal>
      <UModal
        :open="confirming"
        :title="t('solutions.goLive.confirmTitle', { name: solution.name })"
        @update:open="(open: boolean) => !open && (confirming = false)"
      >
        <template #body>
          <div v-if="preview" class="flex flex-col gap-4" data-testid="go-live-confirm">
            <ul class="flex flex-col gap-1 text-sm" data-testid="go-live-counts">
              <li>{{ t('solutions.goLive.created', { n: preview.counts.created }, preview.counts.created) }}</li>
              <li>{{ t('solutions.goLive.modified', { n: preview.counts.modified }, preview.counts.modified) }}</li>
              <li>{{ t('solutions.goLive.retired', { n: preview.counts.retired }, preview.counts.retired) }}</li>
              <li v-if="preview.counts.retiredConnections > 0">
                {{ t('solutions.goLive.retiredConnections', { n: preview.counts.retiredConnections }, preview.counts.retiredConnections) }}
              </li>
              <li v-if="preview.counts.documentsChanged > 0" data-testid="go-live-documents">
                {{ t('solutions.goLive.documents', { n: preview.counts.documentsChanged }, preview.counts.documentsChanged) }}
              </li>
              <li v-if="preview.counts.notInMetamodel > 0" data-testid="go-live-not-in-metamodel">
                {{ t('solutions.goLive.notInMetamodel', { n: preview.counts.notInMetamodel }, preview.counts.notInMetamodel) }}
              </li>
            </ul>
            <UAlert
              v-if="preview.documentationConflicts.length > 0"
              data-testid="go-live-documentation-conflicts"
              color="error"
              variant="subtle"
              icon="i-lucide-git-merge"
              :description="t('solutions.goLive.documentationConflicts', { n: preview.documentationConflicts.length }, preview.documentationConflicts.length)"
            >
              <template #actions>
                <UButton
                  size="xs"
                  color="error"
                  variant="outline"
                  :to="`/solutions/${encodeURIComponent(solution.id)}/documentation-conflicts`"
                  :label="t('solutions.goLive.resolveDocumentation')"
                  data-testid="go-live-resolve-documentation"
                />
              </template>
            </UAlert>
            <UAlert
              v-if="preview.violations.length > 0"
              data-testid="go-live-violations"
              color="warning"
              variant="subtle"
              icon="i-lucide-triangle-alert"
              :description="t('solutions.goLive.violations', { n: preview.violations.length }, preview.violations.length)"
            />
            <UAlert
              v-if="preview.deletionConflicts.length > 0"
              data-testid="go-live-deletion-conflicts"
              color="error"
              variant="subtle"
              icon="i-lucide-trash-2"
              :description="
                t(
                  'solutions.goLive.deletionConflicts',
                  { n: preview.deletionConflicts.length, names: preview.deletionConflicts.map((entry) => entry.entityName).join(', ') },
                  preview.deletionConflicts.length,
                )
              "
            />
            <UAlert
              v-if="notAppliedCount > 0"
              data-testid="go-live-not-applied"
              color="warning"
              variant="subtle"
              icon="i-lucide-triangle-alert"
              :description="t('solutions.offline.goLiveNotApplied', { count: notAppliedCount }, notAppliedCount)"
            />
            <p class="text-sm font-medium text-error">{{ t('solutions.goLive.irreversible') }}</p>
            <UAlert v-if="goLiveFailure" color="error" variant="subtle" :description="goLiveFailure" />
            <div class="flex justify-end gap-2">
              <UButton data-testid="go-live-cancel" color="neutral" variant="outline" :label="t('solutions.goLive.cancel')" @click="confirming = false" />
              <UButton data-testid="go-live-confirm-button" icon="i-lucide-rocket" :disabled="preview.deletionConflicts.length > 0 || preview.documentationConflicts.length > 0" :label="t('solutions.goLive.confirm')" :loading="goingLive" @click="confirmGoLive" />
            </div>
          </div>
        </template>
      </UModal>
      <UModal v-model:open="proposeOpen" :title="t('solutions.deltas.edit.title')" :description="t('solutions.deltas.edit.description')">
        <template #body>
          <SolutionDeltaDialog
            v-if="proposing || proposingEntry"
            :solution-id="solution.id"
            :delta="proposing"
            :entry="proposingEntry"
            :deltas="deltas"
            :fetch-fn="props.fetchFn"
            @saved="onModified"
            @created="onModified"
            @kept="onKept"
            @reload="onModifyReload"
            @completed="
              () => {
                proposing = undefined
                proposingEntry = undefined
                onCompleted()
              }
            "
            @cancel="proposing = undefined"
          />
        </template>
      </UModal>
      <UModal
        v-model:open="modifyOpen"
        :title="t(modifying?.delta ? 'solutions.deltas.modify.editTitle' : 'solutions.deltas.modify.title')"
        :description="t('solutions.deltas.modify.description')"
      >
        <template #body>
          <SolutionModifyDialog
            v-if="modifying"
            :solution-id="solution.id"
            :entity-id="modifying.entityId"
            :delta="modifying.delta"
            :entry="modifying.entry"
            :fetch-fn="props.fetchFn"
            @saved="onModified"
            @kept="onKept"
            @reload="onModifyReload"
            @completed="
              () => {
                modifying = undefined
                onCompleted()
              }
            "
            @cancel="modifying = undefined"
          />
        </template>
      </UModal>
    </template>
  </div>
</template>
