<script setup lang="ts">
import { computed, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { rateLimitMessage } from '../../../shared/api/problem'
import { session } from '../../../shared/state/session'
import { currentOffline, mayKeep } from '../offline/host'
import type { KeptChange } from '../offline/changes'
import { failedOffline, keepsOffline } from '../offline/detect'
import { baseOfDelta, keepChange, keepProblem, notifySaved } from '../offline/keeping'
import { deleteSolutionDelta, type SolutionDelta } from '../api/solutions'
import { label, labelKeys } from '../../../i18n/labels'
import EntityName from '../../../shared/components/EntityName.vue'
import StaleVersionNotice from '../../../shared/components/StaleVersionNotice.vue'
import SolutionConflicts from './SolutionConflicts.vue'
import SolutionDeltaDialog from './SolutionDeltaDialog.vue'

// The area "Changes" of SCR-061 (US-040, US-042; design D9 of us-040-entity-deltas): the deltas
// of the solution with type, name and metatype, a delta `modified` with its number of changes
// (US-041). With solution:write, while the solution is not completed, "New entity" opens the
// dialog, "Edit" opens a delta `modified` in the dialog "Modify entity" of the page and a delta `new` in the dialog "Edit proposed entity" (US-177), and "Remove"
// removes a delta after a confirmation. The list shows the loaded pages with the total; "Load more"
// asks for the next page, and "Compare" opens the diff on SCR-062 (design D0, D3 of
// us-043-diff-view). An entry names the other active solutions that change the same entity
// (design D4 of us-044-conflict-warning); "changed" carries a captured delta, so that the page can
// warn of its conflicts.
const props = defineProps<{
  solutionId: string
  /** the name of the solution, for the details in its state */
  solutionName?: string
  deltas: SolutionDelta[]
  total?: number
  hasMore?: boolean
  loadingMore?: boolean
  canWrite: boolean
  failure?: string
  /** the IDs of the deltas a background read changed, tinted for a moment (US-168) */
  highlighted?: ReadonlySet<string>
  fetchFn?: typeof fetch
}>()
const emit = defineEmits<{ changed: [delta?: SolutionDelta]; completed: []; edit: [delta: SolutionDelta]; editKept: [change: KeptChange]; more: [] }>()
const offlineTarget = ref<KeptChange>()
const { t } = useI18n()

const creating = ref(false)
const removing = ref<SolutionDelta>()
const removalFailure = ref<string>()
const removalStale = ref(false)
const submitting = ref(false)

const confirmOpen = computed({
  get: () => removing.value !== undefined,
  set: (open: boolean) => {
    if (!open) {
      removing.value = undefined
      removalStale.value = false
    }
  },
})

const columns = computed(() => [
  { accessorKey: 'deltaType', header: t('solutions.deltas.type') },
  { accessorKey: 'name', header: t('solutions.deltas.name') },
  { accessorKey: 'metatypeName', header: t('solutions.deltas.metatype') },
  ...(props.canWrite ? [{ id: 'actions', header: t('solutions.deltas.actions') }] : []),
])

// The changes kept on this device lie over the state of the server (US-169 AC6, design D6): a delta with a kept edit or removal carries
// the badge, a kept proposal, modification or retirement without a delta is a row of its own.
const keptChanges = computed(() => (currentOffline()?.changesOf(props.solutionId) ?? []).filter((change) => change.state === 'kept'))
const own = computed(() => session.me?.principal.displayName ?? '')

function keptOf(delta: SolutionDelta): KeptChange | undefined {
  return keptChanges.value.find((change) => change.deltaId === delta.id || (change.deltaId === undefined && delta.entityId !== null && change.entityId === delta.entityId && change.action === 'modify'))
}

const rows = computed(() => {
  const matched = new Set<string>()
  const server = props.deltas.map((delta) => {
    const kept = keptOf(delta)
    if (kept) matched.add(kept.id)
    return { ...delta, metatypeName: label(labelKeys.metatype(delta.metatypeId), delta.metatypeName), kept, synthetic: false }
  })
  const type = (change: KeptChange) => (change.action === 'propose' ? 'new' : change.action === 'retire' ? 'retiring' : 'modified')
  const extra = keptChanges.value
    .filter((change) => !matched.has(change.id))
    .map((change) => ({
      id: `kept-${change.id}`,
      deltaType: type(change),
      name: change.own.name ?? change.name,
      entityId: change.entityId ?? null,
      metatypeId: change.metatypeId ?? '',
      metatypeName: change.metatypeName ? label(labelKeys.metatype(change.metatypeId ?? ''), change.metatypeName) : '',
      changes: Object.keys(change.own),
      conflicts: [],
      entityDeleted: false,
      kept: change,
      synthetic: true,
    })) as unknown as typeof server
  return [...server, ...extra]
})
const keptTotal = computed(() => keptChanges.value.length)

/** The kept removal: the delta stays in the list, struck through, until the removal is transferred or discarded. */
const isRemoval = (kept?: KeptChange) => kept?.action === 'remove'

async function discardKept() {
  const target = offlineTarget.value
  if (!target) return
  await currentOffline()?.discard(props.solutionId, target.id)
  offlineTarget.value = undefined
}

/** No answer of the application, or the session ended: the removal is kept on the device (US-169, design D1, D2). */
async function keepRemoval(delta: SolutionDelta): Promise<boolean> {
  if (!mayKeep()) return false
  const existing = keptOf(delta)
  if (existing) {
    // a kept edit of an existing delta turns into the removal of the delta as the list shows it
    await currentOffline()?.update(props.solutionId, existing.id, (change) => ({ ...change, action: 'remove', own: {}, ...baseOfDelta(delta), deltaId: delta.id, revision: change.revision + 1 }))
    notifySaved()
    return true
  }
  const outcome = await keepChange(props.solutionId, {
    action: 'remove',
    deltaId: delta.id,
    entityId: delta.entityId ?? undefined,
    name: delta.name,
    metatypeId: delta.metatypeId,
    metatypeName: delta.metatypeName,
    labels: {},
    own: {},
    ...baseOfDelta(delta),
  })
  if (outcome === undefined) return false
  removalFailure.value = keepProblem(outcome)
  return !removalFailure.value
}

function onCreated(delta: SolutionDelta) {
  creating.value = false
  emit('changed', delta)
}

/** "Reload" of the notice: the list of deltas is read again and the confirmation closes. */
function reloadAfterStale() {
  removing.value = undefined
  removalStale.value = false
  emit('changed')
}

async function confirmRemoval() {
  if (!removing.value) return
  submitting.value = true
  removalFailure.value = undefined
  try {
    // the target has a kept change that waits for the merge: the removal takes its place, or the merge would find the delta gone
    if (keptOf(removing.value) && (await keepRemoval(removing.value))) {
      removing.value = undefined
      return
    }
    const outcome = await deleteSolutionDelta(props.solutionId, removing.value.id, removing.value.version, props.fetchFn)
    if (outcome.ok) {
      removing.value = undefined
      emit('changed')
    } else if (outcome.rejection.status === 412) {
      removalStale.value = true
    } else if (outcome.rejection.status === 409) {
      removing.value = undefined
      emit('completed')
    } else if (keepsOffline(outcome.rejection)) {
      if (await keepRemoval(removing.value)) removing.value = undefined
      else removalFailure.value ??= t('common.backendUnreachable')
    } else {
      removalFailure.value = rateLimitMessage(outcome.rejection) ?? t('solutions.deltas.removeFailed')
    }
  } catch (error) {
    if (failedOffline(error) && removing.value && (await keepRemoval(removing.value))) removing.value = undefined
    else removalFailure.value ??= t('common.backendUnreachable')
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <section class="flex flex-col gap-3" data-testid="solution-deltas">
    <div class="flex flex-wrap items-start justify-between gap-3">
      <div class="flex flex-col gap-1">
        <h2 class="text-lg font-semibold text-highlighted">{{ t('solutions.deltas.title') }}</h2>
        <p class="text-sm text-muted">{{ t('solutions.deltas.intro') }}</p>
      </div>
      <div class="flex flex-wrap gap-2">
        <UButton
          v-if="(props.total ?? props.deltas.length) > 0"
          data-testid="delta-compare"
          color="neutral"
          variant="outline"
          icon="i-lucide-columns-2"
          :to="`/solutions/${encodeURIComponent(props.solutionId)}/diff`"
          :label="t('solutions.diff.open')"
        />
        <UButton
          v-if="props.canWrite"
          data-testid="delta-new"
          icon="i-lucide-plus"
          :label="t('solutions.deltas.new')"
          @click="creating = true"
        />
      </div>
    </div>
    <UAlert v-if="props.failure" data-testid="deltas-failure" color="error" variant="subtle" :description="props.failure" />
    <p v-if="rows.length === 0" data-testid="deltas-empty" class="text-sm text-muted">{{ t('solutions.deltas.empty') }}</p>
    <UTable v-else data-testid="deltas-table" :data="rows" :columns="columns" :meta="{ class: { tr: (row: { original: { id: string } }) => (props.highlighted?.has(row.original.id) ? 'oea-live-changed' : '') } }" class="rounded-lg border border-default">
      <template #deltaType-cell="{ row }">
        <UBadge
          :color="row.original.deltaType === 'new' ? 'success' : row.original.deltaType === 'modified' ? 'info' : 'warning'"
          variant="subtle"
          :label="t(`solutions.deltas.types.${row.original.deltaType}`)"
        />
        <span v-if="row.original.deltaType === 'modified'" data-testid="delta-change-count" class="ms-2 text-sm text-muted">
          {{ t('solutions.deltas.modify.count', row.original.changes.length) }}
        </span>
        <div v-if="row.original.kept" class="mt-1 flex flex-wrap items-center gap-1" :data-testid="`delta-kept-${row.original.kept.id}`">
          <UBadge color="warning" variant="subtle" icon="i-lucide-cloud-off" :label="isRemoval(row.original.kept) ? t('solutions.offline.removalNotTransferred') : t('solutions.offline.notTransferred')" />
          <span v-if="Object.keys(row.original.kept.own).length > 0" class="text-xs text-muted">{{ t('solutions.offline.keptBy', { name: own, count: Object.keys(row.original.kept.own).length }, Object.keys(row.original.kept.own).length) }}</span>
        </div>
      </template>
      <template #name-cell="{ row }">
        <div class="flex flex-col gap-1" :class="{ 'line-through': isRemoval(row.original.kept) }">
          <span v-if="row.original.synthetic" class="font-medium" data-testid="delta-kept-name">{{ row.original.name }}</span>
          <EntityName
            v-else
            :entity-id="row.original.entityId ?? undefined"
            :delta-id="row.original.entityId == null && row.original.deltaType === 'new' ? row.original.id : undefined"
            :name="row.original.name"
            :solution="{ id: props.solutionId, name: props.solutionName ?? '' }"
          />
          <UBadge
            v-if="row.original.entityDeleted"
            :data-testid="`delta-entity-deleted-${row.original.id}`"
            color="error"
            variant="subtle"
            icon="i-lucide-trash-2"
            :label="t('solutions.deltas.entityDeleted')"
            :title="t('solutions.deltas.entityDeletedHint')"
          />
          <SolutionConflicts :conflicts="row.original.conflicts ?? []" />
        </div>
      </template>
      <template #actions-cell="{ row }">
        <div class="flex justify-end gap-1">
          <UButton
            v-if="row.original.kept"
            data-testid="delta-kept-discard"
            color="neutral"
            variant="ghost"
            size="sm"
            icon="i-lucide-undo-2"
            :label="t('solutions.offline.discard')"
            :aria-label="t('solutions.offline.discardNamed', { name: row.original.name })"
            @click="offlineTarget = row.original.kept"
          />
          <UButton
            v-if="row.original.synthetic && row.original.deltaType !== 'retiring'"
            data-testid="delta-kept-edit"
            color="neutral"
            variant="ghost"
            size="sm"
            icon="i-lucide-pencil"
            :label="t('solutions.offline.edit')"
            :aria-label="t('solutions.offline.editNamed', { name: row.original.name })"
            @click="emit('editKept', row.original.kept!)"
          />
          <UButton
            v-if="!row.original.synthetic && !isRemoval(row.original.kept) && row.original.deltaType !== 'retiring'"
            data-testid="delta-edit"
            color="neutral"
            variant="ghost"
            size="sm"
            icon="i-lucide-pencil"
            :label="t('solutions.deltas.modify.edit')"
            @click="emit('edit', row.original)"
          />
          <UButton
            v-if="!row.original.synthetic && !isRemoval(row.original.kept)"
            data-testid="delta-remove"
            color="neutral"
            variant="ghost"
            size="sm"
            icon="i-lucide-trash-2"
            :label="t('solutions.deltas.remove')"
            @click="removing = row.original"
          />
        </div>
      </template>
    </UTable>
    <div v-if="props.deltas.length > 0 || keptTotal > 0" class="flex flex-wrap items-center justify-between gap-3">
      <p data-testid="deltas-total" class="text-sm text-muted">
        {{ t('solutions.deltas.shown', { shown: props.deltas.length, total: props.total ?? props.deltas.length }) }}
        <template v-if="keptTotal > 0"> {{ t('solutions.offline.notTransferredCount', { count: keptTotal }) }}</template>
      </p>
      <UButton
        v-if="props.hasMore"
        data-testid="deltas-more"
        color="neutral"
        variant="outline"
        icon="i-lucide-chevrons-down"
        :loading="props.loadingMore"
        :label="t('solutions.deltas.more')"
        @click="emit('more')"
      />
    </div>

    <UModal v-model:open="creating" :title="t('solutions.deltas.new')" :description="t('solutions.deltas.newHint')">
      <template #body>
        <SolutionDeltaDialog
          :solution-id="props.solutionId"
          :deltas="props.deltas"
          :fetch-fn="props.fetchFn"
          @created="onCreated"
          @kept="creating = false"
          @completed="emit('completed')"
          @cancel="creating = false"
        />
      </template>
    </UModal>

    <UModal
      :open="offlineTarget !== undefined"
      :title="t('solutions.offline.discardTitle')"
      :description="t('solutions.offline.discardConfirm', { name: offlineTarget?.name ?? '' })"
      @update:open="(open: boolean) => !open && (offlineTarget = undefined)"
    >
      <template #body>
        <div class="flex justify-end gap-2" data-testid="delta-kept-discard-dialog">
          <UButton data-testid="delta-kept-discard-cancel" color="neutral" variant="ghost" :label="t('common.cancel')" @click="offlineTarget = undefined" />
          <UButton data-testid="delta-kept-discard-confirm" color="error" :label="t('solutions.offline.discard')" @click="discardKept" />
        </div>
      </template>
    </UModal>

    <UModal
      v-model:open="confirmOpen"
      :title="t('solutions.deltas.removeTitle')"
      :description="t('solutions.deltas.removeConfirm', { name: removing?.name ?? '' })"
    >
      <template #body>
        <div class="flex flex-col gap-4" data-testid="delta-remove-dialog">
          <UAlert
            v-if="(removing?.documentsInOtherSolutions ?? 0) > 0"
            color="warning"
            variant="subtle"
            icon="i-lucide-unlink"
            data-testid="delta-remove-documents"
            :description="t('solutions.deltas.removeDocuments', { n: removing?.documentsInOtherSolutions ?? 0 }, removing?.documentsInOtherSolutions ?? 0)"
          />
          <StaleVersionNotice v-if="removalStale" @reload="reloadAfterStale" />
          <UAlert v-if="removalFailure" color="error" variant="subtle" :description="removalFailure" />
          <div class="flex justify-end gap-2">
            <UButton data-testid="delta-remove-cancel" color="neutral" variant="ghost" :label="t('common.cancel')" @click="removing = undefined" />
            <UButton
              data-testid="delta-remove-confirm"
              color="error"
              :loading="submitting"
              :label="t('solutions.deltas.remove')"
              @click="confirmRemoval"
            />
          </div>
        </div>
      </template>
    </UModal>
  </section>
</template>
