<script setup lang="ts">
import { computed, onMounted } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRouter } from 'vue-router'
import ArchitectureLayersSection from '../components/ArchitectureLayersSection.vue'
import ExportSection from '../components/ExportSection.vue'
import ImportSection from '../components/ImportSection.vue'
import DocumentCollectionsSection from '../components/DocumentCollectionsSection.vue'
import CategoriesSection from '../components/CategoriesSection.vue'
import ChangesSection from '../components/ChangesSection.vue'
import MetatypesSection from '../components/MetatypesSection.vue'
import ContinuumModelSection from '../components/ContinuumModelSection.vue'
import LineageModelSection from '../components/LineageModelSection.vue'
import OrganizationModelSection from '../components/OrganizationModelSection.vue'
import PropertiesSection from '../components/PropertiesSection.vue'
import SettingsSection from '../components/SettingsSection.vue'
import StarterPackagesSection from '../components/StarterPackagesSection.vue'
import TranslationsSection from '../components/TranslationsSection.vue'
import ViewpointsSection from '../components/ViewpointsSection.vue'
import { manualUrl } from '../state/messages'
import { loadMetamodel, metamodel, metamodelLocked } from '../state/store'
import { refreshSession, session } from '../../../shared/state/session'
import { useRefreshWhenShown } from '../../../shared/workspace/refresh'

// Metamodel configuration SCR-030 (UC-04, US-032, REQ-032; design D3 of
// scr-030-metamodel-configuration): readable with entity:read, changeable with metamodel:write.
// A locked metamodel (import-only, US-035) offers no content changes; the settings stay.
const props = defineProps<{ fetchFn?: typeof fetch; section?: string; id?: string }>()
const router = useRouter()
const { t } = useI18n()

const SECTIONS = ['metatypes', 'properties', 'categories', 'layers', 'organization', 'lineage', 'continuum', 'collections', 'viewpoints', 'translations', 'export', 'import', 'starter', 'changes', 'settings'] as const
// sections for metamodel administrators only (changes: US-034; starter packages: us-074-bpmn-process-diagrams; export: US-078; import: US-033)
const ADMINISTRATION: readonly Section[] = ['export', 'import', 'starter', 'changes', 'settings']
type Section = (typeof SECTIONS)[number]

const permissions = computed(() => new Set(session.me?.permissions.map((entry) => entry.permission) ?? []))
const canAdminister = computed(() => permissions.value.has('metamodel:write'))
const locked = computed(() => metamodelLocked())
const canWrite = computed(() => canAdminister.value && !locked.value)
const canRead = computed(() => canAdminister.value || permissions.value.has('entity:read'))
// the viewpoints (SCR-031) are managed with viewpoint:manage; the metamodel lock does not apply (us-090-viewpoints)
const canManageViewpoints = computed(() => permissions.value.has('viewpoint:manage'))
// a section the person may not open shows the metatypes
const active = computed<Section>(() =>
  (SECTIONS as readonly string[]).includes(props.section ?? '') &&
  (!ADMINISTRATION.includes(props.section as Section) || canAdminister.value)
    ? (props.section as Section)
    : 'metatypes',
)
const tabs = computed(() =>
  SECTIONS.filter((section) => !ADMINISTRATION.includes(section) || canAdminister.value).map((section) => ({
    label: t(`metamodel.section.${section}`),
    value: section,
  })),
)

// the store is read again; a failure keeps what it holds (design D8 of us-173-work-area-tabs)
async function readAgain(current: () => boolean) {
  if (!canRead.value || !current()) return
  const failed = metamodel.failed
  await loadMetamodel(props.fetchFn)
  if (!failed && metamodel.failed) metamodel.failed = false
}
useRefreshWhenShown(readAgain)

onMounted(async () => {
  await refreshSession(props.fetchFn)
  if (canRead.value) {
    await loadMetamodel(props.fetchFn)
  }
})

async function select(section: string | number) {
  await router.push(`/metamodel/${section}`)
}
</script>

<template>
  <div class="mx-auto flex max-w-6xl flex-col gap-6 p-4 @xl:p-8">
    <div class="flex flex-col gap-1">
      <h1 class="text-2xl font-semibold text-highlighted">{{ t('metamodel.title') }}</h1>
      <p class="text-sm text-muted">
        {{ canWrite ? t('metamodel.hintWrite') : canAdminister ? t('metamodel.lock.hint') : t('metamodel.hintRead') }}
      </p>
    </div>

    <UAlert
      v-if="session.loaded && !session.me"
      data-testid="not-logged-in"
      color="neutral"
      variant="subtle"
      :description="t('profile.notLoggedIn')"
      :actions="[{ label: t('login.submit'), to: '/login' }]"
    />
    <UAlert
      v-else-if="session.me && !canRead"
      data-testid="no-metamodel-access"
      color="neutral"
      variant="subtle"
      :description="t('metamodel.noAccess')"
    />
    <UAlert v-if="metamodel.failed" data-testid="metamodel-failure" color="error" variant="subtle" :description="t('metamodel.loadFailed')" />

    <template v-if="canRead && metamodel.loaded && !metamodel.failed">
      <UTabs
        data-testid="metamodel-sections"
        :items="tabs"
        :model-value="active"
        :content="false"
        variant="link"
        class="w-full overflow-x-auto"
        @update:model-value="select"
      />
      <UAlert
        v-if="locked"
        data-testid="metamodel-locked"
        color="neutral"
        variant="subtle"
        icon="i-lucide-lock"
        :title="t('metamodel.lock.noticeTitle')"
        :description="t('metamodel.lock.notice')"
        :actions="[{ label: t('metamodel.lock.manual'), to: manualUrl('administration/metamodel-packages'), target: '_blank', color: 'neutral', variant: 'outline' }]"
      />
      <MetatypesSection
        v-if="active === 'metatypes'"
        :selected-id="id"
        :can-write="canWrite"
        :can-configure="canAdminister"
        :fetch-fn="fetchFn"
      />
      <PropertiesSection v-else-if="active === 'properties'" :can-write="canWrite" :fetch-fn="fetchFn" />
      <CategoriesSection v-else-if="active === 'categories'" :can-write="canWrite" :fetch-fn="fetchFn" />
 <ArchitectureLayersSection v-else-if="active === 'layers'" :can-write="canWrite" :fetch-fn="fetchFn" />
      <OrganizationModelSection v-else-if="active === 'organization'" :can-write="canWrite" :fetch-fn="fetchFn" />
      <LineageModelSection v-else-if="active === 'lineage'" :can-write="canWrite" :fetch-fn="fetchFn" />
      <ContinuumModelSection v-else-if="active === 'continuum'" :can-write="canWrite" :fetch-fn="fetchFn" />
      <DocumentCollectionsSection v-else-if="active === 'collections'" :can-write="canWrite" :fetch-fn="fetchFn" />
      <ViewpointsSection v-else-if="active === 'viewpoints'" :can-manage="canManageViewpoints" :fetch-fn="fetchFn" />
      <TranslationsSection v-else-if="active === 'translations'" :can-write="canWrite" :fetch-fn="fetchFn" />
      <ExportSection v-else-if="active === 'export' && canAdminister" :fetch-fn="fetchFn" />
      <ImportSection v-else-if="active === 'import' && canAdminister" :fetch-fn="fetchFn" />
      <StarterPackagesSection v-else-if="active === 'starter' && canAdminister" :fetch-fn="fetchFn" />
      <ChangesSection v-else-if="active === 'changes' && canAdminister" :fetch-fn="fetchFn" />
      <SettingsSection v-else-if="active === 'settings' && canAdminister" :can-write="canAdminister" :fetch-fn="fetchFn" />
    </template>
  </div>
</template>
