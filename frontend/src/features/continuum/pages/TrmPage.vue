<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRoute, useRouter } from 'vue-router'
import { setEntityParent } from '../../../shared/api/navigation'
import { rateLimitMessage } from '../../../shared/api/problem'
import { session } from '../../../shared/state/session'
import ContinuumTabs from '../components/ContinuumTabs.vue'
import TrmCategoryForm from '../components/TrmCategoryForm.vue'
import TrmDeleteDialog from '../components/TrmDeleteDialog.vue'
import TrmDetailPanel from '../components/TrmDetailPanel.vue'
import TrmTree from '../components/TrmTree.vue'
import { getTrmCategory, listTrmCategories, TRM_LIMITS, updateTrmCategory, type TrmCategory, type TrmCategoryTree } from '../api/trm'
import { descendantsOf, indexOf } from '../state/trmTree'
import { useRefreshWhenShown } from '../../../shared/workspace/refresh'

// The Technical Reference Model (SCR-033, UC-19, US-115 to US-117; design D7 of us-115-trm-categories): the tree of the categories on
// the left, the detail, the form and the actions on the right. The review filter (6, 12 or 24 months) and the selected category are
// kept in the URL, so that a reload shows the same state. Everyone with entity:read reads; "New category", "Edit", "Mark as reviewed"
// and the moves need entity:write, "Delete" entity:delete. Not part of the web portal.
const props = defineProps<{ fetchFn?: typeof fetch }>()
const { t } = useI18n()
const route = useRoute()
const router = useRouter()

function text(value: unknown): string {
  const first = Array.isArray(value) ? value[0] : value
  return typeof first === 'string' ? first : ''
}

const reviewMonths = ref<number | undefined>(
  (TRM_LIMITS.reviewMonths as readonly number[]).includes(Number(text(route.query.review))) ? Number(text(route.query.review)) : undefined,
)
const selectedId = ref<number | undefined>(Number.isInteger(Number(text(route.query.category))) && text(route.query.category) !== '' ? Number(text(route.query.category)) : undefined)

const tree = ref<TrmCategoryTree>()
const category = ref<TrmCategory>()
const mode = ref<'view' | 'edit' | 'create'>('view')
const createParent = ref<{ id: number; name: string } | null>(null)
const loading = ref(true)
const failure = ref<string>()
const notice = ref<string>()
const problem = ref<string>()
const reviewing = ref(false)
const deleting = ref(false)

const permissions = computed(() => new Set(session.me?.permissions.map((entry) => entry.permission) ?? []))
const canWrite = computed(() => permissions.value.has('entity:write'))
const canDelete = computed(() => permissions.value.has('entity:delete'))
const nodes = computed(() => tree.value?.items ?? [])
const incomplete = computed(() => (tree.value?.missingParts.length ?? 0) > 0)
const empty = computed(() => !loading.value && !failure.value && !incomplete.value && nodes.value.length === 0)
const index = computed(() => indexOf(nodes.value))
/** the categories in the subtree of the selected one, and the entities classified in them */
const classifiedBelow = computed(() => {
  if (selectedId.value === undefined) return 0
  const ids = [selectedId.value, ...descendantsOf(index.value, selectedId.value)]
  return ids.reduce((sum, id) => sum + (index.value.byId.get(id)?.classifiedEntityCount ?? 0), 0)
})
const canAddBelow = computed(() => (category.value?.level ?? TRM_LIMITS.maxLevel) < TRM_LIMITS.maxLevel)
const reviewItems = computed(() => [
  { label: t('trm.review.off'), value: 'off' },
  ...TRM_LIMITS.reviewMonths.map((months) => ({ label: t('trm.review.months', { months }), value: String(months) })),
])
const reviewValue = computed(() => (reviewMonths.value === undefined ? 'off' : String(reviewMonths.value)))
const filtered = computed(() => reviewMonths.value !== undefined)
const nothingDue = computed(() => filtered.value && nodes.value.length > 0 && !nodes.value.some((node) => node.stale))

function keepInUrl() {
  const query = { ...route.query }
  delete query.review
  delete query.category
  if (reviewMonths.value !== undefined) query.review = String(reviewMonths.value)
  if (selectedId.value !== undefined) query.category = String(selectedId.value)
  void router.replace({ query })
}

async function loadTree() {
  try {
    const outcome = await listTrmCategories(reviewMonths.value ?? TRM_LIMITS.defaultReviewMonths, props.fetchFn)
    if (!outcome.ok) throw new Error('rejected')
    tree.value = outcome.value
    failure.value = undefined
    if (selectedId.value !== undefined && !outcome.value.items.some((node) => node.entityId === selectedId.value)) {
      selectedId.value = undefined
      category.value = undefined
      keepInUrl()
    }
  } catch {
    failure.value = t('trm.loadFailed')
  }
}

async function loadCategory(id: number | undefined) {
  category.value = undefined
  if (id === undefined) return
  const outcome = await getTrmCategory(id, props.fetchFn)
  if (id !== selectedId.value) return
  if (outcome.ok) category.value = outcome.value
  else {
    selectedId.value = undefined
    keepInUrl()
  }
}

/** The tree and the selected category again; the selection, the review filter and an open form stay (design D8 of us-173-work-area-tabs). */
async function readAgain(current: () => boolean) {
  const months = reviewMonths.value
  const same = () => current() && months === reviewMonths.value
  const outcome = await listTrmCategories(months ?? TRM_LIMITS.defaultReviewMonths, props.fetchFn)
  if (!outcome.ok) throw new Error('rejected')
  if (!same()) return
  tree.value = outcome.value
  const id = selectedId.value
  if (id === undefined) return
  if (!outcome.value.items.some((node) => node.entityId === id)) {
    selectedId.value = undefined
    category.value = undefined
    keepInUrl()
    return
  }
  const read = await getTrmCategory(id, props.fetchFn)
  if (read.ok && same() && id === selectedId.value) category.value = read.value
}
useRefreshWhenShown(readAgain, { busy: () => mode.value !== 'view' || reviewing.value || deleting.value || loading.value })

async function load() {
  loading.value = true
  await loadTree()
  if (selectedId.value !== undefined) await loadCategory(selectedId.value)
  loading.value = false
}

function select(id: number) {
  notice.value = undefined
  problem.value = undefined
  mode.value = 'view'
  selectedId.value = id
  keepInUrl()
  void loadCategory(id)
}

async function chooseReview(value: string) {
  reviewMonths.value = value === 'off' ? undefined : Number(value)
  keepInUrl()
  await loadTree()
}

function startCreate(parent: { id: number; name: string } | null) {
  notice.value = undefined
  problem.value = undefined
  createParent.value = parent
  mode.value = 'create'
}

async function saved(next: TrmCategory, message: string) {
  notice.value = message
  problem.value = undefined
  mode.value = 'view'
  selectedId.value = next.entityId
  category.value = next
  keepInUrl()
  await loadTree()
}

/** The version changed meanwhile: the category and the tree are loaded again and the input stays to be checked. */
async function stale() {
  problem.value = t('trm.form.stale')
  await loadTree()
  await loadCategory(selectedId.value)
}

/** "Mark as reviewed": the form saved unchanged, which sets the review date to today. */
async function markReviewed() {
  const current = category.value
  if (!current) return
  reviewing.value = true
  notice.value = undefined
  problem.value = undefined
  try {
    const outcome = await updateTrmCategory(
      current.entityId,
      current.version,
      {
        name: current.name,
        description: current.description,
        evaluationCriteria: current.evaluationCriteria ?? '',
        preferredStandardId: current.preferredStandard?.entityId ?? null,
        acceptedAlternativeIds: current.acceptedAlternatives.map((ref) => ref.entityId),
        deprecatedOptionIds: current.deprecatedOptions.map((ref) => ref.entityId),
      },
      props.fetchFn,
    )
    if (outcome.ok) await saved(outcome.value, t('trm.reviewedSaved'))
    else if (outcome.rejection.status === 412) await stale()
    else problem.value = rateLimitMessage(outcome.rejection) ?? t('trm.form.failed')
  } catch {
    problem.value = t('common.backendUnreachable')
  } finally {
    reviewing.value = false
  }
}

/** A drop the rules allow: the version is read first, then the parent is set; the tree is loaded again either way. */
async function move(id: number, parentId: number | null) {
  notice.value = undefined
  problem.value = undefined
  try {
    const current = await getTrmCategory(id, props.fetchFn)
    if (!current.ok) {
      problem.value = t('trm.move.stale')
      return
    }
    const outcome = await setEntityParent(id, current.value.version, parentId, props.fetchFn)
    if (outcome.ok) {
      if (selectedId.value === id) await loadCategory(id)
    } else if (outcome.rejection.status === 412 || outcome.rejection.status === 409) {
      problem.value = t('trm.move.stale')
    } else if (outcome.rejection.status === 422) {
      problem.value = outcome.rejection.errors?.[0]?.message ?? outcome.rejection.detail ?? t('trm.move.failed')
    } else {
      problem.value = rateLimitMessage(outcome.rejection) ?? t('trm.move.failed')
    }
  } catch {
    problem.value = t('common.backendUnreachable')
  }
  await loadTree()
}

async function deleted() {
  notice.value = undefined
  selectedId.value = undefined
  category.value = undefined
  keepInUrl()
  await loadTree()
}

async function conflictOnDelete() {
  problem.value = t('trm.move.stale')
  await loadTree()
  await loadCategory(selectedId.value)
}

onMounted(load)
watch(
  () => route.query.category,
  (value) => {
    // the back button or a link changed the category in the URL
    const next = Number(text(value))
    if (text(value) !== '' && Number.isInteger(next) && next !== selectedId.value) select(next)
  },
)
</script>

<template>
  <div class="flex flex-col gap-4 p-4 @xl:p-8" data-testid="trm-page">
    <div class="flex flex-wrap items-start justify-between gap-2">
      <div class="flex flex-col gap-1">
        <h1 class="text-2xl font-semibold text-highlighted">{{ t('continuum.title') }}</h1>
        <p class="text-sm text-muted">{{ t('trm.intro') }}</p>
      </div>
      <UButton v-if="canWrite && !incomplete && !empty && mode !== 'create'" icon="i-lucide-plus" :label="t('trm.new')" data-testid="trm-new" @click="startCreate(null)" />
    </div>
    <ContinuumTabs />

    <UAlert v-if="failure" color="error" variant="subtle" data-testid="trm-failure" :description="failure">
      <template #actions>
        <UButton color="neutral" variant="outline" size="xs" :label="t('trm.retry')" data-testid="trm-retry" @click="load" />
      </template>
    </UAlert>
    <UAlert
      v-if="incomplete"
      color="warning"
      variant="subtle"
      icon="i-lucide-triangle-alert"
      data-testid="trm-incomplete"
      :description="t('trm.incomplete', { parts: tree?.missingParts.join(', ') })"
    />
    <UAlert v-if="notice" color="success" variant="subtle" data-testid="trm-notice" :description="notice" />
    <UAlert v-if="problem" color="warning" variant="subtle" data-testid="trm-problem" :description="problem" />
    <p v-if="loading && !failure" class="text-sm text-muted" data-testid="trm-loading">{{ t('trm.loading') }}</p>

    <div v-if="empty" class="flex flex-col items-start gap-3" data-testid="trm-empty">
      <p class="font-medium text-highlighted">{{ t('trm.empty') }}</p>
      <p class="text-sm text-muted">{{ t('trm.emptyHint') }}</p>
      <UButton v-if="canWrite" icon="i-lucide-plus" :label="t('trm.new')" data-testid="trm-new-empty" @click="startCreate(null)" />
    </div>

    <template v-else-if="!loading && !incomplete && !failure">
      <div class="flex flex-wrap items-center gap-3">
        <UFormField :label="t('trm.review.label')" class="w-64">
          <USelect :model-value="reviewValue" :items="reviewItems" class="w-full" data-testid="trm-review-filter" @update:model-value="(value: string) => chooseReview(value)" />
        </UFormField>
        <p v-if="tree?.truncated" class="text-sm text-muted" data-testid="trm-truncated">{{ t('trm.truncated', { count: TRM_LIMITS.nodes }) }}</p>
      </div>
      <p v-if="nothingDue" class="text-sm text-muted" data-testid="trm-nothing-due">{{ t('trm.review.none') }}</p>
      <div class="grid gap-6 @5xl:grid-cols-[minmax(0,1fr)_minmax(0,1.2fr)]">
        <TrmTree :nodes="nodes" :selected-id="selectedId" :review-only="filtered" :can-move="canWrite" @select="select" @move="move" @blocked="(reason: string) => (problem = reason)" />
        <div class="flex flex-col gap-4" data-testid="trm-side">
          <TrmCategoryForm
            v-if="mode === 'create'"
            :key="`create-${createParent?.id ?? 'top'}`"
            :parent-id="createParent?.id ?? null"
            :parent-name="createParent?.name"
            :fetch-fn="fetchFn"
            @saved="(next: TrmCategory) => saved(next, t('trm.created'))"
            @cancel="mode = 'view'"
          />
          <template v-else-if="category">
            <TrmCategoryForm
              v-if="mode === 'edit'"
              :key="`${category.entityId}-${category.version}`"
              :category="category"
              :fetch-fn="fetchFn"
              @saved="(next: TrmCategory) => saved(next, t('trm.saved'))"
              @stale="stale"
              @cancel="mode = 'view'"
            />
            <TrmDetailPanel
              v-else
              :category="category"
              :can-write="canWrite"
              :can-delete="canDelete"
              :can-add-below="canAddBelow"
              :reviewing="reviewing"
              @edit="mode = 'edit'"
              @review="markReviewed"
              @add-below="startCreate({ id: category.entityId, name: category.name })"
              @delete="deleting = true"
            />
          </template>
          <p v-else class="text-sm text-muted" data-testid="trm-select-hint">{{ t('trm.select') }}</p>
        </div>
      </div>
    </template>

    <TrmDeleteDialog
      v-if="category"
      v-model:open="deleting"
      :entity-id="category.entityId"
      :name="category.name"
      :classified="classifiedBelow"
      :fetch-fn="fetchFn"
      @deleted="deleted"
      @conflict="conflictOnDelete"
    />
  </div>
</template>
