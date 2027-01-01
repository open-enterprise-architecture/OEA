<script setup lang="ts">
import { computed, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import StaleVersionNotice from '../../../shared/components/StaleVersionNotice.vue'
import { rateLimitMessage, type CatalogDashboardUse } from '../../../shared/api/problem'
import { deleteCatalog, type Catalog } from '../api/catalogs'

// The confirmation of "Delete" on the catalog page (US-184, design D6 of us-184-delete-catalog). While dashboards show the catalog, the
// dialog stays open and names them; it offers to delete them with the catalog only if that can succeed. What the person confirms is what
// is deleted: the request names the listed dashboards.
const props = defineProps<{ catalog: Catalog; fetchFn?: typeof fetch }>()
const emit = defineEmits<{ deleted: []; cancel: []; reload: [] }>()
const { t } = useI18n()

const failure = ref<string>()
const use = ref<CatalogDashboardUse>()
const stale = ref(false)
const working = ref(false)

/** What stands in the way of deleting the dashboards with the catalog. */
const obstacles = computed(() => {
  const current = use.value
  if (!current) return []
  const found: string[] = []
  if (current.otherPersonalDashboards > 0) {
    found.push(t('catalog.delete.otherPersonal', { count: current.otherPersonalDashboards }, current.otherPersonalDashboards))
  }
  if (current.dashboards.some((dashboard) => !dashboard.canDelete)) found.push(t('catalog.delete.notAllowed'))
  const unlisted = current.dashboardCount - current.dashboards.length
  if (unlisted > 0) found.push(t('catalog.delete.more', { count: unlisted }, unlisted))
  return found
})
const together = computed(() => use.value !== undefined && obstacles.value.length === 0)
const count = computed(() => use.value?.dashboards.length ?? 0)

async function confirm() {
  const named = together.value ? use.value!.dashboards.map((dashboard) => dashboard.id) : []
  failure.value = undefined
  stale.value = false
  working.value = true
  try {
    const outcome = await deleteCatalog(props.catalog.id, props.catalog.version, named, props.fetchFn)
    if (outcome.ok || outcome.rejection.status === 404) {
      // somebody else deleted it meanwhile: the result is the same
      emit('deleted')
      return
    }
    const rejection = outcome.rejection
    use.value = rejection.shownBy
    if (rejection.status === 412) stale.value = true
    else if (!rejection.shownBy) {
      failure.value = rejection.status === 403 ? t('catalog.delete.forbidden') : (rateLimitMessage(rejection) ?? t('catalog.delete.failed'))
    }
  } catch {
    failure.value = t('catalog.delete.failed')
  } finally {
    working.value = false
  }
}
</script>

<template>
  <div class="flex flex-col gap-4" data-testid="catalog-delete-dialog">
    <p class="text-sm">{{ t('catalog.delete.text', { name: catalog.name }) }}</p>
    <StaleVersionNotice v-if="stale" @reload="emit('reload')" />
    <UAlert v-if="use" data-testid="catalog-in-use" color="warning" variant="subtle" icon="i-lucide-layout-dashboard" role="alert">
      <template #description>
        <template v-if="count > 0">
          <p>{{ t('catalog.delete.shownBy') }}</p>
          <ul class="max-h-60 list-disc overflow-y-auto pl-5">
            <li v-for="dashboard in use.dashboards" :key="dashboard.id" data-testid="catalog-dashboard">
              {{ dashboard.scope === 'personal' ? t('catalog.delete.personalOf', { name: dashboard.name, owner: dashboard.owner.displayName }) : dashboard.name }}
            </li>
          </ul>
        </template>
        <p v-for="obstacle in obstacles" :key="obstacle" data-testid="catalog-delete-obstacle">{{ obstacle }}</p>
      </template>
    </UAlert>
    <UAlert v-if="failure" data-testid="catalog-delete-failure" color="error" variant="subtle" role="alert" :description="failure" />
    <div class="flex justify-end gap-2">
      <UButton data-testid="catalog-delete-cancel" color="neutral" variant="ghost" :label="t('common.cancel')" @click="emit('cancel')" />
      <UButton
        v-if="!use || together"
        data-testid="catalog-delete-ok"
        color="error"
        :loading="working"
        :label="together ? t('catalog.delete.withDashboards', { count }, count) : t('catalog.delete.action')"
        @click="confirm"
      />
    </div>
  </div>
</template>
