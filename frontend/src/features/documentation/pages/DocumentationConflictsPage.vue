<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRouter } from 'vue-router'
import { ALIAS_PATTERN, DOCUMENTATION_LIMITS } from '../api/entityDocumentation'
import { rateLimitMessage, type Rejection } from '../../../shared/api/problem'
import {
  fetchDocumentationConflicts,
  fetchSolutionDocument,
  resolveDocumentationConflict,
  updateSolutionChapter,
  type ConflictResolution,
  type DocumentationConflict,
  type ResolutionTarget,
} from '../api/solutionDocumentation'
import { fetchSolution, type Solution } from '../../solution/api/solutions'
import { acceptBlock, conflictBlocks, hasMarkers, mergeTexts } from '../state/merge'
import { refreshSession } from '../../../shared/state/session'
import { useUnsavedInputs } from '../../../shared/workspace/unsaved'
import { usePageTitle } from '../../../shared/workspace/pageTitle'
import { useRefreshWhenShown } from '../../../shared/workspace/refresh'

// SCR-070 "Resolve documentation conflicts" (US-158; design D6 of us-071-solution-documentation): the merge window of the
// go-live, like the conflict editor of GitHub. Each conflicting chapter shows the text with the merged changes and conflict
// markers for overlapping changes ("Accept solution", "Accept repository", "Accept both" per conflict, free editing);
// "Mark as resolved" is enabled once no marker is left and records the repository version merged against. A deletion is
// resolved by "Keep" and "Drop", or "Keep deletion" and "Take repository changes"; an alias taken is saved anew.
//
// In a solution of a plateau (US-159; design D5 of us-071-plateau-documentation) the other side is the state at its turn:
// the repository, or the earlier solution of the plateau named by the origin of the conflict. The column header, the
// marker line and the accept buttons name that origin, and the resolution sends the state token of the conflict; when it
// is stale (409 naming `stateToken`) the conflict loads again and the previous merge stays visible.
const props = defineProps<{ id: string; fetchFn?: typeof fetch }>()
const { t } = useI18n()
const router = useRouter()

const solution = ref<Solution>()
usePageTitle(() => (solution.value ? t('tabs.title.conflicts', { name: solution.value.name }) : undefined))
const conflicts = ref<DocumentationConflict[]>([])
const state = ref<'loading' | 'ready' | 'failed' | 'forbidden'>('loading')
const selectedKey = ref<string>()
const message = ref<string>()
const previousMerge = ref<string>()
const busy = ref(false)

const draft = ref({ title: '', alias: '', content: '' })
// the draft as it was prepared: what differs from it is the person's input, which a tab that closes would lose (US-173, design D6)
const prepared = ref(JSON.stringify(draft.value))
useUnsavedInputs({ dirty: () => JSON.stringify(draft.value) !== prepared.value, names: () => [t('tabs.inputs.documentationConflicts')] })

const keyOf = (conflict: DocumentationConflict) => `${conflict.documentId}:${conflict.chapterId}`
const selected = computed(() => conflicts.value.find((conflict) => keyOf(conflict) === selectedKey.value))
/** The name of the other side: the earlier solution that wrote the state, else `Repository`. */
const originLabel = computed(() => {
  const origin = selected.value?.origin
  return origin?.kind === 'solution' && origin.name ? origin.name : 'Repository'
})
const otherSide = computed(() => (originLabel.value === 'Repository' ? t('documentationConflicts.repository') : originLabel.value))
const blocks = computed(() => conflictBlocks(draft.value.content, originLabel.value))
const markersLeft = computed(() => hasMarkers(draft.value.content, originLabel.value))
const tooLong = computed(() => draft.value.content.length > DOCUMENTATION_LIMITS.content)
const titleInvalid = computed(() => draft.value.title.trim() === '' || draft.value.title.length > DOCUMENTATION_LIMITS.title)
const aliasInvalid = computed(() => draft.value.alias !== '' && (draft.value.alias.length > DOCUMENTATION_LIMITS.alias || !ALIAS_PATTERN.test(draft.value.alias)))
const canResolve = computed(() => !markersLeft.value && !tooLong.value && !titleInvalid.value && !aliasInvalid.value && !busy.value)

/** The text a conflict starts with: merged texts and the value of the side that changed the title and the alias. */
function prepare(conflict: DocumentationConflict | undefined) {
  previousMerge.value = undefined
  if (!conflict) {
    // the last conflict is resolved: the merge that was saved is no unsaved input any more
    draft.value = { title: '', alias: '', content: '' }
    prepared.value = JSON.stringify(draft.value)
    return
  }
  const base = conflict.base
  const repository = conflict.repository
  const solutionText = conflict.solution
  if (conflict.kind === 'changed-in-both' && base && repository && solutionText) {
    draft.value = {
      title: solutionText.title !== base.title ? solutionText.title : repository.title,
      alias: (solutionText.alias !== base.alias ? solutionText.alias : repository.alias) ?? '',
      content: mergeTexts(base.content, repository.content, solutionText.content, conflict.origin.kind === 'solution' && conflict.origin.name ? conflict.origin.name : 'Repository'),
    }
  } else if (conflict.kind === 'alias-taken' && solutionText) {
    draft.value = { title: solutionText.title, alias: solutionText.alias ?? '', content: solutionText.content }
  }
  prepared.value = JSON.stringify(draft.value)
}

async function load(keep?: string) {
  const outcome = await fetchDocumentationConflicts(props.id, props.fetchFn)
  if (!outcome.ok) {
    state.value = outcome.rejection.status === 403 ? 'forbidden' : 'failed'
    return
  }
  conflicts.value = outcome.value
  state.value = 'ready'
  const wanted = keep ?? selectedKey.value ?? (router.currentRoute.value.query.chapter as string | undefined)
  const found = conflicts.value.find((conflict) => keyOf(conflict) === wanted || conflict.chapterId === wanted) ?? conflicts.value[0]
  selectedKey.value = found ? keyOf(found) : undefined
  const merge = previousMerge.value
  prepare(found)
  previousMerge.value = merge
}

/** Reads the conflicts again; the draft of a merge in progress stays, so nothing is read meanwhile (design D8 of us-173-work-area-tabs). */
async function readAgain(current: () => boolean) {
  const outcome = await fetchDocumentationConflicts(props.id, props.fetchFn)
  if (!current()) return
  if (!outcome.ok) {
    // the solution is gone: the page says so, like after loading it (design D8)
    if (outcome.rejection.status === 404) state.value = 'failed'
    return
  }
  conflicts.value = outcome.value
  if (selectedKey.value && !conflicts.value.some((conflict) => keyOf(conflict) === selectedKey.value)) {
    selectedKey.value = conflicts.value[0] ? keyOf(conflicts.value[0]) : undefined
  }
}
useRefreshWhenShown(readAgain, { busy: () => busy.value || JSON.stringify(draft.value) !== prepared.value })

onMounted(async () => {
  await refreshSession(props.fetchFn)
  solution.value = await fetchSolution(props.id, props.fetchFn).catch(() => undefined)
  await load()
})

watch(selectedKey, (key, before) => {
  if (key !== before) {
    message.value = undefined
    prepare(selected.value)
  }
})

function fail(rejection: Rejection) {
  if (rejection.status === 412) {
    message.value = t('documentationConflicts.stale')
  } else if (rejection.status === 409 && (rejection.invalidFields.includes('repositoryVersion') || rejection.invalidFields.includes('stateToken'))) {
    message.value = t(rejection.invalidFields.includes('stateToken') ? 'documentationConflicts.stateChanged' : 'documentationConflicts.repositoryChanged')
  } else if (rejection.status === 409 && rejection.invalidFields.includes('alias')) {
    message.value = t('documentationConflicts.aliasTaken')
  } else {
    message.value = rateLimitMessage(rejection) ?? t('documentationConflicts.generic')
  }
}

/** Sends the resolution; afterwards the conflicts load again, and the next one is shown. */
async function resolve(conflict: DocumentationConflict, resolution: ConflictResolution, version: number) {
  busy.value = true
  message.value = undefined
  const outcome = await resolveDocumentationConflict(props.id, conflict.documentId, conflict.chapterId, resolution, version, props.fetchFn)
  busy.value = false
  if (outcome.ok) {
    previousMerge.value = undefined
    selectedKey.value = undefined
    await load()
    return
  }
  if (outcome.rejection.status === 409 && (outcome.rejection.invalidFields.includes('repositoryVersion') || outcome.rejection.invalidFields.includes('stateToken'))) {
    // the repository changed again: the conflict loads with its current state and the previous merge stays visible
    const merge = draft.value.content
    await load(keyOf(conflict))
    previousMerge.value = merge
  } else if (outcome.rejection.status === 412) {
    await load(keyOf(conflict))
  }
  fail(outcome.rejection)
}

/** What the resolution merges against: the state token of a plateau solution, else the repository version. */
function against(conflict: DocumentationConflict): ResolutionTarget {
  return conflict.stateToken ? { stateToken: conflict.stateToken } : { repositoryVersion: conflict.repository?.version ?? 0 }
}

function markResolved() {
  const conflict = selected.value
  if (!conflict || !conflict.repository || !conflict.solution || !canResolve.value) return
  void resolve(
    conflict,
    {
      resolution: 'merged',
      ...against(conflict),
      title: draft.value.title.trim(),
      alias: draft.value.alias === '' ? null : draft.value.alias,
      content: draft.value.content,
    },
    conflict.solution.version ?? 0,
  )
}

function chooseChapter(resolution: 'keep' | 'drop') {
  const conflict = selected.value
  if (conflict?.solution) void resolve(conflict, { resolution }, conflict.solution.version ?? 0)
}

/** A deletion in the solution is resolved against the document version and the repository version shown. */
async function chooseDeletion(resolution: 'keep-deletion' | 'withdraw-deletion') {
  const conflict = selected.value
  if (!conflict?.repository && !conflict?.stateToken) return
  const document = await fetchSolutionDocument(props.id, conflict.documentId, undefined, props.fetchFn)
  if (!document.ok) {
    fail(document.rejection)
    return
  }
  await resolve(conflict, { resolution, ...against(conflict) }, document.value.version)
}

async function saveAlias() {
  const conflict = selected.value
  if (!conflict?.solution || aliasInvalid.value || draft.value.alias === '') return
  busy.value = true
  message.value = undefined
  const outcome = await updateSolutionChapter(
    props.id,
    conflict.documentId,
    conflict.chapterId,
    { title: conflict.solution.title, alias: draft.value.alias, content: conflict.solution.content },
    conflict.solution.version ?? 0,
    undefined,
    props.fetchFn,
  )
  busy.value = false
  if (outcome.ok) {
    selectedKey.value = undefined
    await load()
  } else {
    fail(outcome.rejection)
  }
}

function accept(index: number, side: 'solution' | 'repository' | 'both') {
  draft.value.content = acceptBlock(draft.value.content, index, side, originLabel.value)
}

const hasConflicts = computed(() => conflicts.value.length > 0)
</script>

<template>
  <div class="mx-auto flex max-w-6xl flex-col gap-4 p-6" data-testid="documentation-conflicts">
    <RouterLink :to="`/solutions/${encodeURIComponent(id)}`" class="text-sm text-muted hover:text-default" data-testid="conflicts-back">← {{ t('documentationConflicts.back') }}</RouterLink>
    <h1 class="text-2xl font-semibold text-highlighted" data-testid="conflicts-title">{{ t('documentationConflicts.title') }}</h1>
    <p class="text-sm text-muted">{{ t('documentationConflicts.intro', { solution: solution?.name ?? '' }) }}</p>

    <p v-if="state === 'loading'" class="text-sm text-muted">{{ t('documentation.loading') }}</p>
    <UAlert v-else-if="state === 'failed'" color="error" variant="subtle" :description="t('documentationConflicts.failed')" data-testid="conflicts-failed" />
    <UAlert v-else-if="state === 'forbidden'" color="neutral" variant="subtle" :description="t('documentationConflicts.readOnly')" data-testid="conflicts-forbidden" />

    <template v-else>
      <UAlert v-if="!hasConflicts" color="success" variant="subtle" icon="i-lucide-circle-check" :description="t('documentationConflicts.none')" data-testid="conflicts-none" />

      <div v-else class="grid gap-4 @4xl:grid-cols-[18rem_1fr]">
        <aside class="flex flex-col gap-1" data-testid="conflicts-list">
          <h2 class="text-sm font-medium text-muted">{{ t('documentationConflicts.list') }} ({{ conflicts.length }})</h2>
          <button
            v-for="conflict in conflicts"
            :key="keyOf(conflict)"
            type="button"
            class="flex flex-col items-start gap-0.5 rounded-md px-2 py-1.5 text-start text-sm hover:bg-elevated"
            :class="keyOf(conflict) === selectedKey ? 'bg-elevated font-medium' : ''"
            :data-testid="`conflict-${conflict.chapterId}`"
            @click="selectedKey = keyOf(conflict)"
          >
            <span>{{ conflict.chapterTitle }}</span>
            <span class="text-xs text-toned">{{ conflict.subject.name }} · {{ conflict.collectionName }}</span>
            <UBadge color="error" variant="subtle" size="sm" :label="t(`documentationConflicts.kind.${conflict.kind}`)" />
          </button>
        </aside>

        <section v-if="selected" class="flex min-w-0 flex-col gap-3" data-testid="conflict-detail">
          <h2 class="text-lg font-semibold">{{ t('documentationConflicts.chapterOf', { chapter: selected.chapterTitle, subject: selected.subject.name, collection: selected.collectionName }) }}</h2>
          <p class="text-sm text-muted">{{ t(`documentationConflicts.hint.${selected.kind}`) }}</p>
          <p v-if="selected.kind === 'changed-in-both'" class="text-xs font-medium text-toned" data-testid="conflict-sides">
            {{ t('documentationConflicts.sides', { solution: solution?.name ?? '', other: otherSide }) }}
          </p>
          <UAlert v-if="message" color="warning" variant="subtle" :description="message" data-testid="conflict-message" />

          <!-- both sides changed: the three-way merge -->
          <template v-if="selected.kind === 'changed-in-both'">
            <div class="grid gap-3 @3xl:grid-cols-[1fr_16rem]">
              <UFormField :label="t('documentationConflicts.title_field')">
                <div class="flex flex-col gap-1">
                  <UInput v-model="draft.title" class="w-full" :maxlength="DOCUMENTATION_LIMITS.title" data-testid="conflict-title" />
                  <div v-if="selected.solution && selected.repository && selected.solution.title !== selected.repository.title" class="flex flex-wrap gap-1">
                    <UButton size="xs" color="neutral" variant="outline" :label="t('documentationConflicts.useSolution')" data-testid="title-solution" @click="draft.title = selected.solution!.title" />
                    <UButton size="xs" color="neutral" variant="outline" :label="t('documentationConflicts.useOther', { name: otherSide })" data-testid="title-repository" @click="draft.title = selected.repository!.title" />
                  </div>
                </div>
              </UFormField>
              <UFormField :label="t('documentationConflicts.alias')">
                <div class="flex flex-col gap-1">
                  <UInput v-model="draft.alias" class="w-full" :maxlength="DOCUMENTATION_LIMITS.alias" data-testid="conflict-alias" />
                  <div v-if="selected.solution && selected.repository && selected.solution.alias !== selected.repository.alias" class="flex flex-wrap gap-1">
                    <UButton size="xs" color="neutral" variant="outline" :label="t('documentationConflicts.useSolution')" @click="draft.alias = selected.solution!.alias ?? ''" />
                    <UButton size="xs" color="neutral" variant="outline" :label="t('documentationConflicts.useOther', { name: otherSide })" @click="draft.alias = selected.repository!.alias ?? ''" />
                  </div>
                </div>
              </UFormField>
            </div>

            <div v-for="(block, index) in blocks" :key="block.start" class="flex flex-wrap items-center gap-2 rounded-md bg-elevated px-3 py-2" :data-testid="`conflict-block-${index}`">
              <span class="text-sm font-medium">{{ t('documentationConflicts.block', { n: index + 1, total: blocks.length }) }}</span>
              <UButton size="xs" color="neutral" variant="outline" :label="t('documentationConflicts.acceptSolution')" data-testid="accept-solution" @click="accept(index, 'solution')" />
              <UButton size="xs" color="neutral" variant="outline" :label="t('documentationConflicts.acceptOther', { name: otherSide })" data-testid="accept-repository" @click="accept(index, 'repository')" />
              <UButton size="xs" color="neutral" variant="outline" :label="t('documentationConflicts.acceptBoth')" data-testid="accept-both" @click="accept(index, 'both')" />
            </div>

            <UFormField :label="t('documentationConflicts.merged')">
              <textarea
                v-model="draft.content"
                class="min-h-72 w-full rounded-md border border-default bg-default p-3 font-mono text-sm"
                spellcheck="false"
                :aria-label="t('documentationConflicts.merged')"
                data-testid="conflict-content"
              />
            </UFormField>
            <p v-if="tooLong" class="text-sm text-error" role="alert" data-testid="conflict-too-long">{{ t('documentationConflicts.tooLong', { count: draft.content.length }) }}</p>
            <p v-else-if="markersLeft" class="text-sm text-muted" data-testid="conflict-markers-left">{{ t('documentationConflicts.markersLeft') }}</p>
            <div class="flex flex-wrap items-center gap-2">
              <UButton :disabled="!canResolve" :loading="busy" icon="i-lucide-check" :label="t('documentationConflicts.resolved')" data-testid="conflict-resolve" @click="markResolved" />
              <span v-if="selected.repository?.version" class="text-xs text-muted">{{ t('documentationConflicts.repositoryVersion', { version: selected.repository.version }) }}</span>
              <span v-else-if="selected.origin.kind === 'solution'" class="text-xs text-muted" data-testid="conflict-origin">{{ t('documentationConflicts.origin', { name: otherSide }) }}</span>
            </div>
            <details v-if="previousMerge !== undefined" open class="rounded-md border border-default p-2" data-testid="conflict-previous">
              <summary class="cursor-pointer text-sm font-medium">{{ t('documentationConflicts.previousMerge') }}</summary>
              <pre class="mt-2 whitespace-pre-wrap font-mono text-xs">{{ previousMerge }}</pre>
            </details>
          </template>

          <!-- changed in the solution, deleted in the repository -->
          <template v-else-if="selected.kind === 'deleted-in-repository'">
            <div class="grid gap-3 @3xl:grid-cols-2">
              <section>
                <h3 class="text-sm font-medium">{{ t('documentationConflicts.solutionText') }}</h3>
                <pre class="whitespace-pre-wrap rounded-md bg-elevated p-2 font-mono text-xs" data-testid="conflict-solution-text">{{ selected.solution?.content }}</pre>
              </section>
              <section>
                <h3 class="text-sm font-medium">{{ selected.origin.kind === 'solution' ? otherSide : t('documentationConflicts.repositoryText') }}</h3>
                <p class="text-sm text-muted">{{ t('documentationConflicts.deleted') }}</p>
              </section>
            </div>
            <div class="flex gap-2">
              <UButton :loading="busy" :label="t('documentationConflicts.keep')" data-testid="conflict-keep" @click="chooseChapter('keep')" />
              <UButton color="error" variant="outline" :loading="busy" :label="t('documentationConflicts.drop')" data-testid="conflict-drop" @click="chooseChapter('drop')" />
            </div>
          </template>

          <!-- deleted in the solution, changed in the repository -->
          <template v-else-if="selected.kind === 'deleted-in-solution'">
            <div class="grid gap-3 @3xl:grid-cols-2">
              <section>
                <h3 class="text-sm font-medium">{{ t('documentationConflicts.solutionText') }}</h3>
                <p class="text-sm text-muted">{{ t('documentationConflicts.deleted') }}</p>
              </section>
              <section>
                <h3 class="text-sm font-medium">
                  {{ selected.origin.kind === 'solution' ? otherSide : t('documentationConflicts.repositoryText') }}
                  <template v-if="selected.repository?.version"> · {{ t('documentationConflicts.repositoryVersion', { version: selected.repository.version }) }}</template>
                </h3>
                <pre class="whitespace-pre-wrap rounded-md bg-elevated p-2 font-mono text-xs" data-testid="conflict-repository-text">{{ selected.repository?.content }}</pre>
              </section>
            </div>
            <div class="flex gap-2">
              <UButton :loading="busy" :label="t('documentationConflicts.keepDeletion')" data-testid="conflict-keep-deletion" @click="chooseDeletion('keep-deletion')" />
              <UButton color="neutral" variant="outline" :loading="busy" :label="t('documentationConflicts.takeRepository')" data-testid="conflict-withdraw-deletion" @click="chooseDeletion('withdraw-deletion')" />
            </div>
          </template>

          <!-- an alias taken in the merged document -->
          <template v-else>
            <UFormField :label="t('documentationConflicts.alias')" :error="aliasInvalid ? t('documentation.dialog.aliasInvalid') : undefined">
              <UInput v-model="draft.alias" class="w-full max-w-sm" :maxlength="DOCUMENTATION_LIMITS.alias" data-testid="conflict-alias" />
            </UFormField>
            <div>
              <UButton :disabled="aliasInvalid || draft.alias === '' || busy" :loading="busy" :label="t('documentationConflicts.saveAlias')" data-testid="conflict-save-alias" @click="saveAlias" />
            </div>
          </template>
        </section>
      </div>
    </template>
  </div>
</template>
