<script setup lang="ts">
import { computed, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { rateLimitMessage } from '../../../shared/api/problem'
import StaleVersionNotice from '../../../shared/components/StaleVersionNotice.vue'
import { linkElement, searchLinkCandidates, type Person, type PersonElementList } from '../api/persons'
import { personRejectionMessage } from '../state/personMessages'

// Links the account to the element that stands for the person: search by name, then "Link" at the one found (US-191 AC5;
// design D2 of us-191-administer-persons).
const props = defineProps<{ person: Person; fetchFn?: typeof fetch }>()
const emit = defineEmits<{ done: []; cancel: []; reload: [] }>()
const { t } = useI18n()

const MIN_SEARCH = 2
const MAX_SEARCH = 100

const query = ref('')
const found = ref<PersonElementList>()
const failure = ref<string>()
const stale = ref(false)
const searching = ref(false)
const linking = ref<number>()

const text = computed(() => query.value.trim())
const searchable = computed(() => [...text.value].length >= MIN_SEARCH)

async function search() {
  if (!searchable.value || searching.value) return
  searching.value = true
  failure.value = undefined
  found.value = undefined
  try {
    const outcome = await searchLinkCandidates(text.value, props.fetchFn)
    if (outcome.ok) found.value = outcome.value
    else failure.value = rateLimitMessage(outcome.rejection) ?? t('persons.searchFailed')
  } catch {
    failure.value = t('persons.searchFailed')
  } finally {
    searching.value = false
  }
}

async function link(entityId: number) {
  if (linking.value !== undefined) return
  linking.value = entityId
  failure.value = undefined
  stale.value = false
  try {
    const outcome = await linkElement(props.person, entityId, props.fetchFn)
    if (outcome.ok) emit('done')
    else if (outcome.rejection.status === 412) stale.value = true
    else failure.value = personRejectionMessage(outcome.rejection, 'link')
  } catch {
    failure.value = t('common.backendUnreachable')
  } finally {
    linking.value = undefined
  }
}
</script>

<template>
  <div class="flex flex-col gap-4" data-testid="person-element-dialog">
    <p class="text-sm text-muted">{{ t('person.elementSearchIntro') }}</p>
    <form class="flex items-center gap-2" @submit.prevent="search">
      <UInput v-model="query" class="w-full" :maxlength="MAX_SEARCH" :placeholder="t('persons.search')" :aria-label="t('persons.search')" data-testid="person-element-query" />
      <UButton
        type="submit"
        color="neutral"
        variant="outline"
        icon="i-lucide-search"
        :loading="searching"
        :disabled="!searchable || searching"
        :label="t('persons.searchButton')"
        data-testid="person-element-search"
      />
    </form>
    <p v-if="found && found.items.length === 0" class="text-sm text-muted" data-testid="person-element-empty">{{ t('person.noElementFound') }}</p>
    <ul v-if="found && found.items.length > 0" class="flex max-h-80 flex-col divide-y divide-default overflow-y-auto rounded-lg border border-default">
      <li v-for="item in found.items" :key="item.entityId" class="flex items-center justify-between gap-4 px-3 py-2 text-sm" data-testid="person-element-candidate">
        <div>
          <div class="font-medium">{{ item.name }}</div>
          <div class="text-xs text-muted">{{ item.typeName }} · {{ item.entityId }}</div>
        </div>
        <UButton
          size="sm"
          :label="t('person.action.link')"
          :aria-label="t('person.linkOf', { name: item.name })"
          :loading="linking === item.entityId"
          :disabled="linking !== undefined"
          @click="link(item.entityId)"
        />
      </li>
    </ul>
    <p v-if="found?.more" class="text-sm text-muted">{{ t('persons.more') }}</p>
    <StaleVersionNotice v-if="stale" @reload="emit('reload')" />
    <UAlert v-if="failure" color="error" variant="subtle" role="alert" :description="failure" data-testid="person-element-failure" />
    <div class="flex justify-end">
      <UButton color="neutral" variant="ghost" :label="t('common.cancel')" @click="emit('cancel')" />
    </div>
  </div>
</template>
