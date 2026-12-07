<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import {
  archiveDocumentCollection,
  deleteDocumentCollection,
  fetchDocumentCollections,
  importDocumentCollectionTemplate,
  type DocumentCollection,
} from '../api/metamodel'
import { currentLanguage } from '../../../i18n'
import { label, labelKeys } from '../../../i18n/labels'
import DeleteDialog from './DeleteDialog.vue'
import DocumentCollectionDialog from './DocumentCollectionDialog.vue'
import { rejectionMessage } from '../state/messages'

// The section "Document collections" of SCR-030 (change us-070-document-collections D6; US-070,
// REQ-067, UC-09): the documentation types with their chapters and the entity types they are
// offered for. Metamodel administrators create, change, archive and delete them and import the
// standard Arc42 structure; a collection with documentation is archived instead of deleted. The
// texts are read in the language of the screen, archived collections only on request.
const props = defineProps<{ canWrite: boolean; fetchFn?: typeof fetch }>()
const { t } = useI18n()

const collections = ref<DocumentCollection[]>([])
const showArchived = ref(false)
const loaded = ref(false)
const failure = ref<string>()
const loadFailure = ref<string>()
const busy = ref(false)
const editing = ref<{ collection?: DocumentCollection }>()
const deleting = ref<DocumentCollection>()

const hasArchived = computed(() => collections.value.some((collection) => collection.archived))

async function load() {
  try {
    collections.value = await fetchDocumentCollections(currentLanguage(), showArchived.value, props.fetchFn)
    loadFailure.value = undefined
  } catch {
    loadFailure.value = t('metamodel.collections.loadFailed')
  } finally {
    loaded.value = true
  }
}

onMounted(load)
watch(showArchived, load)

async function saved() {
  editing.value = undefined
  await load()
}

function typeNames(collection: DocumentCollection): string {
  return collection.metatypes.map((metatype) => label(labelKeys.metatype(metatype.id), metatype.name)).join(', ')
}

/** Runs a write of the section; a stale version reloads the list and says so. */
async function run(action: () => Promise<{ ok: true } | { ok: false; rejection: Parameters<typeof rejectionMessage>[0] }>) {
  failure.value = undefined
  busy.value = true
  try {
    const outcome = await action()
    if (!outcome.ok) {
      failure.value =
        outcome.rejection.problemType === 'stale-version'
          ? t('metamodel.collision.reloaded')
          : outcome.rejection.problemType === 'validation-failed' && outcome.rejection.invalidFields.includes('documentCollections')
            ? t('metamodel.collections.limitReached')
            : rejectionMessage(outcome.rejection)
    }
  } catch {
    failure.value = t('common.backendUnreachable')
  } finally {
    busy.value = false
  }
  await load()
}

function archive(collection: DocumentCollection, archived: boolean) {
  return run(() => archiveDocumentCollection(collection.id, archived, collection.version, props.fetchFn))
}

function importArc42() {
  return run(() => importDocumentCollectionTemplate('arc42', currentLanguage(), props.fetchFn))
}
</script>

<template>
  <section class="flex flex-col gap-3" data-testid="collections-section">
    <div class="flex flex-wrap items-center justify-between gap-2">
      <div class="flex flex-col gap-1">
        <h2 class="font-semibold text-highlighted">{{ t('metamodel.collections.list', { count: collections.length }) }}</h2>
        <p class="text-sm text-muted">{{ t('metamodel.collections.intro') }}</p>
      </div>
      <div v-if="canWrite" class="flex flex-wrap gap-2">
        <UButton data-testid="collection-import" size="sm" color="neutral" variant="outline" icon="i-lucide-download" :loading="busy" :label="t('metamodel.collections.importArc42')" @click="importArc42" />
        <UButton data-testid="collection-new" size="sm" icon="i-lucide-plus" :label="t('metamodel.new')" @click="editing = {}" />
      </div>
    </div>
    <USwitch v-model="showArchived" data-testid="collections-show-archived" :label="t('metamodel.collections.showArchived')" />
    <UAlert v-if="loadFailure" data-testid="collections-load-failure" color="error" variant="subtle" :description="loadFailure" />
    <UAlert v-if="failure" data-testid="collections-failure" color="error" variant="subtle" :description="failure" />
    <ul v-if="loaded && !loadFailure" class="divide-y divide-default rounded-lg border border-default" data-testid="collection-list">
      <li v-for="collection in collections" :key="collection.id" data-testid="collection-row" class="flex flex-wrap items-center gap-3 px-3 py-2">
        <span class="flex min-w-0 flex-1 flex-col">
          <span class="flex items-center gap-2">
            <span class="truncate font-medium text-highlighted" data-testid="collection-name-shown">{{ collection.name }}</span>
            <UBadge v-if="collection.archived" data-testid="collection-archived" color="neutral" variant="outline" :label="t('metamodel.collections.archived')" />
          </span>
          <span class="text-xs text-muted" data-testid="collection-chapter-count">{{ t('metamodel.collections.chapterCount', collection.chapters.length) }}</span>
          <span class="text-xs text-muted" data-testid="collection-types-shown">
            {{ collection.metatypes.length > 0 ? t('metamodel.collections.offeredFor', { types: typeNames(collection) }) : t('metamodel.collections.offeredForNone') }}
          </span>
          <span v-if="collection.documentedEntityCount > 0" class="text-xs text-muted" data-testid="collection-delete-hint">
            {{ t('metamodel.collections.deleteBlocked', collection.documentedEntityCount) }}
          </span>
        </span>
        <template v-if="canWrite">
          <UButton v-if="!collection.archived" data-testid="collection-edit" size="xs" color="neutral" variant="ghost" icon="i-lucide-pencil" :aria-label="t('metamodel.collections.edit')" @click="editing = { collection }" />
          <UButton v-if="!collection.archived" data-testid="collection-archive" size="xs" color="neutral" variant="ghost" icon="i-lucide-archive" :disabled="busy" :aria-label="t('metamodel.collections.archive')" @click="archive(collection, true)" />
          <UButton v-else data-testid="collection-unarchive" size="xs" color="neutral" variant="ghost" icon="i-lucide-archive-restore" :disabled="busy" :aria-label="t('metamodel.collections.unarchive')" @click="archive(collection, false)" />
          <UButton
            data-testid="collection-delete"
            size="xs"
            color="error"
            variant="ghost"
            icon="i-lucide-trash-2"
            :disabled="collection.documentedEntityCount > 0"
            :aria-label="t('metamodel.collections.delete')"
            @click="deleting = collection"
          />
        </template>
      </li>
      <li v-if="collections.length === 0" class="px-3 py-4 text-center text-sm text-muted" data-testid="collection-none">
        {{ hasArchived || showArchived ? t('metamodel.collections.noneArchived') : t('metamodel.collections.none') }}
      </li>
    </ul>

    <UModal
      :open="editing !== undefined"
      :title="editing?.collection ? t('metamodel.collections.edit') : t('metamodel.collections.new')"
      class="sm:max-w-3xl"
      @update:open="(open: boolean) => !open && (editing = undefined)"
    >
      <template #body>
        <DocumentCollectionDialog v-if="editing" :collection="editing.collection" :fetch-fn="fetchFn" @saved="saved" @cancel="editing = undefined" />
      </template>
    </UModal>
    <DeleteDialog
      :open="deleting !== undefined"
      :title="t('metamodel.collections.delete')"
      :description="deleting ? t('metamodel.collections.deleteHint', { name: deleting.name }) : ''"
      :version="deleting?.version"
      :run="(version) => deleteDocumentCollection(deleting!.id, version, fetchFn)"
      @update:open="(open: boolean) => !open && (deleting = undefined)"
      @stale="load"
      @done="load"
    >
      <template #current>{{ t('metamodel.collision.changed', { name: deleting?.name }) }}</template>
    </DeleteDialog>
  </section>
</template>
