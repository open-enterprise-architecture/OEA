<script setup lang="ts">
import { computed, onMounted, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { RequestRejected } from '../../../shared/api/problem'
import { panelVisible } from '../../../shared/layout/panelLayout'
import { RetryLater, useLiveView } from '../../../shared/live/useLiveView'
import { selectionKey, selectionState, type EntitySelection, type ObjectSelection } from '../../../shared/state/selection'
import { useExplorerSelection } from '../../navigation/state/explorerSelection'
import { DIAGRAM_PAGE_SIZE, loadEntities, loadLists, moreDiagrams, ownExplorer, portalExplorer, reloadEntities } from '../state/portalExplorer'

// The browser tab of the explorer of the portal (US-175, design D4 of us-175-portal-frame): the shared catalogs, the diagrams (US-187, in pages of 50) and the
// dashboards the reader may see, with their numbers; a catalog expands to its entities in pages of 50. One click on a catalog, diagram or dashboard selects and
// opens it, one click on an entity selects it and a double click or Enter opens its portal view. It follows the changes of others and
// keeps what is expanded; a collapsed explorer reads nothing. Names are shown as text only.

const props = defineProps<{ fetchFn?: typeof fetch }>()
const emit = defineEmits<{ navigate: [] }>()
const { t } = useI18n()
const { selectEntity, openEntity, selectObject } = useExplorerSelection(() => emit('navigate'))

const visible = computed(() => panelVisible('explorer'))
const catalogs = computed(() => portalExplorer.catalogs ?? [])
const dashboards = computed(() => portalExplorer.dashboards ?? [])
const diagrams = computed(() => portalExplorer.diagrams)
const types = computed(() => new Set(catalogs.value.map((catalog) => catalog.primaryMetatypeId)))

const CATEGORIES = ['catalogs', 'diagrams', 'dashboards'] as const
type Category = (typeof CATEGORIES)[number]
const ICONS: Record<Category, string> = { catalogs: 'i-lucide-table-2', diagrams: 'i-lucide-workflow', dashboards: 'i-lucide-layout-dashboard' }
const count = (category: Category) => (category === 'catalogs' ? catalogs.value.length : category === 'diagrams' ? (diagrams.value?.total ?? 0) : dashboards.value.length)

const open = (key: string) => portalExplorer.expanded.has(key)

function toggle(key: string) {
  if (portalExplorer.expanded.has(key)) portalExplorer.expanded.delete(key)
  else portalExplorer.expanded.add(key)
}

function toggleCatalog(id: string) {
  if (open(id)) {
    portalExplorer.expanded.delete(id)
    return
  }
  portalExplorer.expanded.add(id)
  if (!portalExplorer.lists[id]?.loaded) void loadEntities(id, props.fetchFn)
}

function more(id: string) {
  void loadEntities(id, props.fetchFn)
}

const subjectOf = (kind: ObjectSelection['kind'], id: string, name: string): ObjectSelection => ({ kind, id, name })
const entitySubject = (id: number, name: string): EntitySelection => ({ kind: 'entity', entityId: id, name })
const selected = (subject: EntitySelection | ObjectSelection) => selectionKey(selectionState.current) === selectionKey(subject)

onMounted(() => {
  ownExplorer()
  if (visible.value) void first()
})

/** The first read after mounting; what is there from a former visit stays and is read again in the background. */
async function first() {
  if (portalExplorer.catalogs === undefined) await loadLists(props.fetchFn)
  else live.touch()
  for (const id of portalExplorer.expanded) {
    if (catalogs.value.some((catalog) => catalog.id === id) && !portalExplorer.lists[id]?.loaded) void loadEntities(id, props.fetchFn)
  }
}

watch(visible, (shown) => {
  if (!shown) return
  if (portalExplorer.catalogs === undefined) void loadLists(props.fetchFn)
  else live.touch()
})

const live = useLiveView({
  concerns(event) {
    if (portalExplorer.catalogs === undefined) return false
    if (event.type === 'changes') {
      return event.all || event.catalogs.length > 0 || event.dashboards.length > 0 || event.entities.some((entity) => types.value.has(entity.metatypeId))
    }
    return event.type === 'access_changed'
  },
  busy: () => !visible.value,
  async reload() {
    try {
      let requests = await loadLists(props.fetchFn, true)
      for (const id of [...portalExplorer.expanded]) {
        if (catalogs.value.some((catalog) => catalog.id === id)) requests += await reloadEntities(id, props.fetchFn)
      }
      return requests
    } catch (error) {
      if (error instanceof RequestRejected && error.rejection.status === 429) throw new RetryLater((error.rejection.retryAfterSeconds ?? 30) * 1000)
      throw error
    }
  },
})
</script>

<template>
  <nav data-testid="portal-browser" :aria-label="t('portal.explorer.title')" class="flex flex-col gap-2">
    <p v-if="portalExplorer.failed && portalExplorer.catalogs === undefined" data-testid="portal-browser-failed" class="flex flex-col items-start gap-2 text-sm text-error">
      {{ t('portal.explorer.loadFailed') }}
      <UButton size="xs" color="neutral" variant="outline" :label="t('navigation.retry')" @click="loadLists(fetchFn)" />
    </p>
    <p v-else-if="portalExplorer.loading && portalExplorer.catalogs === undefined" data-testid="portal-browser-loading" class="px-2 text-sm text-muted">{{ t('browser.loading') }}</p>
    <ul v-else-if="portalExplorer.catalogs !== undefined" role="tree" :aria-label="t('portal.explorer.title')">
      <li v-for="category in CATEGORIES" :key="category" data-testid="portal-category" :data-category="category" role="treeitem" :aria-level="1" :aria-expanded="count(category) > 0 ? open(category) : undefined">
        <div class="flex items-center gap-1 rounded-md pe-1 hover:bg-elevated">
          <UButton
            data-testid="portal-toggle"
            size="xs"
            color="neutral"
            variant="ghost"
            :icon="open(category) ? 'i-lucide-chevron-down' : 'i-lucide-chevron-right'"
            :aria-label="t(open(category) ? 'navigation.collapse' : 'navigation.expand', { name: t(`portal.explorer.${category}`) })"
            :class="count(category) > 0 ? '' : 'invisible'"
            :tabindex="count(category) > 0 ? undefined : -1"
            @click="toggle(category)"
          />
          <UIcon :name="ICONS[category]" class="size-4 shrink-0" :class="count(category) === 0 ? 'text-dimmed' : 'text-muted'" aria-hidden="true" />
          <button
            type="button"
            data-testid="portal-category-label"
            class="min-w-0 flex-1 truncate py-1 text-start text-sm"
            :class="count(category) === 0 ? 'text-muted' : 'text-default'"
            :data-empty="count(category) === 0 ? 'true' : undefined"
            @click="count(category) > 0 && toggle(category)"
          >
            {{ t(`portal.explorer.${category}`) }} ({{ count(category) }})
          </button>
        </div>
        <ul v-if="open(category) && count(category) > 0" role="group">
          <template v-if="category === 'catalogs'">
            <li v-for="catalog in catalogs" :key="catalog.id" data-testid="portal-catalog" :data-catalog-id="catalog.id" role="treeitem" :aria-level="2" :aria-expanded="open(catalog.id)">
              <div class="flex items-center gap-1 rounded-md pe-1 hover:bg-elevated" :style="{ paddingInlineStart: '0.75rem' }">
                <UButton
                  data-testid="portal-catalog-toggle"
                  size="xs"
                  color="neutral"
                  variant="ghost"
                  :icon="open(catalog.id) ? 'i-lucide-chevron-down' : 'i-lucide-chevron-right'"
                  :aria-label="t(open(catalog.id) ? 'navigation.collapse' : 'navigation.expand', { name: catalog.name })"
                  @click="toggleCatalog(catalog.id)"
                />
                <UIcon name="i-lucide-table-2" class="size-4 shrink-0 text-muted" aria-hidden="true" />
                <RouterLink
                  data-testid="portal-catalog-link"
                  :to="`/portal/catalogs/${encodeURIComponent(catalog.id)}`"
                  class="min-w-0 flex-1 truncate py-1 text-sm text-default hover:underline"
                  :class="selected(subjectOf('catalog', catalog.id, catalog.name)) ? 'font-semibold text-highlighted' : ''"
                  :aria-current="selected(subjectOf('catalog', catalog.id, catalog.name)) ? 'true' : undefined"
                  @click="selectObject(subjectOf('catalog', catalog.id, catalog.name))"
                >
                  {{ catalog.name }}
                </RouterLink>
              </div>
              <ul v-if="open(catalog.id)" role="group">
                <li
                  v-for="entity in portalExplorer.lists[catalog.id]?.items ?? []"
                  :key="entity.id"
                  data-testid="portal-entity"
                  :data-entity-id="entity.id"
                  role="treeitem"
                  :aria-level="3"
                >
                  <div class="flex items-center gap-1 rounded-md pe-1 hover:bg-elevated" :style="{ paddingInlineStart: '2.25rem' }">
                    <UIcon name="i-lucide-box" class="size-4 shrink-0 text-muted" aria-hidden="true" />
                    <button
                      type="button"
                      data-testid="portal-entity-link"
                      class="min-w-0 flex-1 truncate rounded-sm py-1 text-start text-sm text-default hover:underline"
                      :class="selected(entitySubject(entity.id, entity.name)) ? 'bg-primary/10 font-semibold text-highlighted' : ''"
                      :aria-current="selected(entitySubject(entity.id, entity.name)) ? 'true' : undefined"
                      @click="selectEntity(entitySubject(entity.id, entity.name))"
                      @dblclick="openEntity(entitySubject(entity.id, entity.name))"
                      @keydown.enter.prevent="openEntity(entitySubject(entity.id, entity.name))"
                    >
                      {{ entity.name }}
                    </button>
                  </div>
                </li>
                <li v-if="portalExplorer.lists[catalog.id]?.failed" data-testid="portal-entities-failed" class="flex flex-col items-start gap-1 py-1 text-sm text-error" :style="{ paddingInlineStart: '2.25rem' }">
                  {{ t('portal.explorer.entitiesFailed') }}
                  <UButton size="xs" color="neutral" variant="outline" :label="t('navigation.retry')" @click="more(catalog.id)" />
                </li>
                <li v-else-if="portalExplorer.lists[catalog.id]?.loading || (portalExplorer.lists[catalog.id] === undefined)" data-testid="portal-entities-loading" class="py-1 text-sm text-muted" :style="{ paddingInlineStart: '2.25rem' }">
                  {{ t('browser.loading') }}
                </li>
                <li v-else-if="portalExplorer.lists[catalog.id]!.items.length === 0" data-testid="portal-entities-empty" class="py-1 text-sm text-muted" :style="{ paddingInlineStart: '2.25rem' }">
                  {{ t('portal.explorer.noEntities') }}
                </li>
                <li v-else-if="portalExplorer.lists[catalog.id]!.items.length < portalExplorer.lists[catalog.id]!.total" :style="{ paddingInlineStart: '2.25rem' }">
                  <UButton data-testid="portal-load-more" size="xs" color="neutral" variant="link" :label="t('browser.loadMore')" @click="more(catalog.id)" />
                </li>
              </ul>
            </li>
          </template>
          <template v-else-if="category === 'diagrams'">
            <li v-for="diagram in diagrams?.items ?? []" :key="diagram.id" data-testid="portal-diagram" :data-diagram-id="diagram.id" role="treeitem" :aria-level="2">
              <div class="flex items-center gap-1 rounded-md pe-1 hover:bg-elevated" :style="{ paddingInlineStart: '2.25rem' }">
                <UIcon name="i-lucide-workflow" class="size-4 shrink-0 text-muted" aria-hidden="true" />
                <RouterLink
                  data-testid="portal-diagram-link"
                  :to="`/portal/diagrams/${encodeURIComponent(diagram.id)}`"
                  class="min-w-0 flex-1 truncate py-1 text-sm text-default hover:underline"
                  :class="selected(subjectOf('diagram', diagram.id, diagram.name)) ? 'font-semibold text-highlighted' : ''"
                  :aria-current="selected(subjectOf('diagram', diagram.id, diagram.name)) ? 'true' : undefined"
                  @click="selectObject(subjectOf('diagram', diagram.id, diagram.name))"
                >
                  {{ diagram.name }}
                </RouterLink>
              </div>
            </li>
            <li v-if="portalExplorer.diagramsFailed" data-testid="portal-diagrams-more-failed" class="py-1 text-sm text-error" :style="{ paddingInlineStart: '2.25rem' }">{{ t('portal.diagramsLoadFailed') }}</li>
            <li v-if="diagrams && diagrams.page * DIAGRAM_PAGE_SIZE < diagrams.total" :style="{ paddingInlineStart: '2.25rem' }">
              <UButton data-testid="portal-diagrams-more" size="xs" color="neutral" variant="link" :loading="portalExplorer.diagramsLoading" :label="t('browser.loadMore')" @click="moreDiagrams(fetchFn)" />
            </li>
          </template>
          <template v-else>
            <li v-for="dashboard in dashboards" :key="dashboard.id" data-testid="portal-dashboard" :data-dashboard-id="dashboard.id" role="treeitem" :aria-level="2">
              <div class="flex items-center gap-1 rounded-md pe-1 hover:bg-elevated" :style="{ paddingInlineStart: '2.25rem' }">
                <UIcon name="i-lucide-layout-dashboard" class="size-4 shrink-0 text-muted" aria-hidden="true" />
                <RouterLink
                  data-testid="portal-dashboard-link"
                  :to="`/portal/dashboards/${encodeURIComponent(dashboard.id)}`"
                  class="min-w-0 flex-1 truncate py-1 text-sm text-default hover:underline"
                  :class="selected(subjectOf('dashboard', dashboard.id, dashboard.name)) ? 'font-semibold text-highlighted' : ''"
                  :aria-current="selected(subjectOf('dashboard', dashboard.id, dashboard.name)) ? 'true' : undefined"
                  @click="selectObject(subjectOf('dashboard', dashboard.id, dashboard.name))"
                >
                  {{ dashboard.name }}
                </RouterLink>
                <UBadge v-if="dashboard.scope === 'personal'" data-testid="portal-dashboard-personal" color="neutral" variant="outline" size="sm" :label="t('portal.explorer.personal')" />
              </div>
            </li>
          </template>
        </ul>
      </li>
    </ul>
  </nav>
</template>
