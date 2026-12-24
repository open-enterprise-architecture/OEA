<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRoute, useRouter } from 'vue-router'
import { currentLanguage } from '../../../i18n'
import { rateLimitMessage, RequestRejected } from '../../../shared/api/problem'
import PropertyValueText from '../../../shared/components/PropertyValueText.vue'
import { select, selectionState } from '../../../shared/state/selection'
import { refreshSession, session } from '../../../shared/state/session'
import { fetchSolution, fetchSolutionDelta, type Solution, type SolutionDelta } from '../../solution/api/solutions'
import HistoryFrame from '../components/HistoryFrame.vue'
import BackLink from '../../../shared/workspace/BackLink.vue'
import { usePageTitle } from '../../../shared/workspace/pageTitle'
import { backgroundFetch } from '../../../shared/live/backgroundFetch'
import { useLiveView } from '../../../shared/live/useLiveView'
import { useRefreshWhenShown } from '../../../shared/workspace/refresh'

// SCR-026 for an entity that a solution proposes (US-170, design D6 of us-170-main-window): a delta `new` without entity ID has
// no repository history, but exactly one entry: its current content, "Proposed on <created> by <proposer>", with "last changed on <updated> by <last editor>" when it was edited (US-177), and its state on the
// left. Earlier edits of the delta are not versions and not shown. There is no restore, no comparison, no filter and no
// "Load more". A delta that gained its entity ID by the go-live leaves this page for the history of the entity.
const props = defineProps<{ solutionId: string; deltaId: string; fetchFn?: typeof fetch }>()
const { t } = useI18n()
const route = useRoute()
const router = useRouter()

const delta = ref<SolutionDelta>()
usePageTitle(() => (delta.value ? t('tabs.title.history', { name: delta.value.name }) : undefined))
const solution = ref<Solution>()
const ready = ref(false)
const notFound = ref(false)
const failure = ref<string>()

const canRead = computed(() => (session.me?.permissions ?? []).some((entry) => entry.permission === 'entity:read'))

const back = computed(() => {
  const from = route.query.from
  return typeof from === 'string' && from.startsWith('/') && !from.startsWith('//') ? from : `/solutions/${encodeURIComponent(props.solutionId)}`
})
const backLabel = computed(() => (back.value.startsWith('/catalogs') ? t('history.back') : t('history.backPlain')))

function time(value: string): string {
  return new Intl.DateTimeFormat(currentLanguage(), { dateStyle: 'medium', timeStyle: 'short' }).format(new Date(value))
}

/** "Proposed on <created> by <person>", with the last change when the delta was edited. */
const entryText = computed(() => {
  const value = delta.value
  if (!value) return ''
  const person = value.createdBy.name
  return value.updatedAt === null
    ? t('history.proposed.created', { created: time(value.createdAt), person })
    : t('history.proposed.changed', { created: time(value.createdAt), updated: time(value.updatedAt), person, editor: value.lastEditedBy.name })
})

/** Reads the delta again: a go-live moves the history to the entity, a discard leaves "not available" (design D8 of us-173-work-area-tabs). */
async function readAgain(current: () => boolean, fetchFn: typeof fetch | undefined = props.fetchFn) {
  if (!canRead.value || delta.value === undefined) return
  let read
  let solutionRead
  try {
    ;[read, solutionRead] = await Promise.all([fetchSolutionDelta(props.solutionId, props.deltaId, fetchFn), fetchSolution(props.solutionId, fetchFn)])
  } catch (error) {
    // a solution that is gone takes the delta with it; any other failure keeps what is shown
    if (!current()) return
    if (error instanceof RequestRejected && error.rejection.status === 404) {
      notFound.value = true
      delta.value = undefined
    }
    return
  }
  if (!current()) return
  if (!read.ok) {
    if (read.rejection.status === 404) {
      notFound.value = true
      delta.value = undefined
    }
    return
  }
  if (read.value.entityId !== null) {
    await router.replace({ path: `/entities/${read.value.entityId}/history`, query: route.query })
    return
  }
  delta.value = read.value
  solution.value = solutionRead
}
useRefreshWhenShown(readAgain)
// an answer for a page that was closed, or one that a newer read overtook, is dropped
let liveReads = 0
let unmounted = false
onBeforeUnmount(() => {
  unmounted = true
})
// the page follows the hint of its solution: an edit of the proposed entity shows at once, a removal as "not available" (US-177)
useLiveView({
  concerns: (event) => delta.value !== undefined && event.type === 'changes' && (event.all || event.solutions.includes(props.solutionId)),
  async reload() {
    const mine = ++liveReads
    await readAgain(() => !unmounted && mine === liveReads, backgroundFetch(props.fetchFn))
    return 2
  },
})

onMounted(async () => {
  await refreshSession(props.fetchFn)
  ready.value = true
  if (!canRead.value) return
  try {
    const [read, solutionRead] = await Promise.all([fetchSolutionDelta(props.solutionId, props.deltaId, props.fetchFn), fetchSolution(props.solutionId, props.fetchFn)])
    if (!read.ok) {
      if (read.rejection.status === 404) notFound.value = true
      else failure.value = rateLimitMessage(read.rejection) ?? t('history.loadFailed')
      return
    }
    if (read.value.entityId !== null) {
      // the go-live gave the delta its entity: the history is the repository's
      await router.replace({ path: `/entities/${read.value.entityId}/history`, query: route.query })
      return
    }
    delta.value = read.value
    solution.value = solutionRead
    if (selectionState.current === undefined) {
      select({ kind: 'entity', deltaId: read.value.id, name: read.value.name, solution: { id: solutionRead.id, name: solutionRead.name } })
    }
  } catch (error) {
    const status = error instanceof RequestRejected ? error.rejection.status : undefined
    if (status === 404) notFound.value = true
    else failure.value = (error instanceof RequestRejected ? rateLimitMessage(error.rejection) : undefined) ?? t('history.loadFailed')
  }
})
</script>

<template>
  <div class="flex flex-col gap-6 p-4 @xl:p-8">
    <BackLink :to="back" data-testid="history-back" class="text-sm text-muted hover:text-default">← {{ backLabel }}</BackLink>

    <UAlert v-if="session.me && !canRead" data-testid="history-no-access" color="neutral" variant="subtle" :description="t('history.noAccess')" />
    <UEmpty v-else-if="notFound" data-testid="history-not-found" icon="i-lucide-search-x" :title="t('history.proposed.notFound')" :description="t('history.proposed.notFoundHint')" />
    <UAlert v-else-if="failure" data-testid="history-failure" color="error" variant="subtle" :description="failure" />

    <template v-if="ready && delta && solution">
      <div class="flex flex-col gap-1">
        <h1 data-testid="history-title" class="text-2xl font-semibold text-highlighted">{{ t('history.title') }}: {{ delta.name }}</h1>
        <p class="text-sm text-muted">{{ t('history.proposed.intro') }}</p>
      </div>
      <HistoryFrame split :state-label="t('history.proposed.in', { solution: solution.name })">
        <ol class="flex flex-col gap-3 border-s-2 border-default ps-4" data-testid="history-versions">
          <li>
            <article class="flex flex-col gap-2 rounded-lg border border-primary bg-default p-4 ring-1 ring-primary" data-testid="history-proposed-entry" aria-current="true">
              <header class="flex flex-wrap items-center gap-x-3 gap-y-1">
                <h2 class="font-semibold text-highlighted">{{ t('history.proposed.entry') }}</h2>
                <UBadge color="info" variant="subtle" :label="t('history.proposed.in', { solution: solution.name })" data-testid="history-proposed-solution" />
              </header>
              <p class="text-sm" data-testid="history-proposed-text">{{ entryText }}</p>
            </article>
          </li>
        </ol>
        <template #state>
          <div class="flex flex-wrap items-center gap-2">
            <h2 class="text-base font-semibold text-highlighted" data-testid="history-state-heading">{{ t('history.proposed.in', { solution: solution.name }) }}</h2>
          </div>
          <section class="@container flex flex-col gap-2 rounded-md bg-elevated p-3" data-testid="history-proposed-state">
            <dl class="grid grid-cols-1 gap-x-3 gap-y-1 text-sm @sm:grid-cols-[12rem_1fr]">
              <dt class="font-medium text-toned">{{ t('history.fields.name') }}</dt>
              <dd data-testid="history-proposed-name">{{ delta.name }}</dd>
              <dt class="font-medium text-toned">{{ t('entityDetails.metatype') }}</dt>
              <dd data-testid="history-proposed-metatype">{{ delta.metatypeName }}</dd>
              <dt class="font-medium text-toned">{{ t('history.fields.description') }}</dt>
              <dd data-testid="history-proposed-description">{{ delta.description || t('diagrams.details.noValue') }}</dd>
              <template v-for="value in delta.properties" :key="value.propertyDefId">
                <dt class="font-medium text-toned">{{ value.label ?? value.propertyName }}</dt>
                <dd :data-testid="`history-proposed-value-${value.propertyName}`"><PropertyValueText :value="value" /></dd>
              </template>
            </dl>
          </section>
        </template>
      </HistoryFrame>
    </template>
  </div>
</template>
