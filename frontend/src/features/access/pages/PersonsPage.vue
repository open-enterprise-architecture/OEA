<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRouter } from 'vue-router'
import { rateLimitMessage, RequestRejected } from '../../../shared/api/problem'
import { refreshSession, session } from '../../../shared/state/session'
import { useRefreshWhenShown } from '../../../shared/workspace/refresh'
import { useIds } from '../../../shared/workspace/ids'
import { exportPersonalData, exportPersonElementData } from '../../identity/api/personalData'
import PersonalDataExportButton from '../../identity/components/PersonalDataExportButton.vue'
import PersonCreateDialog from '../components/PersonCreateDialog.vue'
import { fetchPersons, searchPersonElements, type Person, type PersonElementList } from '../api/persons'

// SCR-075 "Persons" (US-185, REQ-189; design D8 of us-185-export-personal-data): the accounts of people with a filter and, below,
// the search of persons who exist only in the architecture; the export of the personal data of each. The page needs
// person:manage, the search and the export audit:read in addition. "New person" and the name, which opens the page of the person
// (SCR-076), come from us-191-administer-persons.
const props = defineProps<{ fetchFn?: typeof fetch }>()
const { t } = useI18n()
const router = useRouter()
const ids = useIds(['accounts-title', 'elements-title'])

/** The most accounts shown at once; the filter finds the others. */
const MAXIMUM_SHOWN = 100
const MIN_SEARCH = 2
const MAX_SEARCH = 100
const STATUS_COLORS = { active: 'success', invited: 'info', inactive: 'warning', offboarded: 'neutral' } as const

const persons = ref<Person[]>([])
const loaded = ref(false)
const failure = ref<string>()
const filter = ref('')
const creating = ref(false)

const query = ref('')
const found = ref<PersonElementList>()
const searching = ref(false)
const searchFailure = ref<string>()

const may = (permission: string) => (session.me?.permissions ?? []).some((entry) => entry.permission === permission)
const canManage = computed(() => may('person:manage'))
const canExport = computed(() => canManage.value && may('audit:read'))

const matching = computed(() => {
  const text = filter.value.trim().toLowerCase()
  return text ? persons.value.filter((person) => `${person.name}\n${person.email ?? ''}`.toLowerCase().includes(text)) : persons.value
})
const shown = computed(() => matching.value.slice(0, MAXIMUM_SHOWN))
const searchText = computed(() => query.value.trim())
const searchable = computed(() => [...searchText.value].length >= MIN_SEARCH)

async function load() {
  failure.value = undefined
  try {
    persons.value = await fetchPersons(props.fetchFn)
  } catch (error) {
    failure.value = rateLimitMessage(error instanceof RequestRejected ? error.rejection : undefined) ?? t('persons.loadFailed')
  } finally {
    loaded.value = true
  }
}

async function search() {
  if (!searchable.value || searching.value) return
  searching.value = true
  searchFailure.value = undefined
  found.value = undefined
  try {
    const outcome = await searchPersonElements(searchText.value, props.fetchFn)
    if (outcome.ok) found.value = outcome.value
    else searchFailure.value = rateLimitMessage(outcome.rejection) ?? t('persons.searchFailed')
  } catch {
    searchFailure.value = t('persons.searchFailed')
  } finally {
    searching.value = false
  }
}

/** The new person opens; the list reads again when it is shown next, and here already for a page that stays. */
async function created(person: Person) {
  creating.value = false
  await router.push(`/admin/persons/${person.id}`)
  await load()
}

/** The refresh: a failure keeps the list and shows no message. */
useRefreshWhenShown(async (current) => {
  if (!canManage.value) return
  const list = await fetchPersons(props.fetchFn)
  if (current()) persons.value = list
}, { busy: () => creating.value })

onMounted(async () => {
  await refreshSession(props.fetchFn)
  if (canManage.value) await load()
  else loaded.value = true
})
</script>

<template>
  <div class="mx-auto flex max-w-6xl flex-col gap-6 p-8">
    <div class="flex flex-wrap items-start justify-between gap-4">
      <div class="flex flex-col gap-1">
        <h1 class="text-2xl font-semibold text-highlighted">{{ t('persons.title') }}</h1>
        <p class="text-sm text-muted">{{ t('persons.intro') }}</p>
      </div>
      <UButton v-if="canManage && loaded && !failure" icon="i-lucide-plus" :label="t('person.new')" data-testid="person-new" @click="creating = true" />
    </div>

    <UAlert
      v-if="session.loaded && !session.me"
      data-testid="not-logged-in"
      color="neutral"
      variant="subtle"
      :description="t('profile.notLoggedIn')"
      :actions="[{ label: t('login.submit'), to: '/login' }]"
    />
    <UAlert v-else-if="session.me && !canManage" data-testid="no-persons-access" color="neutral" variant="subtle" :description="t('persons.noAccess')" />
    <UAlert v-if="canManage && !canExport" data-testid="persons-no-export" color="neutral" variant="subtle" :description="t('persons.noExport')" />
    <UAlert v-if="failure" data-testid="persons-load-failure" color="error" variant="subtle" :description="failure" />

    <section v-if="canManage && loaded && !failure" class="flex flex-col gap-3" :aria-labelledby="ids['accounts-title']">
      <h2 :id="ids['accounts-title']" class="text-lg font-semibold text-highlighted">{{ t('persons.accounts') }}</h2>
      <UInput v-model="filter" icon="i-lucide-search" class="w-80" :placeholder="t('persons.filter')" :aria-label="t('persons.filter')" data-testid="persons-filter" />
      <p v-if="matching.length === 0" class="text-sm text-muted" data-testid="persons-empty">{{ t('persons.empty') }}</p>
      <div v-else class="overflow-x-auto rounded-lg border border-default">
        <table class="w-full text-left text-sm" data-testid="persons-table">
          <thead class="bg-elevated text-toned">
            <tr>
              <th class="whitespace-nowrap px-3 py-2 font-medium">{{ t('persons.name') }}</th>
              <th class="whitespace-nowrap px-3 py-2 font-medium">{{ t('persons.email') }}</th>
              <th class="whitespace-nowrap px-3 py-2 font-medium">{{ t('persons.status') }}</th>
              <th v-if="canExport" class="px-3 py-2"><span class="sr-only">{{ t('persons.actions') }}</span></th>
            </tr>
          </thead>
          <tbody class="divide-y divide-default">
            <tr v-for="person in shown" :key="person.id" data-testid="person-row">
              <td class="px-3 py-2 align-top font-medium">
                <RouterLink :to="`/admin/persons/${person.id}`" class="text-primary hover:underline" data-testid="person-open">{{ person.name }}</RouterLink>
              </td>
              <td class="px-3 py-2 align-top">{{ person.email ?? '—' }}</td>
              <td class="px-3 py-2 align-top">
                <UBadge size="sm" variant="subtle" :color="STATUS_COLORS[person.status]" :label="t(`persons.statusValue.${person.status}`)" />
              </td>
              <td v-if="canExport" class="px-3 py-2 align-top">
                <PersonalDataExportButton
                  size="sm"
                  :label="t('personalData.button')"
                  :aria-label="t('personalData.buttonOf', { name: person.name })"
                  :run="() => exportPersonalData(person.id, fetchFn)"
                />
              </td>
            </tr>
          </tbody>
        </table>
      </div>
      <p v-if="matching.length > MAXIMUM_SHOWN" class="text-sm text-muted" data-testid="persons-cut">
        {{ t('persons.cut', { shown: MAXIMUM_SHOWN, count: matching.length }) }}
      </p>
    </section>

    <section v-if="canExport && loaded" class="flex flex-col gap-3" :aria-labelledby="ids['elements-title']" data-testid="person-elements">
      <h2 :id="ids['elements-title']" class="text-lg font-semibold text-highlighted">{{ t('persons.elements') }}</h2>
      <p class="text-sm text-muted">{{ t('persons.elementsIntro') }}</p>
      <form class="flex items-center gap-2" @submit.prevent="search">
        <UInput
          v-model="query"
          class="w-80"
          :maxlength="MAX_SEARCH"
          :placeholder="t('persons.search')"
          :aria-label="t('persons.search')"
          data-testid="person-elements-query"
        />
        <UButton type="submit" color="neutral" variant="outline" icon="i-lucide-search" :loading="searching" :disabled="!searchable || searching" :label="t('persons.searchButton')" data-testid="person-elements-search" />
      </form>
      <UAlert v-if="searchFailure" color="error" variant="subtle" :description="searchFailure" data-testid="person-elements-failure" />
      <p v-if="found && found.items.length === 0" class="text-sm text-muted" data-testid="person-elements-empty">{{ t('persons.noneFound') }}</p>
      <ul v-if="found && found.items.length > 0" class="flex flex-col divide-y divide-default rounded-lg border border-default">
        <li v-for="item in found.items" :key="item.entityId" class="flex items-start justify-between gap-4 px-3 py-2 text-sm" data-testid="person-element-row">
          <div>
            <span class="font-medium">{{ item.name }}</span>
            <UBadge v-if="item.deleted" class="ml-2" size="sm" color="neutral" variant="subtle" :label="t('persons.deleted')" />
            <div class="text-xs text-muted">{{ item.typeName }}</div>
          </div>
          <PersonalDataExportButton
            size="sm"
            :label="t('personalData.button')"
            :aria-label="t('personalData.buttonOf', { name: item.name })"
            :run="() => exportPersonElementData(item.entityId, fetchFn)"
          />
        </li>
      </ul>
      <p v-if="found?.more" class="text-sm text-muted" data-testid="person-elements-more">{{ t('persons.more') }}</p>
    </section>

    <UModal :open="creating" :title="t('person.new')" @update:open="(open: boolean) => (creating = open)">
      <template #body>
        <PersonCreateDialog v-if="creating" :fetch-fn="fetchFn" @created="created" @cancel="creating = false" />
      </template>
    </UModal>
  </div>
</template>
