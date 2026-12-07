<script setup lang="ts">
import { ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { rateLimitMessage, type Rejection } from '../../../shared/api/problem'
import { fetchSolutionLandscape } from '../../solution/api/solutions'
import {
  fetchSolutionEntityDocuments,
  reassignSolutionDocument,
  type SolutionDocument,
  type SolutionSubject,
} from '../api/solutionDocumentation'

// "Assign to another entity" (US-159; design D7 of us-071-plateau-documentation): the dialog of an orphaned solution
// document, which no longer has a subject in the baseline. It searches the content of the solution (the baseline search
// of SCR-061) and offers only the subjects for which the collection is offered and writable; the choice sends the
// document version. A rejection (409 for a taken subject, 422 for one the collection is not offered for, 404, 412) is
// shown and keeps the dialog open.
const props = defineProps<{ solutionId: string; documentId: string; collectionId: string; version: number; fetchFn?: typeof fetch }>()
const open = defineModel<boolean>('open', { default: true })
const emit = defineEmits<{ assigned: [document: SolutionDocument] }>()
const { t } = useI18n()

interface Candidate {
  key: string
  name: string
  metatype: string
  subject: SolutionSubject
}

const query = ref('')
const candidates = ref<Candidate[]>([])
const searched = ref(false)
const searching = ref(false)
const busy = ref(false)
const message = ref<string>()

async function search() {
  searching.value = true
  message.value = undefined
  const outcome = await fetchSolutionLandscape(props.solutionId, { q: query.value, pageSize: 10 }, props.fetchFn)
  if (!outcome.ok) {
    searching.value = false
    message.value = rateLimitMessage(outcome.rejection) ?? t('documentation.assign.failed')
    return
  }
  const entries = outcome.value.items
    .filter((entry) => entry.lifecycle !== 'retiring')
    .map<Candidate | undefined>((entry) =>
      entry.id !== null
        ? { key: `e${entry.id}`, name: entry.name, metatype: entry.metatypeName, subject: { entityId: entry.id } }
        : entry.deltaId !== null
          ? { key: `d${entry.deltaId}`, name: entry.name, metatype: entry.metatypeName, subject: { deltaId: entry.deltaId } }
          : undefined,
    )
    .filter((entry): entry is Candidate => entry !== undefined)
  // only the subjects for which the collection is offered and writable
  const offered = await Promise.all(
    entries.map(async (entry) => {
      const listing = await fetchSolutionEntityDocuments(props.solutionId, entry.subject, undefined, props.fetchFn)
      return listing.ok && !listing.value.readOnly && listing.value.offered.some((collection) => collection.collectionId === props.collectionId)
    }),
  )
  candidates.value = entries.filter((_entry, index) => offered[index])
  searched.value = true
  searching.value = false
}

function fail(rejection: Rejection) {
  if (rejection.status === 412) message.value = t('documentation.assign.stale')
  else if (rejection.status === 409 && rejection.invalidFields.includes('collectionId')) message.value = t('documentation.assign.taken')
  else if (rejection.status === 409 && rejection.invalidFields.includes('orphaned')) message.value = t('documentation.assign.notOrphaned')
  else if (rejection.status === 409) message.value = t('documentation.assign.completed')
  else if (rejection.status === 422) message.value = t('documentation.assign.notOffered')
  else if (rejection.status === 404) message.value = t('documentation.assign.notFound')
  else message.value = rateLimitMessage(rejection) ?? t('documentation.assign.failed')
}

async function assign(candidate: Candidate) {
  busy.value = true
  message.value = undefined
  const outcome = await reassignSolutionDocument(props.solutionId, props.documentId, candidate.subject, props.version, props.fetchFn)
  busy.value = false
  if (outcome.ok) {
    emit('assigned', outcome.value)
  } else {
    fail(outcome.rejection)
  }
}
</script>

<template>
  <UModal v-model:open="open" :title="t('documentation.assign.title')" :description="t('documentation.assign.intro')">
    <template #body>
      <div class="flex flex-col gap-3" data-testid="assign-dialog">
        <p class="text-sm">{{ t('documentation.assign.intro') }}</p>
        <form class="flex gap-2" @submit.prevent="search">
          <UInput v-model="query" class="w-full" :placeholder="t('documentation.assign.search')" :aria-label="t('documentation.assign.search')" data-testid="assign-search" />
          <UButton type="submit" :loading="searching" icon="i-lucide-search" :label="t('documentation.assign.searchButton')" data-testid="assign-search-button" />
        </form>
        <UAlert v-if="message" color="error" variant="subtle" :description="message" data-testid="assign-message" />
        <p v-if="searched && candidates.length === 0" class="text-sm text-muted" data-testid="assign-empty">{{ t('documentation.assign.none') }}</p>
        <ul v-if="candidates.length > 0" class="flex flex-col divide-y divide-default rounded-md border border-default" data-testid="assign-candidates">
          <li v-for="candidate in candidates" :key="candidate.key" class="flex items-center gap-2 px-3 py-2 text-sm">
            <span class="font-medium">{{ candidate.name }}</span>
            <span class="text-muted">{{ candidate.metatype }}</span>
            <UButton class="ms-auto" size="xs" :loading="busy" :label="t('documentation.assign.choose')" :data-testid="`assign-choose-${candidate.key}`" @click="assign(candidate)" />
          </li>
        </ul>
        <div class="flex justify-end">
          <UButton color="neutral" variant="ghost" :label="t('common.cancel')" @click="open = false" />
        </div>
      </div>
    </template>
  </UModal>
</template>
