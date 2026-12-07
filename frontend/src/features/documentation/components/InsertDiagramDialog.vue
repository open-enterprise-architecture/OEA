<script setup lang="ts">
import { ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { fetchDiagrams, type Diagram } from '../../diagram/api/diagrams'

// "Insert diagram" of the chapter editor (design D7 of us-071-entity-documentation): a search of the diagrams by name,
// which inserts an `oea-diagram` block with the ID of the chosen one.
const props = defineProps<{ fetchFn?: typeof fetch }>()
const open = defineModel<boolean>('open', { required: true })
const emit = defineEmits<{ pick: [diagram: Diagram] }>()
const { t } = useI18n()

const query = ref('')
const items = ref<Diagram[]>([])
const state = ref<'idle' | 'loading' | 'failed'>('idle')
let generation = 0
let timer: ReturnType<typeof setTimeout> | undefined

async function search() {
  const current = ++generation
  state.value = 'loading'
  const outcome = await fetchDiagrams({ q: query.value, pageSize: 20 }, props.fetchFn)
  if (current !== generation) return
  if (outcome.ok) {
    items.value = outcome.value.items
    state.value = 'idle'
  } else {
    items.value = []
    state.value = 'failed'
  }
}

watch(open, (value) => {
  if (value) {
    query.value = ''
    void search()
  }
})
watch(query, () => {
  clearTimeout(timer)
  timer = setTimeout(() => void search(), 250)
})

function pick(diagram: Diagram) {
  emit('pick', diagram)
  open.value = false
}
</script>

<template>
  <UModal v-model:open="open" :title="t('documentation.insertDiagram.title')" :description="t('documentation.insertDiagram.description')">
    <template #body>
      <div class="flex flex-col gap-3" data-testid="insert-diagram">
        <UInput v-model="query" :placeholder="t('documentation.insertDiagram.search')" :aria-label="t('documentation.insertDiagram.search')" :maxlength="200" icon="i-lucide-search" data-testid="insert-diagram-search" />
        <p v-if="state === 'loading'" class="text-sm text-muted">{{ t('documentation.loading') }}</p>
        <p v-else-if="state === 'failed'" class="text-sm text-error" role="alert">{{ t('documentation.insertDiagram.failed') }}</p>
        <p v-else-if="items.length === 0" class="text-sm text-muted" data-testid="insert-diagram-empty">{{ t('documentation.insertDiagram.none') }}</p>
        <ul v-else class="flex flex-col gap-1">
          <li v-for="diagram in items" :key="diagram.id">
            <button type="button" class="flex w-full items-center justify-between gap-2 rounded-md px-2 py-1.5 text-start text-sm hover:bg-elevated" data-testid="insert-diagram-item" @click="pick(diagram)">
              <span class="font-medium">{{ diagram.name }}</span>
              <span class="text-xs text-muted">{{ diagram.viewpoint.name }}</span>
            </button>
          </li>
        </ul>
      </div>
    </template>
  </UModal>
</template>
