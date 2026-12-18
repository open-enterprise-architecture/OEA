<script setup lang="ts">
import { onBeforeUnmount, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import EntityName from '../../../shared/components/EntityName.vue'
import { CANVAS_LIMITS, searchDiagramEntities, type DiagramEntity } from '../api/diagramView'
import { rateLimitMessage } from '../../../shared/api/problem'
import { isDeletionPending } from '../../../shared/state/pendingDeletion'

// "Add existing" (SCR-021, US-074 AC1; design D6 of us-074-diagram-canvas): searches the entities
// the viewpoint of the diagram allows by name and hands the chosen one to the canvas.
// Without a network (the request fails, US-164, design D10 of us-164-offline-diagram-editing) it searches the entities this page knows: those the
// view shows (`known`) and the results of earlier searches, kept in memory. An entity whose deletion is pending is listed greyed out and cannot be chosen.
const props = defineProps<{ diagramId: string; fetchFn?: typeof fetch; known?: DiagramEntity[] }>()
const open = defineModel<boolean>('open', { required: true })
const emit = defineEmits<{ pick: [entity: DiagramEntity] }>()
const { t } = useI18n()

/** The wait after the last keystroke before the search runs, in ms. */
const DEBOUNCE_MS = 300

const query = ref('')
const entities = ref<DiagramEntity[]>([])
const page = ref(0)
const totalPages = ref(0)
const loading = ref(false)
const searched = ref(false)
const failure = ref<string>()
/** the results of the searches of this page, for the search without a network */
const seen = new Map<number, DiagramEntity>()
const offlineList = ref(false)
let timer: ReturnType<typeof setTimeout> | undefined
let generation = 0

async function run(next: number) {
  const current = ++generation
  loading.value = true
  failure.value = undefined
  try {
    const outcome = await searchDiagramEntities(props.diagramId, { q: query.value, page: next }, props.fetchFn)
    if (current !== generation) {
      return
    }
    offlineList.value = false
    if (outcome.ok) {
      outcome.value.items.forEach((entity) => seen.set(entity.id, entity))
      entities.value = next === 0 ? outcome.value.items : [...entities.value, ...outcome.value.items]
      page.value = next
      totalPages.value = outcome.value.page.totalPages
      searched.value = true
    } else {
      failure.value = rateLimitMessage(outcome.rejection) ?? t('diagrams.canvas.searchFailed')
    }
  } catch {
    if (current === generation) {
      searchKnown()
    }
  } finally {
    if (current === generation) {
      loading.value = false
    }
  }
}

/** The request failed: the entities of the page that contain the text; a text over the limit of the search is refused as it is online. */
function searchKnown() {
  offlineList.value = true
  page.value = 0
  totalPages.value = 0
  if (query.value.length > CANVAS_LIMITS.search) {
    entities.value = []
    searched.value = false
    failure.value = t('diagrams.canvas.searchFailed')
    return
  }
  const text = query.value.toLocaleLowerCase()
  const all = new Map<number, DiagramEntity>(seen)
  props.known?.forEach((entity) => all.set(entity.id, entity))
  entities.value = [...all.values()].filter((entity) => entity.name.toLocaleLowerCase().includes(text))
  searched.value = true
}

function schedule() {
  clearTimeout(timer)
  timer = setTimeout(() => run(0), DEBOUNCE_MS)
}

watch(open, (value) => {
  if (value) {
    query.value = ''
    entities.value = []
    searched.value = false
    void run(0)
  } else {
    clearTimeout(timer)
  }
})

onBeforeUnmount(() => clearTimeout(timer))

function pick(entity: DiagramEntity) {
  if (isDeletionPending(entity.id)) return
  open.value = false
  emit('pick', entity)
}
</script>

<template>
  <UModal v-model:open="open" :title="t('diagrams.canvas.addExistingTitle')" :description="t('diagrams.canvas.addExistingHint')">
    <template #body>
      <div class="flex flex-col gap-3" data-testid="add-existing-dialog">
        <UFormField :label="t('diagrams.canvas.searchLabel')">
          <UInput
            v-model="query"
            class="w-full"
            :maxlength="CANVAS_LIMITS.search"
            icon="i-lucide-search"
            data-testid="add-existing-query"
            @update:model-value="schedule"
          />
        </UFormField>
        <UAlert v-if="offlineList" data-testid="add-existing-offline" color="warning" variant="subtle" role="status" :description="t('diagrams.offline.knownOnly')" />
        <UAlert v-if="failure" data-testid="add-existing-failure" color="error" variant="subtle" :description="failure" />
        <p v-else-if="searched && entities.length === 0" class="text-sm text-muted" data-testid="add-existing-empty">{{ t('diagrams.canvas.noMatches') }}</p>
        <ul v-if="entities.length > 0" class="flex max-h-72 flex-col overflow-y-auto" data-testid="add-existing-results">
          <li v-for="entity in entities" :key="entity.id">
            <button
              type="button"
              class="flex w-full items-center gap-2 rounded-md px-2 py-1.5 text-start text-sm hover:bg-elevated focus-visible:outline-2 focus-visible:outline-primary disabled:cursor-not-allowed disabled:text-muted disabled:opacity-60 disabled:hover:bg-transparent"
              :data-testid="`add-existing-${entity.id}`"
              :disabled="isDeletionPending(entity.id)"
              :aria-disabled="isDeletionPending(entity.id)"
              @click="pick(entity)"
            >
              <span class="rounded-sm bg-elevated px-1 font-mono text-xs text-toned">{{ entity.metatype.abbreviation }}</span>
              <EntityName :entity-id="entity.id" :name="entity.name" :focusable="false" class="min-w-0 flex-1 truncate" />
              <span class="text-xs text-muted">{{ entity.metatype.name }}</span>
              <span v-if="isDeletionPending(entity.id)" class="text-xs text-warning" :data-testid="`add-existing-pending-${entity.id}`">{{ t('diagrams.offline.deletionPending') }}</span>
            </button>
          </li>
        </ul>
        <div class="flex justify-between gap-2">
          <UButton v-if="page + 1 < totalPages" data-testid="add-existing-more" color="neutral" variant="outline" :loading="loading" :label="t('diagrams.loadMore')" @click="run(page + 1)" />
          <UButton class="ms-auto" data-testid="add-existing-cancel" color="neutral" variant="ghost" :label="t('common.cancel')" @click="open = false" />
        </div>
      </div>
    </template>
  </UModal>
</template>
