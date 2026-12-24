<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { fetchCatalog } from '../features/catalog/api/catalogs'
import { fetchDashboard } from '../features/dashboard/api/dashboards'
import { fetchDiagram } from '../features/diagram/api/diagrams'
import { currentLanguage } from '../i18n'
import { backgroundFetch } from '../shared/live/backgroundFetch'
import { useLiveView } from '../shared/live/useLiveView'
import { selectionKey, type ObjectSelection } from '../shared/state/selection'

// The properties of a selected diagram, catalog or dashboard, read-only (US-170 AC2, design D5 of us-170-main-window):
// name, description, scope or viewpoint, owner or creator and the last change, as far as the read of its page returns
// them, with a link "Open". An object that may not be read shows as not available. A hidden panel reads nothing.
const props = defineProps<{ subject: ObjectSelection; visible: boolean; fetchFn?: typeof fetch }>()
const { t } = useI18n()

interface Facts {
  name: string
  description: string
  rows: { label: string; value: string }[]
}

const facts = ref<Facts>()
const state = ref<'idle' | 'loading' | 'ready' | 'failed' | 'gone'>('idle')
let generation = 0
let loadedKey: string | undefined

const key = computed(() => selectionKey(props.subject)!)
const route = computed(() => `/${props.subject.kind}s/${encodeURIComponent(props.subject.id)}`)

function time(value: string): string {
  return new Intl.DateTimeFormat(currentLanguage(), { dateStyle: 'medium', timeStyle: 'short' }).format(new Date(value))
}

async function read(fetchFn?: typeof fetch): Promise<Facts | undefined> {
  const { kind, id } = props.subject
  if (kind === 'diagram') {
    const diagram = await fetchDiagram(id, fetchFn)
    return diagram && {
      name: diagram.name,
      description: diagram.description ?? '',
      rows: [
        { label: t('mainWindow.properties.viewpoint'), value: diagram.viewpoint.name },
        { label: t('mainWindow.properties.createdBy'), value: diagram.createdBy.displayName },
        { label: t('mainWindow.properties.lastChange'), value: time(diagram.updatedAt) },
      ],
    }
  }
  if (kind === 'catalog') {
    const catalog = await fetchCatalog(id, fetchFn)
    return catalog && {
      name: catalog.name,
      description: catalog.description,
      rows: [
        { label: t('mainWindow.properties.scope'), value: catalog.scope === 'personal' ? t('navigation.personal') : catalog.primaryMetatypeName },
        { label: t('mainWindow.properties.createdBy'), value: catalog.createdBy.displayName },
        { label: t('mainWindow.properties.lastChange'), value: time(catalog.lastModifiedAt) },
      ],
    }
  }
  const dashboard = await fetchDashboard(id, fetchFn)
  return dashboard && {
    name: dashboard.name,
    description: dashboard.description,
    rows: [
      { label: t('mainWindow.properties.scope'), value: dashboard.scope },
      { label: t('mainWindow.properties.owner'), value: dashboard.owner.displayName },
    ],
  }
}

async function load() {
  const current = ++generation
  loadedKey = key.value
  facts.value = undefined
  state.value = 'loading'
  try {
    const value = await read(props.fetchFn)
    if (current !== generation) return
    facts.value = value
    state.value = value ? 'ready' : 'gone'
  } catch {
    if (current === generation) state.value = 'failed'
  }
}

watch(
  [key, () => props.visible],
  ([, visible]) => {
    if (visible && loadedKey !== key.value) void load()
  },
  { immediate: true },
)
watch(key, () => {
  if (!props.visible) {
    generation += 1
    facts.value = undefined
    state.value = 'idle'
    loadedKey = undefined
  }
})

// changes of others; a hidden panel remembers the hint and reads when it shows
useLiveView({
  concerns(event) {
    if (loadedKey !== key.value) return false
    if (event.type === 'changes') {
      const { kind, id } = props.subject
      // the stream names no diagrams: they are read again with the next `all`, `resync` or selection
      return event.all || (kind === 'catalog' && event.catalogs.includes(id)) || (kind === 'dashboard' && event.dashboards.includes(id))
    }
    return event.type === 'metamodel_updated' || event.type === 'access_changed'
  },
  busy: () => !props.visible,
  async reload() {
    const current = generation
    const value = await read(backgroundFetch(props.fetchFn))
    if (current !== generation) return
    facts.value = value
    state.value = value ? 'ready' : 'gone'
  },
})
</script>

<template>
  <section class="flex flex-col gap-3 text-sm" data-testid="object-properties" :aria-label="t(`mainWindow.properties.kind.${subject.kind}`)" :aria-busy="state === 'loading'">
    <div class="flex flex-col gap-1">
      <p class="text-xs font-medium text-muted" data-testid="properties-heading">{{ t(`mainWindow.properties.kind.${subject.kind}`) }}</p>
      <h3 class="break-words text-base font-semibold text-highlighted" data-testid="properties-name">{{ facts?.name ?? subject.name }}</h3>
    </div>
    <div>
      <UButton :to="route" data-testid="properties-open" size="xs" color="neutral" variant="outline" icon="i-lucide-external-link" :label="t('mainWindow.properties.openObject')" />
    </div>
    <p v-if="state === 'loading'" class="text-muted" data-testid="properties-loading">{{ t('mainWindow.properties.loading') }}</p>
    <UAlert v-else-if="state === 'failed'" color="error" variant="subtle" data-testid="properties-failed" :description="t('mainWindow.properties.failed')" />
    <UAlert v-else-if="state === 'gone'" color="neutral" variant="subtle" data-testid="properties-gone" :description="t('mainWindow.properties.notAvailable')" />
    <dl v-else-if="facts" class="grid grid-cols-[max-content_1fr] gap-x-4 gap-y-2">
      <dt class="text-muted">{{ t('mainWindow.properties.description') }}</dt>
      <dd data-testid="properties-description">{{ facts.description || t('mainWindow.properties.noDescription') }}</dd>
      <template v-for="row in facts.rows" :key="row.label">
        <dt class="text-muted">{{ row.label }}</dt>
        <dd>{{ row.value }}</dd>
      </template>
    </dl>
  </section>
</template>
