<script setup lang="ts">
import { computed, provide, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRoute, useRouter } from 'vue-router'
import { treeOf, type EntityDocumentSummary } from '../../documentation/api/entityDocumentation'
import { portalAdapter, type PageChapter, type PageDocument } from '../../documentation/api/documentationAdapter'
import ChapterTree from '../../documentation/components/ChapterTree.vue'
import MarkdownView from '../../documentation/components/MarkdownView.vue'
import { EMBEDDED_DIAGRAMS } from '../../documentation/state/embeddedDiagram'
import { useMentionNames } from '../../documentation/state/mentionNames'
import { currentLanguage } from '../../../i18n'
import { rateLimitMessage } from '../../../shared/api/problem'
import { PORTAL_ENTITY_LINK } from '../../../shared/components/EntityName.vue'
import type { ChapterReferenceTarget } from '../../../shared/state/chapterReference'
import { resolvePortalEntityNames } from '../api/portal'
import { PORTAL_DIAGRAMS } from '../state/portalDiagrams'

// The tab "Documentation" of SCR-051 (design D3 of us-071-portal-entity-documentation): the documents of the entity read-only. One
// document is shown with its chapter tree and the selected chapter, rendered with Mermaid, PlantUML, the Draw.io preview, chapter
// references, entity mentions and OEA diagrams. Nothing can be changed. Document and chapter are kept in the URL (`document`,
// `chapter`, the parameter the chapter references use); the portal operations are the only reads besides the rendering of PlantUML
// and the capabilities.
const props = defineProps<{ entityId: number; documents: EntityDocumentSummary[]; fetchFn?: typeof fetch }>()
provide(PORTAL_ENTITY_LINK, true)
provide(EMBEDDED_DIAGRAMS, PORTAL_DIAGRAMS)
const route = useRoute()
const router = useRouter()
const { t } = useI18n()

const documentId = computed(() => {
  const requested = route.query.document
  return typeof requested === 'string' && props.documents.some((entry) => entry.collectionId === requested) ? requested : props.documents[0]?.collectionId
})
const doc = ref<PageDocument>()
const chapter = ref<PageChapter>()
const state = ref<'loading' | 'ready' | 'not-found' | 'failed'>('loading')
const message = ref<string>()
let generation = 0

const tree = computed(() => treeOf(doc.value?.chapters ?? []))
const chapterId = computed(() => {
  const requested = route.query.chapter
  return typeof requested === 'string' && tree.value.some((node) => node.id === requested) ? requested : tree.value[0]?.id
})
const referenceTargets = computed<ChapterReferenceTarget[]>(() =>
  tree.value.map((node) => ({ referenceId: node.referenceId, id: node.id, title: node.title, alias: node.alias ?? null })),
)
const mentionNames = useMentionNames({ solutionId: () => undefined, fetchFn: props.fetchFn, resolver: resolvePortalEntityNames })
watch(
  () => chapter.value?.content,
  (content) => void mentionNames.request([content ?? '']),
  { immediate: true },
)

async function loadDocument() {
  const current = ++generation
  const id = documentId.value
  doc.value = undefined
  chapter.value = undefined
  message.value = undefined
  if (id === undefined) {
    state.value = 'not-found'
    return
  }
  state.value = 'loading'
  try {
    const outcome = await portalAdapter(props.entityId, id, props.fetchFn).fetchDocument(currentLanguage())
    if (current !== generation) return
    if (outcome.ok) {
      doc.value = outcome.value
      state.value = 'ready'
    } else {
      state.value = outcome.rejection.status === 404 ? 'not-found' : 'failed'
      message.value = rateLimitMessage(outcome.rejection)
    }
  } catch {
    if (current === generation) state.value = 'failed'
  }
}

async function loadChapter() {
  const current = generation
  const id = chapterId.value
  const collection = documentId.value
  if (id === undefined || collection === undefined) {
    chapter.value = undefined
    return
  }
  try {
    const outcome = await portalAdapter(props.entityId, collection, props.fetchFn).fetchChapter(id, currentLanguage())
    if (current !== generation) return
    if (outcome.ok) {
      chapter.value = outcome.value
      message.value = undefined
    } else {
      chapter.value = undefined
      message.value = rateLimitMessage(outcome.rejection) ?? t('documentation.errors.generic')
    }
  } catch {
    if (current === generation) message.value = t('documentation.errors.generic')
  }
}

watch(() => [props.entityId, documentId.value], loadDocument, { immediate: true })
// the chapter follows the URL and, after a document has loaded, the first chapter of the tree
watch(chapterId, (next, previous) => {
  if (next !== previous && state.value === 'ready') void loadChapter()
})

function selectDocument(id: string) {
  if (id === documentId.value) return
  const { chapter: _chapter, ...query } = route.query
  void router.push({ query: { ...query, document: id } })
}

function selectChapter(id: string) {
  void router.push({ query: { ...route.query, chapter: id } })
}
</script>

<template>
  <section role="tabpanel" :aria-label="t('entityDetails.tabs.documentation')" class="flex flex-col gap-4" data-testid="portal-entity-documentation">
    <div v-if="documents.length > 1" class="flex flex-wrap items-center gap-2" role="group" :aria-label="t('portal.entity.documentation.documents')" data-testid="portal-documents">
      <UButton
        v-for="entry in documents"
        :key="entry.collectionId"
        size="xs"
        color="neutral"
        :variant="entry.collectionId === documentId ? 'solid' : 'outline'"
        :aria-pressed="entry.collectionId === documentId"
        :label="entry.collectionName"
        data-testid="portal-document"
        @click="selectDocument(entry.collectionId)"
      />
    </div>
    <h2 v-else-if="documents[0]" class="text-lg font-semibold" data-testid="portal-document-name">{{ documents[0].collectionName }}</h2>

    <p v-if="state === 'loading'" class="text-sm text-muted" data-testid="portal-documentation-loading">{{ t('documentation.loading') }}</p>
    <UAlert v-else-if="state === 'not-found'" color="neutral" variant="subtle" icon="i-lucide-search-x" :description="t('portal.entity.documentation.notFound')" data-testid="portal-documentation-not-found" />
    <UAlert v-else-if="state === 'failed'" color="error" variant="subtle" :description="message ?? t('documentation.failed')" data-testid="portal-documentation-failure" />

    <div v-else-if="doc" class="grid gap-4 @4xl:grid-cols-[18rem_1fr]">
      <div class="flex flex-col gap-3" data-testid="portal-documentation-tree">
        <ChapterTree :chapters="doc.chapters" :selected-id="chapterId" :writable="false" @select="selectChapter" />
        <p v-if="doc.chapters.length === 0" class="text-sm text-muted" data-testid="portal-documentation-empty">{{ t('portal.entity.documentation.noChapters') }}</p>
      </div>
      <div class="flex min-w-0 flex-col gap-3" data-testid="portal-documentation-chapter">
        <UAlert v-if="message" color="error" variant="subtle" :description="message" data-testid="portal-documentation-message" />
        <p v-if="!chapter && !message" class="text-sm text-muted">{{ t('documentation.selectChapter') }}</p>
        <template v-else-if="chapter">
          <h3 class="text-lg font-semibold" data-testid="portal-chapter-heading">{{ chapter.title }}</h3>
          <MarkdownView :source="chapter.content" :chapters="referenceTargets" :mentions="mentionNames.resolve" :fetch-fn="fetchFn" @navigate="selectChapter" />
        </template>
      </div>
    </div>
  </section>
</template>
