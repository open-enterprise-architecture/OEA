<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { rateLimitMessage, type Rejection } from '../../../shared/api/problem'
import { refreshSession, session } from '../../../shared/state/session'
import { useUnsavedInputs } from '../../../shared/workspace/unsaved'
import { DOCUMENTATION_LIMITS, fetchDocumentChapter, updateDocumentChapter } from '../api/entityDocumentation'
import { fetchSolutionChapter, updateSolutionChapter } from '../api/solutionDocumentation'
import type { DocumentKeeper, KeptEntry } from '../offline/documentKeeper'
import type { KeptListed } from '../offline/keptContent'
import { canSave, characterCount, checkResolution, OTHER_LABEL, OWN_LABEL, prepareResolution, resolvesText, withReason, type CurrentChapter, type Resolution } from '../offline/keptTexts'
import MergeEditor from './MergeEditor.vue'

// "Resolve" of the list of kept texts (SCR-073; US-179, design D5 of us-179-offline-document-text): the current text of the chapter and the
// own text are merged line by line, a conflict block for every overlap, taken or completed as on GitHub. The length of the text is checked and
// shown only here, when the person resolves. "Save" writes with the version read, so the permission checks, the audit and the live editors
// of the chapter see a write from elsewhere (US-178 D7). The record stays locked while it is saved or discarded.
const props = defineProps<{ entry: KeptEntry; keeper: DocumentKeeper; fetchFn?: typeof fetch }>()
const emit = defineEmits<{
  /** the text is saved and the record deleted, or deleted for a withdrawn permission (`message` says what the page shows) */
  done: [message: string]
  /** the record got another reason: the list reads it again */
  moved: [message: string]
  cancel: []
}>()
const { t } = useI18n()

const listed = computed(() => props.entry.content as KeptListed)
const state = ref<'loading' | 'ready' | 'failed'>('loading')
const message = ref<string>()
const busy = ref(false)
const chapter = ref<CurrentChapter>()
const draft = ref<Resolution>({ title: '', alias: '', content: '' })
const prepared = ref(JSON.stringify(draft.value))
const previousMerge = ref<string>()
useUnsavedInputs({ dirty: () => state.value === 'ready' && JSON.stringify(draft.value) !== prepared.value, names: () => [t('tabs.inputs.keptTexts')] })

const showsText = computed(() => resolvesText(listed.value))
const checks = computed(() => checkResolution(listed.value, draft.value))
const saveable = computed(() => state.value === 'ready' && !busy.value && canSave(checks.value))
const document_ = computed(() => listed.value.document)

async function read(): Promise<{ ok: true; value: CurrentChapter } | { ok: false; rejection?: Rejection }> {
  try {
    const ref = document_.value
    const outcome =
      ref.kind === 'entity'
        ? await fetchDocumentChapter(ref.entityId, ref.collectionId, listed.value.chapterId, undefined, props.fetchFn)
        : await fetchSolutionChapter(ref.solutionId, ref.documentId, listed.value.chapterId, undefined, props.fetchFn)
    if (!outcome.ok) return { ok: false, rejection: outcome.rejection }
    const { title, alias, content, version } = outcome.value
    return { ok: true, value: { title, alias, content, version } }
  } catch {
    return { ok: false }
  }
}

/** The record gets another reason under its own lock; the list reads it again. */
async function moveTo(reason: 'deleted' | 'read-only', detail: string | undefined, text: string, holding = false) {
  const id = props.entry.recordId
  if (holding || (await props.keeper.acquire(id, 0))) await props.keeper.leave(id, withReason(listed.value, reason, detail))
  emit('moved', text)
}

/** A 403 follows D4 step 1: without the write permission the record is deleted from the device, else the document is read-only. */
async function forbidden(holding = false) {
  await refreshSession(props.fetchFn)
  const permission = document_.value.kind === 'entity' ? 'entity:write' : 'solution:write'
  if (session.me && !session.me.permissions.some((entry) => entry.permission === permission)) {
    const id = props.entry.recordId
    if (holding || (await props.keeper.acquire(id, 0))) await props.keeper.discard(id)
    emit('done', t('documentation.keptTexts.withdrawnNow'))
    return
  }
  await moveTo('read-only', 'forbidden', t('documentation.keptTexts.readOnlyNow'), holding)
}

/** Reads the chapter and prepares the merge; `previous` keeps the merge the person had when the chapter changed meanwhile. */
async function load(previous?: string) {
  state.value = 'loading'
  const outcome = await read()
  if (!outcome.ok) {
    const status = outcome.rejection?.status
    if (status === 404) return moveTo('deleted', undefined, t('documentation.keptTexts.deletedNow'))
    if (status === 403) return forbidden()
    state.value = 'failed'
    message.value = t('documentation.keptTexts.loadFailed')
    return
  }
  chapter.value = outcome.value
  draft.value = prepareResolution(listed.value, outcome.value)
  prepared.value = JSON.stringify(draft.value)
  previousMerge.value = previous
  state.value = 'ready'
}

onMounted(() => void load())

function fail(rejection: Rejection | undefined) {
  if (rejection?.status === 409 && rejection.invalidFields.includes('alias')) message.value = t('documentation.keptTexts.aliasTaken')
  else message.value = (rejection && rateLimitMessage(rejection)) ?? t('documentation.keptTexts.failed')
}

async function save() {
  const current = chapter.value
  if (!current || !saveable.value) return
  const id = props.entry.recordId
  busy.value = true
  message.value = undefined
  // the record is held while it is saved: no other tab resolves or discards it meanwhile
  if (!(await props.keeper.acquire(id, 0))) {
    busy.value = false
    message.value = t('documentation.keptTexts.inUse')
    return
  }
  const body = { title: draft.value.title.trim(), alias: draft.value.alias === '' ? null : draft.value.alias, content: draft.value.content }
  let rejection: Rejection | undefined
  let ok = false
  try {
    const ref = document_.value
    const outcome =
      ref.kind === 'entity'
        ? await updateDocumentChapter(ref.entityId, ref.collectionId, listed.value.chapterId, body, current.version, undefined, props.fetchFn)
        : await updateSolutionChapter(ref.solutionId, ref.documentId, listed.value.chapterId, body, current.version, undefined, props.fetchFn)
    ok = outcome.ok
    if (!outcome.ok) rejection = outcome.rejection
  } catch {
    // no connection: the text stays in the list
  }
  if (ok) {
    await props.keeper.discard(id)
    busy.value = false
    emit('done', t('documentation.keptTexts.saved'))
    return
  }
  busy.value = false
  const status = rejection?.status
  // a reason that changes the record is written under the lock that is held; the other answers let go of it
  if (status === 404) {
    await moveTo('deleted', undefined, t('documentation.keptTexts.deletedNow'), true)
    return
  }
  if (status === 409 && rejection?.invalidFields.includes('readOnlyReason')) {
    await moveTo('read-only', undefined, t('documentation.keptTexts.readOnlyNow'), true)
    return
  }
  if (status === 403) {
    await forbidden(true)
    return
  }
  props.keeper.letGo(id)
  if (status === 412) {
    // the chapter changed meanwhile: it is read again and the previous merge stays visible
    const merge = draft.value.content
    await load(merge)
    if (state.value === 'ready') message.value = t('documentation.keptTexts.stale')
  } else {
    fail(rejection)
  }
}

const chapterName = computed(() => listed.value.names.chapter)
</script>

<template>
  <section class="flex min-w-0 flex-col gap-3" data-testid="kept-resolve">
    <h2 class="text-lg font-semibold">{{ t('documentation.keptTexts.resolveTitle', { chapter: chapterName }) }}</h2>
    <p class="text-sm text-muted">{{ showsText ? t('documentation.keptTexts.resolveHint') : t('documentation.keptTexts.resolveHintName') }}</p>
    <p v-if="showsText" class="text-xs font-medium text-toned" data-testid="kept-resolve-sides">{{ t('documentation.keptTexts.sides') }}</p>
    <p v-if="state === 'loading'" class="text-sm text-muted" data-testid="kept-resolve-loading">{{ t('documentation.loading') }}</p>
    <UAlert v-if="message" color="warning" variant="subtle" :description="message" data-testid="kept-resolve-message" />

    <template v-if="state === 'ready'">
      <div class="grid gap-3 @3xl:grid-cols-[1fr_16rem]">
        <UFormField :label="t('documentation.keptTexts.titleField')" :error="checks.titleInvalid ? t('documentation.keptTexts.titleInvalid') : undefined">
          <div class="flex flex-col gap-1">
            <UInput v-model="draft.title" class="w-full" :maxlength="DOCUMENTATION_LIMITS.title" data-testid="kept-resolve-title" />
            <div v-if="listed.title && chapter && listed.title.own !== chapter.title" class="flex flex-wrap gap-1">
              <UButton size="xs" color="neutral" variant="outline" :label="t('documentation.keptTexts.useOwn')" data-testid="kept-title-own" @click="draft.title = listed.title!.own" />
              <UButton size="xs" color="neutral" variant="outline" :label="t('documentation.keptTexts.useCurrent')" data-testid="kept-title-current" @click="draft.title = chapter!.title" />
            </div>
          </div>
        </UFormField>
        <UFormField :label="t('documentation.keptTexts.aliasField')" :error="checks.aliasInvalid ? t('documentation.keptTexts.aliasInvalid') : undefined">
          <div class="flex flex-col gap-1">
            <UInput v-model="draft.alias" class="w-full" :maxlength="DOCUMENTATION_LIMITS.alias + 1" data-testid="kept-resolve-alias" />
            <div v-if="listed.alias && chapter && listed.alias.own !== chapter.alias" class="flex flex-wrap gap-1">
              <UButton size="xs" color="neutral" variant="outline" :label="t('documentation.keptTexts.useOwn')" data-testid="kept-alias-own" @click="draft.alias = listed.alias!.own ?? ''" />
              <UButton size="xs" color="neutral" variant="outline" :label="t('documentation.keptTexts.useCurrent')" data-testid="kept-alias-current" @click="draft.alias = chapter!.alias ?? ''" />
            </div>
          </div>
        </UFormField>
      </div>

      <MergeEditor
        v-if="showsText"
        v-model="draft.content"
        :other-label="OTHER_LABEL"
        :own-label="OWN_LABEL"
        :block-text="(n, total) => t('documentation.keptTexts.block', { n, total })"
        :accept-own-text="t('documentation.keptTexts.acceptOwn')"
        :accept-other-text="t('documentation.keptTexts.acceptCurrent')"
        :accept-both-text="t('documentation.keptTexts.acceptBoth')"
        :field-label="t('documentation.keptTexts.merged')"
        :previous-label="t('documentation.keptTexts.previousMerge')"
        :previous="previousMerge"
      >
        <p v-if="checks.tooLong" class="text-sm text-error" role="alert" data-testid="kept-resolve-too-long">
          {{ t('documentation.keptTexts.tooLong', { count: checks.characters, excess: checks.excess }) }}
        </p>
        <p v-else-if="checks.markersLeft" class="text-sm text-muted" data-testid="kept-resolve-markers-left">{{ t('documentation.keptTexts.markersLeft') }}</p>
      </MergeEditor>

      <div class="flex flex-wrap items-center gap-2">
        <UButton :disabled="!saveable" :loading="busy" icon="i-lucide-check" :label="t('documentation.keptTexts.save')" data-testid="kept-resolve-save" @click="save" />
        <UButton color="neutral" variant="outline" :disabled="busy" :label="t('documentation.keptTexts.cancel')" data-testid="kept-resolve-cancel" @click="emit('cancel')" />
        <span class="text-xs text-muted" data-testid="kept-resolve-count">{{ characterCount(draft.content) }} / {{ DOCUMENTATION_LIMITS.content }}</span>
      </div>
    </template>
    <div v-else-if="state === 'failed'">
      <UButton color="neutral" variant="outline" :label="t('documentation.keptTexts.cancel')" data-testid="kept-resolve-cancel" @click="emit('cancel')" />
    </div>
  </section>
</template>
