<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRoute, useRouter } from 'vue-router'
import { RequestRejected, type Rejection } from '../../../shared/api/problem'
import { currentLanguage } from '../../../i18n'
import { refreshSession, session } from '../../../shared/state/session'
import { useRefreshWhenShown } from '../../../shared/workspace/refresh'
import {
  ACTOR_TYPES,
  CATEGORIES,
  MAX_EVENT_TYPES,
  MIN_ACTOR_SEARCH,
  OUTCOMES,
  SEVERITIES,
  fetchAuditEvents,
  searchAuditActors,
  type AuditActor,
  type AuditEventSummary,
} from '../api/auditLog'
import AuditEventDetails from '../components/AuditEventDetails.vue'
import { KNOWN_EVENT_TYPES, NO_FILTERS, fromRoute, isFiltered, periodReversed, toQuery, toRoute, type AuditFilters } from '../state/auditFilters'
import { actorText, actorTypeLabel, categoryLabel, eventLabel, objectText, outcomeLabel, problemText, severityLabel } from '../state/labels'

// SCR-074 "Audit log" (US-182, REQ-228; design D2 to D6 of us-182-read-audit-log): the audit events latest first with filters kept in the
// query of the route, "Load more" with a cursor, "Refresh", and the details of an event beside the list. Needs audit:read. Nothing here changes
// an event; reading is recorded by the backend once per session.
const props = defineProps<{ fetchFn?: typeof fetch }>()
const { t } = useI18n()
const route = useRoute()
const router = useRouter()

const ANY = '__any__'

const canRead = computed(() => (session.me?.permissions ?? []).some((entry) => entry.permission === 'audit:read'))
const canOpenHistory = computed(() => (session.me?.permissions ?? []).some((entry) => entry.permission === 'entity:read'))

const filters = ref<AuditFilters>(fromRoute(route.query))
const events = ref<AuditEventSummary[]>([])
const cursor = ref<string | null>(null)
const loaded = ref(false)
const loading = ref(false)
const failure = ref<string>()
const loadMoreFailure = ref<string>()
const selected = ref<AuditEventSummary>()

/** The result of the latest read; an older one that finishes later is dropped. */
let generation = 0

function problem(rejection: Rejection | undefined, fallback: string): string {
  return problemText(rejection, fallback)
}

async function load() {
  const current = ++generation
  loading.value = true
  failure.value = undefined
  loadMoreFailure.value = undefined
  try {
    const outcome = await fetchAuditEvents(toQuery(filters.value), undefined, props.fetchFn)
    if (current !== generation) return
    if (outcome.ok) {
      events.value = outcome.value.items
      cursor.value = outcome.value.nextCursor
      if (selected.value && !events.value.some((item) => item.id === selected.value?.id)) selected.value = undefined
    } else {
      events.value = []
      cursor.value = null
      failure.value = problem(outcome.rejection, t('auditLog.loadFailed'))
    }
  } catch (error) {
    if (current !== generation) return
    events.value = []
    cursor.value = null
    failure.value = problem(error instanceof RequestRejected ? error.rejection : undefined, t('auditLog.loadFailed'))
  } finally {
    if (current === generation) {
      loading.value = false
      loaded.value = true
    }
  }
}

async function loadMore() {
  if (!cursor.value || loading.value) return
  const current = generation
  loading.value = true
  loadMoreFailure.value = undefined
  try {
    const outcome = await fetchAuditEvents(toQuery(filters.value), cursor.value, props.fetchFn)
    if (current !== generation) return
    if (outcome.ok) {
      events.value = [...events.value, ...outcome.value.items]
      cursor.value = outcome.value.nextCursor
    } else {
      loadMoreFailure.value = problem(outcome.rejection, t('auditLog.loadFailed'))
    }
  } catch (error) {
    if (current !== generation) return
    loadMoreFailure.value = problem(error instanceof RequestRejected ? error.rejection : undefined, t('auditLog.loadFailed'))
  } finally {
    if (current === generation) loading.value = false
  }
}

/** A change of the filters: the route keeps them, and the list starts again. */
function apply(next: AuditFilters) {
  filters.value = next
  void router.replace({ query: toRoute(next) })
  if (periodReversed(next)) {
    generation++
    events.value = []
    cursor.value = null
    failure.value = undefined
    loaded.value = true
    return
  }
  void load()
}

function change(patch: Partial<AuditFilters>) {
  apply({ ...filters.value, ...patch })
}

function reset() {
  actorQuery.value = ''
  actors.value = []
  apply({ ...NO_FILTERS, eventTypes: [], severities: [] })
}

// the filters of a route that changes while the page stays (a link, the back button)
watch(
  () => route.query,
  (query) => {
    if (route.name !== 'audit-log') return
    const next = fromRoute(query)
    // compared by the route form: the key order of the filters after "Reset filters" differs from the one read from a route
    if (JSON.stringify(toRoute(next)) !== JSON.stringify(toRoute(filters.value))) {
      filters.value = next
      void load()
    }
  },
)

onMounted(async () => {
  await refreshSession(props.fetchFn)
  if (!canRead.value) {
    loaded.value = true
    return
  }
  if (periodReversed(filters.value)) {
    loaded.value = true
    return
  }
  await load()
})

/** The refresh when the tab is shown again: a failure keeps the list. */
async function readAgain(current: () => boolean) {
  if (!canRead.value || loading.value || periodReversed(filters.value)) return
  const outcome = await fetchAuditEvents(toQuery(filters.value), undefined, props.fetchFn, true)
  if (!current() || !outcome.ok) return
  events.value = outcome.value.items
  cursor.value = outcome.value.nextCursor
}
useRefreshWhenShown(readAgain, { busy: () => loading.value })

// the actor
const actorQuery = ref('')
const actors = ref<AuditActor[]>([])
const actorFailure = ref(false)
let search = 0

const searchableKind = computed(() => filters.value.actorType !== undefined && ['person', 'service-account', 'system-admin-account'].includes(filters.value.actorType))
const kindItems = computed(() => [
  { label: t('auditLog.filters.actorAny'), value: ANY },
  ...ACTOR_TYPES.map((type) => ({ label: actorTypeLabel(type), value: type })),
])

function chooseKind(value: string) {
  actorQuery.value = ''
  actors.value = []
  change({ actorType: value === ANY ? undefined : (value as AuditFilters['actorType']), actorRef: undefined, actorName: undefined })
}

async function searchActors(text: string) {
  actorQuery.value = text
  const current = ++search
  actorFailure.value = false
  if (text.trim().length < MIN_ACTOR_SEARCH) {
    actors.value = []
    return
  }
  const kind = filters.value.actorType
  if (kind !== 'person' && kind !== 'service-account' && kind !== 'system-admin-account') return
  try {
    const found = await searchAuditActors(text.trim(), kind, props.fetchFn)
    if (current === search) actors.value = found
  } catch {
    if (current === search) {
      actors.value = []
      actorFailure.value = true
    }
  }
}

function chooseActor(actor: AuditActor) {
  actorQuery.value = ''
  actors.value = []
  change({ actorType: actor.actorType, actorRef: actor.actorRef, actorName: actor.name })
}

function clearActor() {
  change({ actorRef: undefined, actorName: undefined })
}

// the other filters
const eventTypeItems = computed(() =>
  KNOWN_EVENT_TYPES.map((type) => ({ label: eventLabel(type), value: type })).sort((a, b) => a.label.localeCompare(b.label, currentLanguage())),
)
const categoryItems = computed(() => [{ label: t('auditLog.filters.any'), value: ANY }, ...CATEGORIES.map((value) => ({ label: categoryLabel(value), value }))])
const outcomeItems = computed(() => [{ label: t('auditLog.filters.any'), value: ANY }, ...OUTCOMES.map((value) => ({ label: outcomeLabel(value), value }))])
const severityItems = computed(() => SEVERITIES.map((value) => ({ label: severityLabel(value), value })))

function chooseEventTypes(values: string[]) {
  change({ eventTypes: values.slice(0, MAX_EVENT_TYPES) })
}

const reversed = computed(() => periodReversed(filters.value))
const filtered = computed(() => isFiltered(filters.value))
const actorLabel = computed(() => filters.value.actorName ?? filters.value.actorRef ?? '')

function time(value: string): string {
  return new Intl.DateTimeFormat(currentLanguage(), { dateStyle: 'medium', timeStyle: 'medium' }).format(new Date(value))
}

function select(event: AuditEventSummary) {
  selected.value = event
}

/** The arrow keys move the focus to the row above or below; one tab stop for the table. */
function move(event: KeyboardEvent, step: number) {
  const row = event.currentTarget as HTMLElement
  const rows = Array.from(row.parentElement?.children ?? []) as HTMLElement[]
  rows[rows.indexOf(row) + step]?.focus()
}
</script>

<template>
  <div class="mx-auto flex max-w-7xl flex-col gap-6 p-8 @container">
    <div class="flex flex-wrap items-start justify-between gap-4">
      <div class="flex flex-col gap-1">
        <h1 class="text-2xl font-semibold text-highlighted">{{ t('auditLog.title') }}</h1>
        <p class="text-sm text-muted">{{ t('auditLog.intro') }}</p>
      </div>
      <UButton
        v-if="canRead"
        data-testid="audit-refresh"
        color="neutral"
        variant="outline"
        icon="i-lucide-refresh-cw"
        :loading="loading"
        :label="t('auditLog.refresh')"
        :disabled="reversed"
        @click="load"
      />
    </div>

    <UAlert
      v-if="session.loaded && !session.me"
      data-testid="not-logged-in"
      color="neutral"
      variant="subtle"
      :description="t('profile.notLoggedIn')"
      :actions="[{ label: t('login.submit'), to: '/login' }]"
    />
    <UAlert v-else-if="session.me && !canRead" data-testid="no-audit-access" color="neutral" variant="subtle" :description="t('auditLog.noAccess')" />

    <template v-if="canRead">
      <form class="grid grid-cols-1 gap-4 rounded-lg border border-default p-4 @3xl:grid-cols-3" data-testid="audit-filters" :aria-label="t('auditLog.filters.heading')" @submit.prevent>
        <UFormField :label="t('auditLog.filters.from')" :error="reversed ? t('auditLog.filters.periodReversed') : undefined">
          <UInput :model-value="filters.from" type="date" data-testid="audit-from" class="w-full" @update:model-value="(value: string) => change({ from: value })" />
        </UFormField>
        <UFormField :label="t('auditLog.filters.to')">
          <UInput :model-value="filters.to" type="date" data-testid="audit-to" class="w-full" @update:model-value="(value: string) => change({ to: value })" />
        </UFormField>
        <UFormField :label="t('auditLog.filters.actorKind')">
          <USelect :model-value="filters.actorType ?? ANY" :items="kindItems" value-key="value" data-testid="audit-actor-kind" class="w-full" @update:model-value="chooseKind" />
        </UFormField>
        <UFormField v-if="searchableKind" :label="t('auditLog.filters.actor')" :hint="t('auditLog.filters.actorSearchHint')" class="@3xl:col-span-2">
          <div v-if="filters.actorRef" class="flex items-center gap-2" data-testid="audit-actor-chosen">
            <UBadge color="primary" variant="subtle" :label="actorLabel" />
            <UButton data-testid="audit-actor-clear" size="sm" color="neutral" variant="ghost" icon="i-lucide-x" :aria-label="t('auditLog.filters.actorClear')" @click="clearActor" />
          </div>
          <div v-else class="flex flex-col gap-1">
            <UInput :model-value="actorQuery" data-testid="audit-actor-search" :placeholder="t('auditLog.filters.actorSearch')" class="w-full" @update:model-value="searchActors" />
            <ul v-if="actors.length > 0" class="rounded-md border border-default" data-testid="audit-actor-results">
              <li v-for="actor in actors" :key="`${actor.actorType}:${actor.actorRef}`">
                <button type="button" data-testid="audit-actor-result" class="w-full px-3 py-1 text-left text-sm hover:bg-elevated" @click="chooseActor(actor)">{{ actor.name }}</button>
              </li>
            </ul>
            <p v-else-if="actorQuery.trim().length >= MIN_ACTOR_SEARCH && !actorFailure" class="text-xs text-muted" data-testid="audit-actor-none">{{ t('auditLog.filters.actorNoResults') }}</p>
            <p v-if="actorFailure" class="text-xs text-error" data-testid="audit-actor-failed">{{ t('auditLog.loadFailed') }}</p>
          </div>
        </UFormField>
        <UFormField :label="t('auditLog.filters.eventTypes')" :hint="t('auditLog.filters.eventTypesHint')" class="@3xl:col-span-3">
          <USelectMenu
            :model-value="filters.eventTypes"
            :items="eventTypeItems"
            value-key="value"
            multiple
            :placeholder="t('auditLog.filters.eventTypesPlaceholder')"
            data-testid="audit-event-types"
            :ui="{ placeholder: 'text-muted' }"
            class="w-full"
            @update:model-value="chooseEventTypes"
          />
        </UFormField>
        <UFormField :label="t('auditLog.filters.category')">
          <USelect :model-value="filters.category ?? ANY" :items="categoryItems" value-key="value" data-testid="audit-category" class="w-full" @update:model-value="(value: string) => change({ category: value === ANY ? undefined : (value as AuditFilters['category']) })" />
        </UFormField>
        <UFormField :label="t('auditLog.filters.severity')">
          <USelectMenu
            :model-value="filters.severities"
            :items="severityItems"
            value-key="value"
            multiple
            :placeholder="t('auditLog.filters.any')"
            data-testid="audit-severity"
            :ui="{ placeholder: 'text-muted' }"
            class="w-full"
            @update:model-value="(values: AuditFilters['severities']) => change({ severities: values })"
          />
        </UFormField>
        <UFormField :label="t('auditLog.filters.outcome')">
          <USelect :model-value="filters.outcome ?? ANY" :items="outcomeItems" value-key="value" data-testid="audit-outcome" class="w-full" @update:model-value="(value: string) => change({ outcome: value === ANY ? undefined : (value as AuditFilters['outcome']) })" />
        </UFormField>
        <div class="flex items-end @3xl:col-span-3">
          <UButton data-testid="audit-reset" color="neutral" variant="ghost" icon="i-lucide-filter-x" :label="t('auditLog.resetFilters')" :disabled="!filtered" @click="reset" />
        </div>
      </form>

      <UAlert v-if="failure" data-testid="audit-load-failure" color="error" variant="subtle" :description="failure" />
      <p v-else-if="loading && !loaded" class="text-sm text-muted" data-testid="audit-loading">{{ t('auditLog.loading') }}</p>

      <div v-if="loaded && !failure && !reversed" class="flex flex-col gap-6 @4xl:flex-row">
        <div class="flex min-w-0 flex-1 flex-col gap-3">
          <div v-if="events.length === 0" class="flex flex-col items-start gap-2" data-testid="audit-empty">
            <p class="text-sm text-muted">{{ filtered ? t('auditLog.emptyFiltered') : t('auditLog.empty') }}</p>
            <UButton v-if="filtered" data-testid="audit-empty-reset" color="neutral" variant="outline" :label="t('auditLog.resetFilters')" @click="reset" />
          </div>
          <div v-else class="overflow-x-auto rounded-lg border border-default">
            <table class="w-full text-left text-sm" data-testid="audit-table" :aria-label="t('auditLog.listLabel')">
              <thead class="bg-elevated text-toned">
                <tr>
                  <th class="whitespace-nowrap px-3 py-2 font-medium">{{ t('auditLog.columns.time') }}</th>
                  <th class="whitespace-nowrap px-3 py-2 font-medium">{{ t('auditLog.columns.actor') }}</th>
                  <th class="whitespace-nowrap px-3 py-2 font-medium">{{ t('auditLog.columns.event') }}</th>
                  <th class="whitespace-nowrap px-3 py-2 font-medium">{{ t('auditLog.columns.object') }}</th>
                  <th class="whitespace-nowrap px-3 py-2 font-medium">{{ t('auditLog.columns.severity') }}</th>
                  <th class="whitespace-nowrap px-3 py-2 font-medium">{{ t('auditLog.columns.outcome') }}</th>
                </tr>
              </thead>
              <tbody class="divide-y divide-default">
                <tr
                  v-for="(event, index) in events"
                  :key="event.id"
                  data-testid="audit-row"
                  :data-id="event.id"
                  :aria-selected="selected?.id === event.id"
                  :tabindex="index === 0 || selected?.id === event.id ? 0 : -1"
                  class="cursor-pointer hover:bg-elevated focus-visible:outline-2 focus-visible:outline-primary"
                  :class="{ 'bg-elevated': selected?.id === event.id }"
                  @click="select(event)"
                  @keydown.enter.prevent="select(event)"
                  @keydown.down.prevent="move($event, 1)"
                  @keydown.up.prevent="move($event, -1)"
                >
                  <td class="whitespace-nowrap px-3 py-2 align-top">{{ time(event.occurredAt) }}</td>
                  <td class="px-3 py-2 align-top break-words">{{ actorText(event) }}</td>
                  <td class="px-3 py-2 align-top">{{ eventLabel(event.eventType) }}</td>
                  <td class="px-3 py-2 align-top break-words">{{ objectText(event) }}</td>
                  <td class="px-3 py-2 align-top"><UBadge size="sm" :color="event.severity === 'info' ? 'neutral' : event.severity === 'warning' ? 'warning' : 'error'" variant="subtle" :label="severityLabel(event.severity)" /></td>
                  <td class="px-3 py-2 align-top"><UBadge size="sm" :color="event.outcome === 'success' ? 'success' : 'error'" variant="subtle" :label="outcomeLabel(event.outcome)" /></td>
                </tr>
              </tbody>
            </table>
          </div>
          <UAlert v-if="loadMoreFailure" data-testid="audit-more-failure" color="error" variant="subtle" :description="loadMoreFailure" />
          <div v-if="cursor" class="flex">
            <UButton data-testid="audit-more" color="neutral" variant="outline" :loading="loading" :label="t('auditLog.loadMore')" @click="loadMore" />
          </div>
        </div>
        <div v-if="selected" class="w-full @4xl:w-96 @4xl:shrink-0">
          <AuditEventDetails :event-id="selected.id" :target-name="selected.targetName" :history-allowed="canOpenHistory" :fetch-fn="fetchFn" @close="selected = undefined" />
        </div>
      </div>
    </template>
  </div>
</template>
