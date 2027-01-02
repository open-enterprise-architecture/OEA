<script setup lang="ts">
import { computed, onMounted, provide, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRouter } from 'vue-router'
import type { DiagramView } from '../../diagram/api/diagramView'
import DiagramCanvas from '../../diagram/components/DiagramCanvas.vue'
import { fetchPortalDiagramView, listPortalEntityConnections } from '../api/portal'
import { rateLimitMessage, RequestRejected } from '../../../shared/api/problem'
import { ENTITY_DETAILS_ENABLED, PORTAL_ENTITY_LINK } from '../../../shared/components/EntityName.vue'
import { backgroundFetch } from '../../../shared/live/backgroundFetch'
import { RetryLater, useLiveView } from '../../../shared/live/useLiveView'
import { refreshSession, session } from '../../../shared/state/session'
import { usePageTitle } from '../../../shared/workspace/pageTitle'
import { useRefreshWhenShown } from '../../../shared/workspace/refresh'

// A diagram read-only in the portal (SCR-052, US-187; design D3 and D4 of us-187-portal-diagrams): the canvas as saved with pan, zoom and
// "Fit", without an action that changes anything. A click selects an entity or connection for the properties panel, a double click or
// Enter opens its portal view in its own tab. `GET /portal/diagrams/{id}` and the connections of the portal are the only reads. The
// page follows the changes of others to the entities it shows.
const props = defineProps<{ id: string; fetchFn?: typeof fetch }>()
// the portal has no "Show details"; its entity names link to the portal view of the entity
provide(ENTITY_DETAILS_ENABLED, false)
provide(PORTAL_ENTITY_LINK, true)
const { t } = useI18n()
const router = useRouter()

const view = ref<DiagramView>()
usePageTitle(() => view.value?.diagram.name)
const state = ref<'loading' | 'loaded' | 'not-found' | 'failed'>('loading')
const failure = ref<string>()
let generation = 0

const canRead = computed(() => session.me?.permissions.some((entry) => entry.permission === 'portal:read') ?? false)
const reader = { connections: listPortalEntityConnections }
const shown = computed(
  () => new Set([...(view.value?.shapes ?? []).map((shape) => shape.entity.id), ...(view.value?.edges ?? []).map((edge) => edge.connection.id)]),
)

async function load() {
  const current = ++generation
  state.value = 'loading'
  failure.value = undefined
  view.value = undefined
  try {
    const found = await fetchPortalDiagramView(props.id, props.fetchFn)
    if (current !== generation) return
    view.value = found
    state.value = found ? 'loaded' : 'not-found'
  } catch (error) {
    if (current !== generation) return
    failure.value = rateLimitMessage(error instanceof RequestRejected ? error.rejection : undefined) ?? t('portal.diagramLoadFailed')
    state.value = 'failed'
  }
}

/** Reads the diagram again; an unchanged answer leaves the canvas as it is, a failure keeps what is shown. */
async function readAgain(still: () => boolean, fetchFn: typeof fetch | undefined) {
  if (!canRead.value || (state.value !== 'loaded' && state.value !== 'not-found')) return
  const current = generation
  const found = await fetchPortalDiagramView(props.id, fetchFn)
  if (!still() || current !== generation) return
  if (JSON.stringify(found) !== JSON.stringify(view.value)) view.value = found
  state.value = found ? 'loaded' : 'not-found'
}
useRefreshWhenShown((current) => readAgain(current, props.fetchFn))
useLiveView({
  concerns(event) {
    if (event.type === 'changes') return state.value === 'loaded' && (event.all || event.entities.some((entry) => shown.value.has(entry.id)))
    return event.type === 'metamodel_updated' || event.type === 'access_changed' || event.type === 'resync'
  },
  async reload() {
    try {
      await readAgain(() => true, backgroundFetch(props.fetchFn))
      return 1
    } catch (error) {
      if (error instanceof RequestRejected && error.rejection.status === 429) throw new RetryLater((error.rejection.retryAfterSeconds ?? 30) * 1000)
      throw error
    }
  },
})

function open(entityId: number) {
  void router.push(`/portal/entities/${entityId}`)
}

onMounted(async () => {
  await refreshSession(props.fetchFn)
  if (canRead.value) await load()
})
watch(
  () => props.id,
  () => {
    if (canRead.value) void load()
  },
)
</script>

<template>
  <div class="flex min-h-full flex-col gap-4 p-4 @xl:p-8">
    <RouterLink to="/portal" data-testid="back-to-portal" class="inline-flex items-center gap-1 text-sm text-muted hover:text-default">
      <UIcon name="i-lucide-arrow-left" class="size-4" aria-hidden="true" />
      {{ t('portal.back') }}
    </RouterLink>
    <UAlert
      v-if="session.loaded && !session.me"
      data-testid="not-logged-in"
      color="neutral"
      variant="subtle"
      :description="t('profile.notLoggedIn')"
      :actions="[{ label: t('login.submit'), to: '/login' }]"
    />
    <UAlert v-else-if="session.me && !canRead" data-testid="no-portal-access" color="neutral" variant="subtle" :description="t('portal.noAccess')" />
    <UEmpty
      v-else-if="state === 'not-found'"
      data-testid="portal-diagram-not-found"
      icon="i-lucide-search-x"
      :title="t('portal.diagramNotFound')"
      :description="t('portal.diagramNotFoundHint')"
      :actions="[{ label: t('portal.back'), to: '/portal' }]"
    />
    <UAlert v-else-if="state === 'failed'" data-testid="portal-diagram-failure" color="error" variant="subtle" :description="failure" />
    <template v-else-if="view">
      <div class="flex flex-col gap-1">
        <h1 data-testid="portal-diagram-title" class="text-2xl font-semibold text-highlighted">{{ view.diagram.name }}</h1>
        <p v-if="view.diagram.description" class="text-sm text-muted">{{ view.diagram.description }}</p>
        <p class="text-sm text-muted" data-testid="portal-diagram-viewpoint">{{ view.viewpoint.name }}</p>
      </div>
      <!-- another diagram in the same page is another canvas -->
      <DiagramCanvas
        :key="view.diagram.id"
        class="min-w-0 flex-1"
        :view="view"
        :version="view.diagram.version"
        :editable="false"
        :interactive="false"
        :reader="reader"
        :fetch-fn="fetchFn"
        @open="open"
      />
    </template>
  </div>
</template>
