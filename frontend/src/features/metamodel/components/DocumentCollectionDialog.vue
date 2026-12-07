<script setup lang="ts">
import { computed, nextTick, reactive, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import {
  createDocumentCollection,
  DOCUMENT_CHAPTER_ID_MAX,
  DOCUMENT_CHAPTER_ID_PATTERN,
  DOCUMENT_CHAPTER_LIMIT,
  DOCUMENT_CHAPTER_TITLE_MAX,
  DOCUMENT_COLLECTION_NAME_MAX,
  DOCUMENT_TEXT_MAX,
  fetchDocumentCollections,
  updateDocumentCollection,
  type DocumentCollection,
  type DocumentCollectionWrite,
} from '../api/metamodel'
import { currentLanguage } from '../../../i18n'
import { label, labelKeys } from '../../../i18n/labels'
import { metamodel } from '../state/store'
import CollisionWarning from './CollisionWarning.vue'
import { chapterIdFromTitle } from '../state/documentChapterId'
import { rejectionMessage } from '../state/messages'

// Creating and changing a document collection in SCR-030 (change us-070-document-collections D6;
// US-070 AC1, AC3): name, description, the entity types it is offered for and the chapter templates.
// The chapters are reordered by drag and drop or with Alt+ArrowUp and Alt+ArrowDown; a chapter ID is
// derived from the title until it is edited. The texts are sent in the language of the screen
// (`locale`): in another language than the one the collection was created in they are translations.
const props = defineProps<{ collection?: DocumentCollection; fetchFn?: typeof fetch }>()
const emit = defineEmits<{ saved: []; cancel: [] }>()
const { t } = useI18n()

interface ChapterForm {
  key: number
  chapterId: string
  title: string
  prompt: string
  /** the ID was typed or came from the stored collection and no longer follows the title */
  idTouched: boolean
}

let nextKey = 1
function chapterForm(chapterId: string, title: string, prompt: string, idTouched: boolean): ChapterForm {
  return { key: nextKey++, chapterId, title, prompt, idTouched }
}

const form = reactive({
  name: props.collection?.name ?? '',
  description: props.collection?.description ?? '',
  metatypeIds: (props.collection?.metatypes ?? []).map((metatype) => metatype.id),
  chapters: (props.collection?.chapters ?? []).map((chapter) => chapterForm(chapter.chapterId, chapter.title, chapter.prompt, true)),
})
const errors = reactive<Record<string, string>>({})
const failure = ref<string>()
const submitting = ref(false)
const stale = ref<DocumentCollection | null>()
const staleChecked = ref(false)
const dragged = ref<number>()
const listElement = ref<HTMLElement>()

const language = currentLanguage()
const translating = computed(() => props.collection !== undefined && props.collection.baseLocale !== language)
const metatypeItems = computed(() =>
  metamodel.metatypes
    .filter((metatype) => !metatype.isConnection)
    .map((metatype) => ({ label: label(labelKeys.metatype(metatype.id), metatype.name), value: metatype.id })),
)
const chapterFull = computed(() => form.chapters.length >= DOCUMENT_CHAPTER_LIMIT)

function titleChanged(chapter: ChapterForm) {
  if (!chapter.idTouched) {
    chapter.chapterId = chapterIdFromTitle(chapter.title)
  }
}

function addChapter() {
  if (!chapterFull.value) {
    form.chapters.push(chapterForm('', '', '', false))
  }
}

function removeChapter(index: number) {
  form.chapters.splice(index, 1)
}

async function move(from: number, to: number) {
  if (to < 0 || to >= form.chapters.length || from === to) {
    return
  }
  const [chapter] = form.chapters.splice(from, 1)
  form.chapters.splice(to, 0, chapter!)
  // the focus stays with the moved chapter, so that the keys can be pressed again
  await nextTick()
  listElement.value?.querySelectorAll<HTMLElement>('[data-testid="chapter-row"]')[to]?.focus()
}

function drop(to: number) {
  if (dragged.value !== undefined) {
    void move(dragged.value, to)
  }
  dragged.value = undefined
}

function keydown(event: KeyboardEvent, index: number) {
  if (event.altKey && (event.key === 'ArrowUp' || event.key === 'ArrowDown')) {
    event.preventDefault()
    void move(index, index + (event.key === 'ArrowUp' ? -1 : 1))
  }
}

function validate(): boolean {
  for (const key of Object.keys(errors)) {
    delete errors[key]
  }
  const name = form.name.trim()
  if (name.length === 0 || name.length > DOCUMENT_COLLECTION_NAME_MAX) {
    errors.name = t('metamodel.collections.nameInvalid', { max: DOCUMENT_COLLECTION_NAME_MAX })
  }
  if (form.description.length > DOCUMENT_TEXT_MAX) {
    errors.description = t('metamodel.collections.textTooLong', { max: DOCUMENT_TEXT_MAX })
  }
  const seen = new Set<string>()
  form.chapters.forEach((chapter, index) => {
    const id = chapter.chapterId
    if (id.length === 0 || id.length > DOCUMENT_CHAPTER_ID_MAX || !DOCUMENT_CHAPTER_ID_PATTERN.test(id)) {
      errors[`chapters/${index}/chapterId`] = t('metamodel.collections.chapterIdInvalid', { max: DOCUMENT_CHAPTER_ID_MAX })
    } else if (seen.has(id)) {
      errors[`chapters/${index}/chapterId`] = t('metamodel.collections.chapterIdDuplicate')
    }
    seen.add(id)
    const title = chapter.title.trim()
    if (title.length === 0 || title.length > DOCUMENT_CHAPTER_TITLE_MAX) {
      errors[`chapters/${index}/title`] = t('metamodel.collections.titleInvalid', { max: DOCUMENT_CHAPTER_TITLE_MAX })
    }
    if (chapter.prompt.length > DOCUMENT_TEXT_MAX) {
      errors[`chapters/${index}/prompt`] = t('metamodel.collections.textTooLong', { max: DOCUMENT_TEXT_MAX })
    }
  })
  return Object.keys(errors).length === 0
}

function payload(): DocumentCollectionWrite {
  return {
    name: form.name.trim(),
    description: form.description,
    metatypeIds: [...form.metatypeIds],
    chapters: form.chapters.map((chapter) => ({ chapterId: chapter.chapterId, title: chapter.title.trim(), prompt: chapter.prompt })),
    locale: language,
  }
}

async function submit(version = props.collection?.version) {
  failure.value = undefined
  if (!validate()) {
    return
  }
  submitting.value = true
  try {
    const outcome = props.collection
      ? await updateDocumentCollection(props.collection.id, payload(), version ?? props.collection.version, props.fetchFn)
      : await createDocumentCollection(payload(), props.fetchFn)
    if (outcome.ok) {
      stale.value = undefined
      emit('saved')
    } else if (outcome.rejection.problemType === 'stale-version') {
      // show the current state of the other change, also if reading it fails
      try {
        stale.value = (await fetchDocumentCollections(language, true, props.fetchFn)).find((other) => other.id === props.collection?.id) ?? null
      } catch {
        stale.value = null
      } finally {
        staleChecked.value = true
      }
    } else if (outcome.rejection.problemType === 'name-taken') {
      errors.name = t('metamodel.error.nameTaken')
    } else if (outcome.rejection.problemType === 'validation-failed' && outcome.rejection.invalidFields.length > 0) {
      for (const field of outcome.rejection.invalidFields) {
        if (field === 'documentCollections') {
          failure.value = t('metamodel.collections.limitReached')
        } else {
          errors[field] = t('metamodel.error.invalid')
        }
      }
    } else {
      failure.value = rejectionMessage(outcome.rejection)
    }
  } catch {
    failure.value = t('common.backendUnreachable')
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <form class="flex max-h-[70vh] flex-col gap-4 overflow-y-auto" novalidate data-testid="collection-form" @submit.prevent="submit()">
    <UAlert v-if="failure" data-testid="collection-failure" color="error" variant="subtle" :description="failure" />
    <UAlert v-if="translating" data-testid="collection-translation-hint" color="neutral" variant="subtle" :description="t('metamodel.collections.translationHint', { base: t(`languages.${collection!.baseLocale}`) })" />
    <CollisionWarning v-if="staleChecked" @overwrite="submit(stale?.version)" @discard="emit('cancel')">
      <p v-if="stale">{{ stale.name }} ({{ t('metamodel.collections.chapterCount', stale.chapters.length) }})</p>
      <p v-else>{{ t('metamodel.collision.deleted') }}</p>
    </CollisionWarning>
    <UFormField :label="t('metamodel.collections.name')" name="name" :error="errors.name" :hint="`${form.name.length}/${DOCUMENT_COLLECTION_NAME_MAX}`" required>
      <UInput v-model="form.name" data-testid="collection-name" class="w-full" autofocus />
    </UFormField>
    <UFormField :label="t('metamodel.collections.description')" name="description" :error="errors.description" :hint="`${form.description.length}/${DOCUMENT_TEXT_MAX}`">
      <UTextarea v-model="form.description" data-testid="collection-description" class="w-full" :rows="2" />
    </UFormField>
    <UFormField :label="t('metamodel.collections.types')" name="metatypeIds" :error="errors.metatypeIds" :help="t('metamodel.collections.typesHelp')">
      <USelectMenu
        v-model="form.metatypeIds"
        data-testid="collection-types"
        :items="metatypeItems"
        value-key="value"
        multiple
        :placeholder="t('metamodel.collections.noType')"
        class="w-full"
      />
    </UFormField>

    <fieldset class="flex flex-col gap-2" data-testid="collection-chapters">
      <legend class="flex w-full items-center justify-between gap-2 font-medium text-highlighted">
        <span>{{ t('metamodel.collections.chapters', { count: form.chapters.length, limit: DOCUMENT_CHAPTER_LIMIT }) }}</span>
        <UButton data-testid="chapter-add" size="xs" icon="i-lucide-plus" :disabled="chapterFull" :label="t('metamodel.collections.addChapter')" @click="addChapter" />
      </legend>
      <p class="text-sm text-muted">{{ t('metamodel.collections.chaptersHelp') }}</p>
      <ol ref="listElement" class="flex flex-col gap-2">
        <li
          v-for="(chapter, index) in form.chapters"
          :key="chapter.key"
          data-testid="chapter-row"
          class="flex flex-col gap-2 rounded-md border border-default p-2 focus:outline-2 focus:outline-primary"
          tabindex="0"
          :aria-label="t('metamodel.collections.chapterRow', { position: index + 1, title: chapter.title })"
          draggable="true"
          @dragstart="dragged = index"
          @dragover.prevent
          @drop.prevent="drop(index)"
          @keydown="keydown($event, index)"
        >
          <div class="flex items-center gap-2">
            <UIcon name="i-lucide-grip-vertical" class="cursor-grab text-muted" data-testid="chapter-handle" :aria-label="t('metamodel.collections.drag', { title: chapter.title })" />
            <span class="text-sm text-muted">{{ index + 1 }}</span>
            <span class="flex-1" />
            <UButton data-testid="chapter-up" size="xs" color="neutral" variant="ghost" icon="i-lucide-arrow-up" :disabled="index === 0" :aria-label="t('metamodel.collections.moveUp', { title: chapter.title })" @click="move(index, index - 1)" />
            <UButton data-testid="chapter-down" size="xs" color="neutral" variant="ghost" icon="i-lucide-arrow-down" :disabled="index === form.chapters.length - 1" :aria-label="t('metamodel.collections.moveDown', { title: chapter.title })" @click="move(index, index + 1)" />
            <UButton data-testid="chapter-remove" size="xs" color="error" variant="ghost" icon="i-lucide-trash-2" :aria-label="t('metamodel.collections.removeChapter', { title: chapter.title })" @click="removeChapter(index)" />
          </div>
          <div class="grid gap-2 sm:grid-cols-2">
            <UFormField :label="t('metamodel.collections.chapterTitle')" :name="`chapters/${index}/title`" :error="errors[`chapters/${index}/title`]" :hint="`${chapter.title.length}/${DOCUMENT_CHAPTER_TITLE_MAX}`">
              <UInput v-model="chapter.title" data-testid="chapter-title" class="w-full" @update:model-value="titleChanged(chapter)" />
            </UFormField>
            <UFormField :label="t('metamodel.collections.chapterId')" :name="`chapters/${index}/chapterId`" :error="errors[`chapters/${index}/chapterId`]" :hint="`${chapter.chapterId.length}/${DOCUMENT_CHAPTER_ID_MAX}`">
              <UInput v-model="chapter.chapterId" data-testid="chapter-id" class="w-full" @update:model-value="chapter.idTouched = true" />
            </UFormField>
          </div>
          <UFormField :label="t('metamodel.collections.prompt')" :name="`chapters/${index}/prompt`" :error="errors[`chapters/${index}/prompt`]" :hint="`${chapter.prompt.length}/${DOCUMENT_TEXT_MAX}`">
            <UTextarea v-model="chapter.prompt" data-testid="chapter-prompt" class="w-full" :rows="2" />
          </UFormField>
        </li>
      </ol>
      <p v-if="form.chapters.length === 0" class="text-sm text-muted">{{ t('metamodel.collections.noChapters') }}</p>
    </fieldset>

    <div v-if="!staleChecked" class="flex justify-end gap-2">
      <UButton data-testid="collection-cancel" color="neutral" variant="ghost" :label="t('common.cancel')" @click="emit('cancel')" />
      <UButton type="submit" data-testid="collection-submit" :loading="submitting" :label="t('metamodel.save')" />
    </div>
  </form>
</template>
