<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { fetchMetatypes } from '../../metamodel/api/metamodel'
import { rateLimitMessage, RequestRejected } from '../../../shared/api/problem'
import {
  fetchPersonMetatype,
  fetchPropertyVisibility,
  fetchRoles,
  updatePersonMetatype,
  type AuthorizationRole,
  type PropertyVisibilityEntry,
} from '../api/visibility'
import StaleVersionNotice from '../../../shared/components/StaleVersionNotice.vue'
import HistoryVisibilitySection from '../components/HistoryVisibilitySection.vue'
import PersonLinkMappingSection from '../components/PersonLinkMappingSection.vue'
import PropertyVisibilityDialog from '../components/PropertyVisibilityDialog.vue'
import { label, labelKeys } from '../../../i18n/labels'
import { refreshSession, session } from '../../../shared/state/session'
import { useRefreshWhenShown } from '../../../shared/workspace/refresh'

// SCR-032 "Property visibility" (UC-21, US-124, US-125; design D5 of us-124-property-visibility):
// security administration (visibility:configure) sees and changes who may read and write the
// values of each property definition. Above the list it chooses the entity type of persons, the
// anchor of connection-based visibility (design D8 of us-127-connection-scoped-visibility). Below
// the list, the section "Change history" sets per role and metatype how changes to fields the role
// may not read appear in the change history (design D5 of us-098-entity-history).
const props = defineProps<{ fetchFn?: typeof fetch }>()
// USelect does not accept an empty value, so "no person metatype" has its own value
const NONE = 'none'
const { t } = useI18n()

const entries = ref<PropertyVisibilityEntry[]>([])
// the versions the writes send: of the whole configuration (`ETag`) and of the person metatype (ADR-052)
const visibilityVersion = ref(1)
const personMetatypeVersion = ref(1)
const personMetatypeStale = ref(false)
const roles = ref<AuthorizationRole[]>([])
const connectionTypes = ref<{ id: string; name: string }[]>([])
const elementTypes = ref<{ id: string; name: string }[]>([])
const personMetatype = ref<string>(NONE)
const personMetatypeFailure = ref<string>()
const personMetatypeSaving = ref(false)
const loaded = ref(false)
const failure = ref<string>()
const filter = ref('')
const editing = ref<PropertyVisibilityEntry>()

const canConfigure = computed(() =>
  (session.me?.permissions ?? []).some((entry) => entry.permission === 'visibility:configure'),
)

const shown = computed(() => {
  const text = filter.value.trim().toLowerCase()
  return entries.value.filter((entry) => !text || (entry.propertyName ?? '').toLowerCase().includes(text))
})

const personMetatypeItems = computed(() => [
  { value: NONE, label: t('visibility.personMetatypeNone') },
  ...elementTypes.value.map((type) => ({ value: type.id, label: type.name })),
])

// connection-based properties without a person metatype show nothing to anyone
const personMetatypeMissing = computed(
  () => personMetatype.value === NONE && entries.value.some((entry) => entry.visibilityMode === 'connection-scoped'),
)

// entities of every metatype have a change history, connections included
const allTypes = computed(() => [...elementTypes.value, ...connectionTypes.value].sort((a, b) => a.name.localeCompare(b.name)))

const roleNames = computed(() => new Map(roles.value.map((role) => [role.id, role.name])))
const typeNames = computed(() => new Map(connectionTypes.value.map((type) => [type.id, type.name])))

function propertyLabel(entry: PropertyVisibilityEntry): string {
  return label(labelKeys.property(entry.propertyDefId), entry.propertyName ?? entry.propertyDefId)
}

function restriction(entry: PropertyVisibilityEntry): string {
  if (entry.visibilityMode === 'role-restricted') {
    const read = (entry.readRoles ?? []).map((role) => roleNames.value.get(role) ?? role).join(', ')
    const write = (entry.writeRoles ?? []).map((role) => roleNames.value.get(role) ?? role).join(', ')
    return t('visibility.rolesSummary', { read, write: write || t('visibility.nobody') })
  }
  if (entry.visibilityMode === 'connection-scoped' && entry.scopingConnectionType) {
    return typeNames.value.get(entry.scopingConnectionType) ?? entry.scopingConnectionType
  }
  return ''
}

async function load() {
  failure.value = undefined
  try {
    const [visibility, allRoles, metatypes, person] = await Promise.all([
      fetchPropertyVisibility(props.fetchFn),
      fetchRoles(props.fetchFn),
      fetchMetatypes(props.fetchFn),
      fetchPersonMetatype(props.fetchFn),
    ])
    entries.value = visibility.entries
    visibilityVersion.value = visibility.version
    roles.value = allRoles
    const named = (metatype: { id: string; name: string }) => ({
      id: metatype.id,
      name: label(labelKeys.metatype(metatype.id), metatype.name),
    })
    connectionTypes.value = metatypes.filter((metatype) => metatype.isConnection).map(named)
    elementTypes.value = metatypes.filter((metatype) => !metatype.isConnection).map(named)
    personMetatype.value = person.metatypeId ?? NONE
    personMetatypeVersion.value = person.version ?? personMetatypeVersion.value
    personMetatypeStale.value = false
  } catch (error) {
    failure.value =
      rateLimitMessage(error instanceof RequestRejected ? error.rejection : undefined) ?? t('visibility.loadFailed')
  } finally {
    loaded.value = true
  }
}

/** Reads the configuration again when the page is shown; the dialog and a running save are not disturbed (design D8 of us-173-work-area-tabs). */
async function readAgain(current: () => boolean) {
  if (!canConfigure.value) return
  const [visibility, allRoles, metatypes, person] = await Promise.all([
    fetchPropertyVisibility(props.fetchFn),
    fetchRoles(props.fetchFn),
    fetchMetatypes(props.fetchFn),
    fetchPersonMetatype(props.fetchFn),
  ])
  if (!current()) return
  entries.value = visibility.entries
  visibilityVersion.value = visibility.version
  roles.value = allRoles
  const named = (metatype: { id: string; name: string }) => ({ id: metatype.id, name: label(labelKeys.metatype(metatype.id), metatype.name) })
  connectionTypes.value = metatypes.filter((metatype) => metatype.isConnection).map(named)
  elementTypes.value = metatypes.filter((metatype) => !metatype.isConnection).map(named)
  personMetatype.value = person.metatypeId ?? NONE
  personMetatypeVersion.value = person.version ?? personMetatypeVersion.value
  personMetatypeStale.value = false
}
useRefreshWhenShown(readAgain, { busy: () => editing.value !== undefined || personMetatypeSaving.value })

onMounted(async () => {
  await refreshSession(props.fetchFn)
  if (!canConfigure.value) {
    loaded.value = true
    return
  }
  await load()
})

async function choosePersonMetatype(value: string) {
  const previous = personMetatype.value
  personMetatype.value = value
  personMetatypeFailure.value = undefined
  personMetatypeStale.value = false
  personMetatypeSaving.value = true
  try {
    const result = await updatePersonMetatype(value === NONE ? null : value, personMetatypeVersion.value, props.fetchFn)
    if (result.ok) {
      personMetatype.value = result.value.metatypeId ?? NONE
      personMetatypeVersion.value = result.value.version ?? personMetatypeVersion.value
    } else if (result.rejection.status === 412) {
      personMetatype.value = previous
      personMetatypeStale.value = true
    } else {
      personMetatype.value = previous
      personMetatypeFailure.value = rateLimitMessage(result.rejection) ?? t('visibility.personMetatypeFailed')
    }
  } finally {
    personMetatypeSaving.value = false
  }
}

/** "Reload" of the notice in the dialog: the configuration is read again and the dialog closes. */
async function reloadAfterStale() {
  editing.value = undefined
  await load()
}

function saved(changed: PropertyVisibilityEntry[], version: number) {
  visibilityVersion.value = version
  for (const entry of changed) {
    const index = entries.value.findIndex((candidate) => candidate.propertyDefId === entry.propertyDefId)
    if (index >= 0) {
      entries.value[index] = entry
    }
  }
  editing.value = undefined
}
</script>

<template>
  <div class="mx-auto flex max-w-5xl flex-col gap-6 p-8">
    <div class="flex flex-col gap-1">
      <h1 class="text-2xl font-semibold text-highlighted">{{ t('visibility.title') }}</h1>
      <p class="text-sm text-muted">{{ t('visibility.intro') }}</p>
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
      v-else-if="session.me && !canConfigure"
      data-testid="no-visibility-access"
      color="neutral"
      variant="subtle"
      :description="t('visibility.noAccess')"
    />
    <UAlert v-if="failure" data-testid="visibility-load-failure" color="error" variant="subtle" :description="failure" />

    <template v-if="canConfigure && loaded && !failure">
      <UAlert data-testid="visibility-enforcement-note" color="info" variant="subtle" :description="t('visibility.enforcementNote')" />
      <ULink to="/admin/override-roles" data-testid="visibility-override-link" class="text-sm">{{ t('visibility.overrideLink') }}</ULink>
      <UFormField
        data-testid="person-metatype"
        :label="t('visibility.personMetatype')"
        :description="t('visibility.personMetatypeHint')"
        :error="personMetatypeFailure"
        class="max-w-md"
      >
        <USelect
          :model-value="personMetatype"
          data-testid="person-metatype-select"
          :items="personMetatypeItems"
          :loading="personMetatypeSaving"
          class="w-72"
          @update:model-value="(value: string) => choosePersonMetatype(value)"
        />
      </UFormField>
      <StaleVersionNotice v-if="personMetatypeStale" @reload="load" />
      <UAlert
        v-if="personMetatypeMissing"
        data-testid="person-metatype-missing"
        color="warning"
        variant="subtle"
        icon="i-lucide-triangle-alert"
        :description="t('visibility.personMetatypeMissing')"
      />
      <PersonLinkMappingSection :fetch-fn="fetchFn" />
      <UInput v-model="filter" data-testid="visibility-filter" icon="i-lucide-search" :placeholder="t('visibility.filter')" class="w-72" />
      <div class="overflow-x-auto rounded-lg border border-default">
        <table class="w-full text-left text-sm" data-testid="visibility-table">
          <thead class="bg-elevated text-toned">
            <tr>
              <th class="px-3 py-2 font-medium">{{ t('visibility.property') }}</th>
              <th class="px-3 py-2 font-medium">{{ t('visibility.metatypes') }}</th>
              <th class="px-3 py-2 font-medium">{{ t('visibility.mode.title') }}</th>
              <th class="px-3 py-2 font-medium">{{ t('visibility.restriction') }}</th>
              <th class="px-3 py-2"><span class="sr-only">{{ t('visibility.actions') }}</span></th>
            </tr>
          </thead>
          <tbody class="divide-y divide-default">
            <tr v-for="entry in shown" :key="entry.propertyDefId" data-testid="visibility-row">
              <td class="px-3 py-2 font-medium">{{ propertyLabel(entry) }}</td>
              <td class="px-3 py-2 text-muted">{{ (entry.metatypes ?? []).join(', ') || '–' }}</td>
              <td class="px-3 py-2">
                <span class="flex items-center gap-2">
                  {{ t(`visibility.mode.${entry.visibilityMode}`) }}
                  <UBadge
                    v-if="entry.visibilityMode !== 'public'"
                    data-testid="visibility-restricted"
                    size="sm"
                    color="warning"
                    variant="subtle"
                    icon="i-lucide-lock"
                    :label="t('visibility.restricted')"
                  />
                </span>
              </td>
              <td class="px-3 py-2 text-muted">{{ restriction(entry) }}</td>
              <td class="px-3 py-2 text-right">
                <UButton
                  data-testid="visibility-edit"
                  size="xs"
                  color="neutral"
                  variant="ghost"
                  icon="i-lucide-pencil"
                  :aria-label="t('visibility.edit', { name: propertyLabel(entry) })"
                  @click="editing = entry"
                />
              </td>
            </tr>
          </tbody>
        </table>
      </div>
      <HistoryVisibilitySection :roles="roles" :metatypes="allTypes" :fetch-fn="fetchFn" />
    </template>

    <UModal
      :open="editing !== undefined"
      :title="editing ? t('visibility.editTitle', { name: propertyLabel(editing) }) : ''"
      @update:open="(open: boolean) => !open && (editing = undefined)"
    >
      <template #body>
        <PropertyVisibilityDialog
          v-if="editing"
          :entry="editing"
          :version="visibilityVersion"
          :roles="roles"
          :connection-types="connectionTypes"
          :fetch-fn="fetchFn"
          @saved="saved"
          @reload="reloadAfterStale"
          @cancel="editing = undefined"
        />
      </template>
    </UModal>
  </div>
</template>
