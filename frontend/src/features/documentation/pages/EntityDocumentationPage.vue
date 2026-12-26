<script setup lang="ts">
import { useToast } from '@nuxt/ui/composables/useToast'
import { computed, onBeforeUnmount, onMounted, provide, ref, shallowRef, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRouter } from 'vue-router'
import { repositoryAdapter, solutionAdapter, type DocumentationAdapter, type PageChapter, type PageDocument } from '../api/documentationAdapter'
import { fetchEntityDetails, fetchSolutionEntityDetails, searchEntities } from '../../../shared/api/entityDetails'
import {
  ALIAS_PATTERN,
  DOCUMENTATION_LIMITS,
  startEntityDocument,
  treeOf,
  type NewChapter,
} from '../api/entityDocumentation'
import { rateLimitMessage, type Rejection } from '../../../shared/api/problem'
import {
  discardSolutionDocument,
  fetchSolutionEntityDocuments,
  searchSolutionMentionTargets,
  startSolutionDocument,
  type SolutionDocumentSource,
  type SolutionEntityDocumentList,
  type SolutionSubject,
} from '../api/solutionDocumentation'
import { fetchSolution } from '../../solution/api/solutions'
import type { ChapterReferenceTarget } from '../../../shared/state/chapterReference'
import ChapterEditor from '../components/ChapterEditor.vue'
import ChapterTree from '../components/ChapterTree.vue'
import AssignSubjectDialog from '../components/AssignSubjectDialog.vue'
import MarkdownView from '../components/MarkdownView.vue'
import VersionsPanel from '../components/VersionsPanel.vue'
import { useEntityDetails, type SolutionContext } from '../../../shared/state/entityDetails'
import { MENTION_SUGGESTIONS, type MentionItem, type MentionSearch } from '../../../shared/state/entityMention'
import { useMentionNames } from '../state/mentionNames'
import { entitySearchKey } from '../state/drawio/entitySearch'
import { currentLanguage } from '../../../i18n'
import { ensureCapabilities, resetCapabilities } from '../state/rendering/capabilities'
import { saveText, sessionText, textMode } from '../state/chapterText'
import { sharedCodec } from '../state/sharedCodec'
import { useDocumentCollaboration } from '../state/useDocumentCollaboration'
import { chapterPresence, type ChapterPresence } from '../collab/presence'
import { usePointers } from '../collab/pointers'
import { SCHEMA_NUMBER, MAX_CONTENT_CHARACTERS, type ServerMessage } from '../collab/protocol'
import type { RelativePosition } from 'yjs'
import type { ChapterSession, SessionEvent } from '../collab/session'
import { createChapterKeeping, type Claimed, type KeepRename, type KeepTarget } from '../offline/chapterKeeping'
import { currentDocumentKeeper, currentDocumentRunner, mayKeepDocument } from '../offline/documentHost'
import type { ConnectionOptions, DocumentConnection, DocumentListener } from '../collab/connection'
import type { ChapterMarker } from '../components/ChapterTree.vue'
import PointerSurface from '../components/PointerSurface.vue'
import PresenceParticipants from '../../../shared/presence/PresenceParticipants.vue'
import { refreshSession, session } from '../../../shared/state/session'
import { usePageTitle } from '../../../shared/workspace/pageTitle'
import { useUnsavedInputs } from '../../../shared/workspace/unsaved'
import { useRefreshWhenShown } from '../../../shared/workspace/refresh'

// SCR-069 "Entity documentation" (US-071 AC3, US-129, US-130; design D8 of us-071-entity-documentation): the document of
// one entity in one collection. The left side holds the chapter tree with "New chapter", "New subchapter", "Rename" and
// "Delete"; the right side the selected chapter with its guiding question, the editor, "Save" and "Versions". Without
// `entity:write`, or for a read-only document, the page renders the content without actions. Leaving a chapter with
// unsaved changes asks first; a save or a structure change on a stale version offers "Reload".
//
// In the state of a solution (US-158; design D8 of us-071-solution-documentation) the same page edits the solution
// document through an adapter chosen by the route: it is marked "Solution: <name>", offers "Show repository state",
// "Edit in this solution" (a confirmation starts the solution document) and "Discard changes", marks the chapters
// changed against the repository text and names the warnings. Writing needs `solution:write` there. The repository page
// names the solutions revising it.
//
// In a solution of a plateau (US-159; design D7 of us-071-plateau-documentation) "Edit in this solution" copies the document
// of a predecessor-plateau solution: with several candidates a dialog asks for one, with one it names it. A changed source
// shows the notice "Changed in <solution> since the copy". A document whose subject left the baseline is opened by its ID
// (route `/solutions/{id}/documents/{documentId}`), is marked "No longer in the baseline" and can be assigned to another
// entity or discarded.
//
// Entity mentions `[[name#entity:<id>]]` (US-073; design D2 and D3 of us-073-entity-mentions) show the current name of the
// entity; typing `[[` in the editor searches the entities. In the state of a solution the names, the details and the search
// are those of the solution, including the entities it proposes; with "Show repository state" they are those of the repository.
const props = defineProps<{ id?: string; deltaId?: string; solutionId?: string; documentId?: string; collectionId?: string; fetchFn?: typeof fetch; createSocket?: ConnectionOptions['createSocket'] }>()
const { t } = useI18n()
const router = useRouter()
const { open: showDetails } = useEntityDetails()

const solutionMode = computed(() => props.solutionId !== undefined)
/** the page of one solution document by its ID, for a document without a subject */
const byDocument = computed(() => props.documentId !== undefined)
const collection = computed(() => props.collectionId ?? doc.value?.collectionId ?? '')
const entityId = computed<number | undefined>(() => (props.id !== undefined ? Number(props.id) : undefined))
const subject = computed<SolutionSubject | undefined>(() =>
  entityId.value !== undefined ? { entityId: entityId.value } : props.deltaId !== undefined ? { deltaId: props.deltaId } : undefined,
)
const orphaned = computed(() => doc.value?.orphaned === true)
const permissions = computed(() => new Set((session.me?.permissions ?? []).map((entry) => entry.permission)))
const canWrite = computed(() => permissions.value.has(solutionMode.value ? 'solution:write' : 'entity:write'))

const state = ref<'loading' | 'ready' | 'none' | 'gone' | 'failed'>('loading')
const entityName = ref('')
const solutionName = ref('')
/** the solution document being edited; without one, the page shows the repository document read-only */
const solutionDocumentId = ref<string>()
const listing = ref<SolutionEntityDocumentList>()
const repositoryShown = ref(false)
const doc = ref<PageDocument>()
const selectedId = ref<string>()
const chapter = ref<PageChapter>()
const draft = ref({ title: '', alias: '', content: '' })
const editorKey = ref(0)
const saving = ref(false)
const savedAt = ref(false)
const message = ref<string>()
const titleError = ref<string>()
const aliasError = ref<string>()
const starting = ref(false)
const startFailure = ref(false)
const chosenSource = ref<string>()
const assigning = ref(false)

/** the solution whose state the names and the details of the mentions are in; none for the repository document and its state */
const mentionContext = computed<SolutionContext | undefined>(() =>
  props.solutionId !== undefined && !repositoryShown.value ? { id: props.solutionId, name: solutionName.value } : undefined,
)
const mentionNames = useMentionNames({ solutionId: () => mentionContext.value?.id, fetchFn: props.fetchFn })
const adapter = computed<DocumentationAdapter | undefined>(() => {
  if (props.solutionId !== undefined && solutionDocumentId.value !== undefined && !repositoryShown.value) {
    return solutionAdapter(props.solutionId, solutionDocumentId.value, props.fetchFn)
  }
  return entityId.value !== undefined && props.collectionId !== undefined ? repositoryAdapter(entityId.value, props.collectionId, props.fetchFn) : undefined
})
const editingSolution = computed(() => adapter.value?.kind === 'solution')
/** the search of the `[[` list: the entities of the solution's state and its mentionable proposals, or the active entities */
const mentionSearch = computed<MentionSearch>(() => async (query, signal) => {
  const asItem = (entityId: number | null, deltaId: string | null, name: string, metatype: string): MentionItem => ({ entityId, deltaId, name, metatype })
  if (editingSolution.value && props.solutionId !== undefined) {
    const outcome = await searchSolutionMentionTargets(props.solutionId, query, { pageSize: MENTION_SUGGESTIONS, signal }, props.fetchFn)
    if (!outcome.ok) throw new Error('search failed')
    return outcome.value.items.map((item) => asItem(item.entityId, item.deltaId, item.name, item.metatype.name))
  }
  const outcome = await searchEntities(query, { pageSize: MENTION_SUGGESTIONS, signal }, props.fetchFn)
  if (!outcome.ok) throw new Error('search failed')
  return outcome.value.items.map((item) => asItem(item.id, null, item.name, item.metatype.name))
})
// the Draw.io editor in a label asks the same search (design D4 of us-077-drawio-entity-search)
provide(entitySearchKey, (query, signal) => mentionSearch.value(query, signal))
/** the documents of predecessor-plateau solutions the start can copy, for this collection */
const sources = computed<SolutionDocumentSource[]>(() => {
  const item = listing.value?.documents.find((candidate) => candidate.collectionId === collection.value && candidate.origin === 'repository')
  const offered = listing.value?.offered.find((candidate) => candidate.collectionId === collection.value)
  return item?.sources ?? offered?.sources ?? []
})
const writable = computed(() => canWrite.value && doc.value !== undefined && !doc.value.readOnly && (!solutionMode.value || editingSolution.value))
const canStartInSolution = computed(
  () => solutionMode.value && canWrite.value && !editingSolution.value && listing.value !== undefined && !listing.value.readOnly,
)
const tree = computed(() => treeOf(doc.value?.chapters ?? []))
const selected = computed(() => tree.value.find((node) => node.id === selectedId.value))
/** the chapters of the shown document in the order of the tree: what chapter references resolve against and the `{{` list offers */
const referenceTargets = computed<ChapterReferenceTarget[]>(() =>
  tree.value.map((node) => ({ referenceId: node.referenceId, id: node.id, title: node.title, alias: node.alias ?? null })),
)
// the names of the mentions of what the page shows: the chapter as loaded, and the text in the editor
watch(
  () => [chapter.value?.content, draft.value.content, mentionContext.value?.id] as const,
  ([loaded, edited]) => void mentionNames.request([loaded ?? '', edited]),
  { immediate: true },
)
const saveDirty = computed(
  () =>
    chapter.value !== undefined &&
    (draft.value.title !== chapter.value.title || draft.value.alias !== (chapter.value.alias ?? '') || draft.value.content !== chapter.value.content),
)
/** Own changes that are not stored: in the shared text those of the session, with "Save" those of the draft. */
const dirty = computed(() => (sessionActive.value ? text.value.dirty.value || (renamePending.value && !connection.value?.live()) : saveDirty.value))
/** Own changes that are neither saved nor kept on the device: only these are asked about (US-179, design D6). */
const unprotected = computed(() => dirty.value && !(sessionActive.value && keeping.state.kept === true))
const aliasInvalid = computed(() => draft.value.alias !== '' && (draft.value.alias.length > DOCUMENTATION_LIMITS.alias || !ALIAS_PATTERN.test(draft.value.alias)))
const titleInvalid = computed(() => draft.value.title.trim() === '' || draft.value.title.length > DOCUMENTATION_LIMITS.title)
const canSubchapter = computed(() => selected.value !== undefined && selected.value.level < DOCUMENTATION_LIMITS.depth)
const chapterCountReached = computed(() => (doc.value?.chapters.length ?? 0) >= DOCUMENTATION_LIMITS.chapters)

// ── the shared text (US-178; design D1 to D11 of us-178-document-co-editing) ──
// With the collaboration the open chapter is a session on the WebSocket of the document: the text saves by itself, title and
// alias go as `rename`, and the tree follows the messages of the others. Only `documentCollaboration: false` of the
// capabilities switches the page to "Save" (D11).
const capsReady = ref(false)
const mode = computed(() => textMode())
const collab = useDocumentCollaboration({
  path: () => (capsReady.value && mode.value === 'session' && state.value === 'ready' ? adapter.value?.collaborationPath : undefined),
  createSocket: props.createSocket,
})
const connection = collab.connection
const chapterSession = shallowRef<ChapterSession>()
const presence = shallowRef<ChapterPresence>()
const seat = ref<string>()
/** The chapter is open as a shared text; it stays open, read-only, when the right or the document ended, so that the text can be copied. */
const sessionActive = computed(() => mode.value === 'session' && chapterSession.value !== undefined)
const tick = collab.tick
const sessionTxt = sessionText(() => chapterSession.value, () => connection.value?.state, tick)
const saveTxt = saveText(
  () => saveDirty.value,
  () => saving.value,
  () => savedAt.value,
  () => save(),
)
const text = computed(() => (mode.value === 'session' ? sessionTxt : saveTxt))
const unavailable = computed(() => {
  void tick.value
  const current = connection.value?.state
  return mode.value === 'session' && current !== undefined && !current.everLive && current.status !== 'connecting' && current.status !== 'live'
})
const statusLabel = computed(() => {
  const status = text.value.status.value
  if (status === 'offline' && keeping.state.limit) return t('documentation.collab.status.keepLimit')
  if (status === 'offline' && keeping.state.kept === true) return t('documentation.collab.status.offlineKept')
  return status === 'idle' ? undefined : t(`documentation.collab.status.${status}`)
})
const statusColour = computed(() => {
  const status = text.value.status.value
  return status === 'offline' || status === 'tooLong' ? 'warning' : status === 'readOnly' ? 'neutral' : 'success'
})
// counted at most once a second: the whole text is written as Markdown for it
const characters = ref(0)
let countTimer: ReturnType<typeof setTimeout> | undefined
const count = () => {
  countTimer = undefined
  characters.value = Array.from(chapterSession.value?.text() ?? '').length
}
watch([tick, chapterSession], ([, current], [, before]) => {
  if (current !== before) {
    clearTimeout(countTimer)
    count()
  } else countTimer ??= setTimeout(count, 1000)
})
onBeforeUnmount(() => clearTimeout(countTimer))
/** The notice of an ended chapter or a withdrawn right; the text stays open for copying. */
const notice = ref<{ key: string; person?: string; limit?: number }>()
const people = collab.people
/** The shared text ended for this person (deleted, went live, access withdrawn): it only stays for copying. */
const ended = computed(() => sessionActive.value && text.value.status.value === 'readOnly')

function sessionEvent(event: SessionEvent) {
  if (event.type === 'closed') {
    notice.value = event.reason === 'deleted' ? { key: 'deleted', person: event.person ?? undefined } : event.reason === 'went-live' ? { key: 'wentLive' } : { key: 'access' }
  } else if (event.type === 'writable' && !event.writable) {
    notice.value = { key: 'access' }
  } else if (event.type === 'writable') {
    notice.value = undefined
  } else if (event.type === 'schema-mismatch') {
    notice.value = { key: 'mismatch' }
  } else if (event.type === 'saved') {
    // the panel of the versions and a restore work with the version of the chapter
    if (chapter.value) chapter.value = { ...chapter.value, version: Math.max(chapter.value.version, event.version) }
  } else if (event.type === 'oversized') {
    notice.value = { key: 'tooLong', limit: MAX_CONTENT_CHARACTERS }
  }
  tick.value++
}

let attachedTo: typeof connection.value

// ── the kept text (US-179; design D1, D3 and D6 of us-179-offline-document-text) ──
// The text of the open chapter is kept on the device while it is not saved and the connection is down or does not confirm it; the page opens
// the record of the chapter before it connects. The decisions are in `createChapterKeeping`; readers, "Save" and a page without key keep nothing.
const keepRename = computed<KeepRename | undefined>(() => {
  if (!renamePending.value || !chapter.value) return undefined
  const title = draft.value.title.trim()
  const alias = draft.value.alias === '' ? null : draft.value.alias
  return {
    ...(title !== chapter.value.title ? { title: { own: title, base: chapter.value.title } } : {}),
    ...(alias !== (chapter.value.alias ?? null) ? { alias: { own: alias, base: chapter.value.alias ?? null } } : {}),
  }
})
const keeping = createChapterKeeping({
  keeper: () => (mode.value === 'session' && canWrite.value && mayKeepDocument(solutionMode.value ? 'solution' : 'entity') ? currentDocumentKeeper(() => props.fetchFn) : undefined),
  live: () => connection.value?.live() === true,
  rename: () => keepRename.value,
  taken: () => void reloadTaken(),
  handOver: () => void currentDocumentRunner(() => props.fetchFn)?.trigger(),
})
const claiming = ref(false)
/** The person confirmed to drop the unsaved text of the chapter they leave. */
let discarding = false
let attachGeneration = 0

function keepTarget(open: PageChapter): KeepTarget | undefined {
  const source = adapter.value
  if (!source) return undefined
  const document =
    source.kind === 'solution' && props.solutionId !== undefined && solutionDocumentId.value !== undefined
      ? ({ kind: 'solution', solutionId: props.solutionId, documentId: solutionDocumentId.value } as const)
      : entityId.value !== undefined && props.collectionId !== undefined
        ? ({ kind: 'entity', entityId: entityId.value, collectionId: props.collectionId } as const)
        : undefined
  if (!document) return undefined
  return {
    chapterId: open.id,
    document,
    schema: SCHEMA_NUMBER,
    names: () => ({ document: collectionLabel.value, chapter: chapter.value?.id === open.id ? chapter.value.title : open.title, subject: entityName.value }),
  }
}

/** Another owner took the kept record while the tab was in the back-forward cache: the chapter is read again, the former state is not written. */
async function reloadTaken() {
  const id = selectedId.value
  keeping.abandon()
  attachGeneration++
  if (chapterSession.value && seat.value !== undefined) connection.value?.release(seat.value)
  presence.value?.stop()
  presence.value = undefined
  seat.value = undefined
  chapterSession.value = undefined
  attachedTo = undefined
  if (id !== undefined) await loadChapter(id)
}

function detachSession(discard = false) {
  attachGeneration++
  const session = chapterSession.value
  // what waits is written and the lock let go; a text neither saved nor kept is dropped
  if (session) void keeping.leave(session, discard)
  else keeping.abandon()
  claiming.value = false
  presence.value?.stop()
  presence.value = undefined
  if (seat.value !== undefined) connection.value?.release(seat.value)
  seat.value = undefined
  chapterSession.value = undefined
  notice.value = undefined
}

/** Opens the chapter on the connection: a session for a writer, a seat for a reader. */
function attachSession() {
  const current = connection.value
  const open = chapter.value
  // a chapter that became read-only keeps the text of the person; only another chapter or document replaces it
  if (chapterSession.value && attachedTo === current && seat.value === open?.id) return
  detachSession(discarding)
  discarding = false
  attachedTo = current
  if (!current || !open || mode.value !== 'session') return
  if (writable.value) {
    const target = keepTarget(open)
    if (target && mode.value === 'session' && canWrite.value && mayKeepDocument(solutionMode.value ? 'solution' : 'entity')) {
      // the record of the chapter is opened before the session connects; without a key there is none and no wait
      const mine = attachGeneration
      claiming.value = true
      void keeping
        .claim(target, { title: open.title, alias: open.alias ?? null })
        .catch(() => undefined)
        .then((claimed) => {
          if (mine !== attachGeneration) return
          claiming.value = false
          startSession(current, open, claimed)
        })
      return
    }
    startSession(current, open, undefined)
  } else {
    seat.value = open.id
    current.read(open.id, {
      saved: (message) => void readerSaved(open.id, message),
      closed: (reason) => void readerClosed(open.id, reason),
    })
  }
}

/** Creates the session of the chapter, restored from the kept record when there is one. */
function startSession(current: DocumentConnection, open: PageChapter, restored: Claimed | undefined) {
  let claimed = restored
  seat.value = open.id
  const options = {
    chapter: open.id,
    codec: sharedCodec(),
    initialMarkdown: open.content,
    writer: true,
    schema: SCHEMA_NUMBER,
    onChange: () => tick.value++,
    onEvent: sessionEvent,
  }
  let created: ChapterSession
  try {
    created = current.session({ ...options, ...(claimed ? { restore: claimed.snapshot } : {}) })
  } catch {
    // a record that does not restore stays for the runner
    keeping.abandon()
    claimed = undefined
    created = current.session(options)
  }
  chapterSession.value = created
  if (claimed?.title !== undefined) draft.value = { ...draft.value, title: claimed.title }
  if (claimed?.alias !== undefined) draft.value = { ...draft.value, alias: claimed.alias ?? '' }
  keeping.attach(created, claimed)
  presence.value = chapterPresence({
    doc: created.doc,
    chapter: open.id,
    connection: current,
    self: () => {
      const self = current.state.participants.find((participant) => participant.participantId === current.state.selfId)
      return self ? { name: self.displayName, colour: self.colour } : undefined
    },
  })
}

/** A reader of the chapter sees what was saved, at most every 2 s. */
async function readerSaved(id: string, message: Extract<ServerMessage, { type: 'saved' }>) {
  if (chapter.value?.id !== id) return
  if (typeof message.content === 'string') {
    chapter.value = { ...chapter.value, content: message.content, version: message.version }
    draft.value = { ...draft.value, content: message.content }
  } else {
    await loadChapter(id)
  }
}

async function readerClosed(id: string, reason: string) {
  if (chapter.value?.id !== id) return
  if (reason === 'deleted') await readAgain(() => true)
}

// the connection comes after the document; sessions follow the connection and the open chapter
watch([connection, () => chapter.value?.id, writable, mode], () => attachSession(), { flush: 'post' })
onBeforeUnmount(detachSession)

const listener: DocumentListener = {
  structure: () => void structureChanged(),
  renamed: (message) => renamedByOthers(message),
  renameRejected: (message) => {
    if (message.field === 'alias') aliasError.value = t('documentation.errors.aliasTaken')
    else titleError.value = t('documentation.errors.title')
  },
}
watch(
  connection,
  (current, before) => {
    before?.listeners.delete(listener)
    current?.listeners.add(listener)
  },
  { immediate: true },
)

/** Someone changed the structure: the tree is read again, the open chapter stays where it is. */
async function structureChanged() {
  if (state.value !== 'ready' || !adapter.value) return
  const outcome = await adapter.value.fetchDocument(currentLanguage())
  if (!outcome.ok) return
  doc.value = outcome.value
  if (selectedId.value !== undefined && !tree.value.some((node) => node.id === selectedId.value) && notice.value === undefined) {
    notice.value = { key: 'deleted' }
  }
}

function renamedByOthers(message: Extract<ServerMessage, { type: 'renamed' }>) {
  if (!doc.value) return
  doc.value = { ...doc.value, chapters: doc.value.chapters.map((node) => (node.id === message.chapter ? { ...node, title: message.title, alias: message.alias } : node)) }
  if (chapter.value?.id !== message.chapter) return
  // a field the person did not change follows the other person; what the person typed stays and is sent
  const before = chapter.value
  chapter.value = { ...before, title: message.title, alias: message.alias }
  if (draft.value.title.trim() === before.title) draft.value.title = message.title
  if (draft.value.alias === (before.alias ?? '')) draft.value.alias = message.alias ?? ''
}

// title and alias go as `rename` a moment after the last key, at once when the person leaves the chapter, and after the
// connection returned; an invalid value is not sent
let renameTimer: ReturnType<typeof setTimeout> | undefined
const renamePending = computed(
  () =>
    sessionActive.value && writable.value && notice.value === undefined && chapter.value !== undefined && !titleInvalid.value && !aliasInvalid.value &&
    (draft.value.title.trim() !== chapter.value.title || draft.value.alias !== (chapter.value.alias ?? '')),
)
function sendRename() {
  clearTimeout(renameTimer)
  if (!renamePending.value || !connection.value?.live()) return
  titleError.value = aliasError.value = undefined
  connection.value.send({ type: 'rename', chapter: chapter.value!.id, title: draft.value.title.trim(), alias: draft.value.alias === '' ? null : draft.value.alias })
}
watch(
  () => connection.value?.state.status,
  (now) => {
    // the chapter is entered first
    if (now === 'live') renameTimer = setTimeout(sendRename, 0)
  },
)
watch(
  () => [draft.value.title, draft.value.alias] as const,
  () => {
    if (!sessionActive.value || !chapter.value) return
    clearTimeout(renameTimer)
    renameTimer = setTimeout(sendRename, 600)
  },
)
onBeforeUnmount(() => clearTimeout(renameTimer))
// the keeping looks at the session with every change and when the title or alias change; its listeners (hidden tab, `pagehide`, back-forward cache) go with the page
watch(tick, () => keeping.evaluate())
watch(keepRename, () => keeping.evaluate())
const stopKeeping = keeping.listen()
onBeforeUnmount(stopKeeping)

// the markers of the tree: the others by the chapter they are in
const markers = computed<Record<string, ChapterMarker[]>>(() => {
  void tick.value
  const current = connection.value?.state
  const result: Record<string, ChapterMarker[]> = {}
  if (!current || current.status !== 'live') return result
  for (const person of current.participants) {
    const chapterId = current.where[person.participantId]
    if (!chapterId || person.participantId === current.selfId) continue
    const key = person.personId === null ? `admin:${person.displayName}` : `person:${person.personId}`
    const list = (result[chapterId] ??= [])
    if (!list.some((entry) => entry.key === key)) list.push({ key, displayName: person.displayName, colour: person.colour })
  }
  return result
})

// the pointers of the others over the open chapter
const editorRef = ref<{ blockOf?: (position: RelativePosition) => number | undefined; positionOf?: (block: number) => string | undefined }>()
// a writer's pointer follows its block in the text; a reader has no text and takes the index of the block
const pointerState = usePointers(
  () => connection.value,
  () => chapter.value?.id,
  (position) => editorRef.value?.blockOf?.(position),
  () => sessionActive.value,
)
const pointers = pointerState.pointers
function sendPointer(block: number, x: number, y: number) {
  const position = editorRef.value?.positionOf?.(block)
  if (chapter.value) connection.value?.send({ type: 'pointer', chapter: chapter.value.id, block, x, y, ...(position ? { position } : {}) })
}

/** The shared text holds something this editor cannot show: it stops, so that nothing of it is removed for everybody. */
function contentFailed() {
  chapterSession.value?.close('content')
  notice.value = { key: 'contentError' }
}

async function copyText() {
  const value = chapterSession.value?.text() ?? draft.value.content
  try {
    await navigator.clipboard.writeText(value)
    toast.add({ title: t('documentation.collab.closed.copied'), color: 'success' })
  } catch {
    toast.add({ title: t('documentation.collab.closed.copyFailed'), color: 'error' })
  }
}
const toast = useToast()

function fail(rejection: Rejection | undefined) {
  message.value = rateLimitMessage(rejection) ?? t('documentation.errors.generic')
}

// ── loading ──
async function loadDocument(): Promise<boolean> {
  const current = adapter.value
  if (!current) {
    state.value = 'none'
    return false
  }
  const outcome = await current.fetchDocument(currentLanguage())
  if (outcome.ok) {
    doc.value = outcome.value
    if (byDocument.value) entityName.value = outcome.value.subject?.name ?? ''
    state.value = 'ready'
    return true
  }
  state.value = outcome.rejection.status === 404 ? 'none' : 'failed'
  return false
}

async function loadChapter(id: string, current?: () => boolean) {
  const outcome = await adapter.value!.fetchChapter(id, currentLanguage())
  // a refresh whose answer came while the person began to type is dropped (design D8)
  if (current && !current()) return
  if (!outcome.ok) {
    chapter.value = undefined
    fail(outcome.rejection)
    return
  }
  chapter.value = outcome.value
  draft.value = { title: outcome.value.title, alias: outcome.value.alias ?? '', content: outcome.value.content }
  editorKey.value++
  titleError.value = aliasError.value = message.value = undefined
  savedAt.value = false
}

/** Reads the subject's name and, in a solution, the solution and its documents of the subject; `gone` for an unknown one. */
async function loadSubject(): Promise<'ok' | 'gone'> {
  if (props.solutionId !== undefined && props.documentId !== undefined) {
    const solution = await fetchSolution(props.solutionId, props.fetchFn).catch(() => undefined)
    solutionName.value = solution?.name ?? ''
    solutionDocumentId.value = props.documentId
    return 'ok'
  }
  if (props.solutionId === undefined) {
    const details = await fetchEntityDetails(entityId.value!, props.fetchFn)
    entityName.value = details.ok ? details.value.name : `#${entityId.value}`
    return details.ok === false && details.rejection.status === 404 ? 'gone' : 'ok'
  }
  const [solution, documents, details] = await Promise.all([
    fetchSolution(props.solutionId, props.fetchFn).catch(() => undefined),
    fetchSolutionEntityDocuments(props.solutionId, subject.value!, currentLanguage(), props.fetchFn),
    fetchSolutionEntityDetails(props.solutionId, subject.value!, props.fetchFn),
  ])
  solutionName.value = solution?.name ?? ''
  entityName.value = details.ok ? details.value.name : entityId.value !== undefined ? `#${entityId.value}` : ''
  if (!documents.ok) return documents.rejection.status === 404 ? 'gone' : 'ok'
  listing.value = documents.value
  const item = documents.value.documents.find((candidate) => candidate.collectionId === collection.value)
  solutionDocumentId.value = item?.origin === 'solution' ? (item.documentId ?? undefined) : undefined
  return 'ok'
}

async function settle(): Promise<void> {
  if (!sessionActive.value || !connection.value?.live()) return
  sendRename()
  await text.value.flush(5000)
}

async function select(id: string | undefined) {
  if (id === selectedId.value && chapter.value) return
  // a shared text is handed in and waited for (up to 5 s); a text that stays unsaved asks, and so does one without a
  // connection, at once (design D9)
  await settle()
  if (unprotected.value) {
    if (!(await confirmDiscard())) return
    // the person chose to drop what is neither saved nor kept
    discarding = true
  }
  selectedId.value = id
  chapter.value = undefined
  if (id) {
    await router.replace({ query: { ...router.currentRoute.value.query, chapter: id } })
    await loadChapter(id)
  }
}

/**
 * Reads the document again when the page is shown: the tree and the version, and the selected chapter unless it has input that is
 * not saved (design D8 of us-173-work-area-tabs). A document that is gone shows "not available", a failure keeps what is shown.
 */
async function readAgain(current: () => boolean) {
  const source = adapter.value
  if (!source || state.value !== 'ready') return
  const outcome = await source.fetchDocument(currentLanguage())
  if (!current()) return
  if (!outcome.ok) {
    if (outcome.rejection.status === 404) state.value = 'none'
    return
  }
  doc.value = outcome.value
  if (selectedId.value !== undefined && !tree.value.some((node) => node.id === selectedId.value)) {
    await select(tree.value[0]?.id)
    return
  }
  if (selectedId.value !== undefined && !dirty.value) await loadChapter(selectedId.value, current)
}

async function load() {
  state.value = 'loading'
  // the rendering capabilities are read once per document load (design D4 of us-078-plantuml-drawio)
  resetCapabilities()
  capsReady.value = false
  const [details] = await Promise.all([loadSubject(), refreshSession(props.fetchFn), ensureCapabilities(props.fetchFn)])
  capsReady.value = true
  if (details === 'gone') {
    state.value = 'gone'
    return
  }
  if (await loadDocument()) {
    const wanted = router.currentRoute.value.query.chapter
    const first = tree.value.find((node) => node.id === wanted) ?? tree.value[0]
    selectedId.value = undefined
    await select(first?.id)
  }
}
onMounted(load)

// ── unsaved changes ──
const leaving = ref<((leave: boolean) => void) | undefined>()

function confirmDiscard(): Promise<boolean> {
  return new Promise((resolve) => {
    leaving.value = resolve
  })
}

function answerLeave(leave: boolean) {
  leaving.value?.(leave)
  leaving.value = undefined
}

// closing the tab, a logout and the browser ask for the chapter (design D6 of us-173-work-area-tabs); "Save" saves it
useUnsavedInputs({ dirty: () => unprotected.value, names: () => [draft.value.title || t('documentation.chapter.unsaved')], settle, save: () => (sessionActive.value ? text.value.flush(5000) : save()) })
// "<collection>: <entity>"; a document that is not started yet takes the name of the collection from the listing
const collectionLabel = computed(
  () =>
    doc.value?.collectionName ??
    listing.value?.documents.find((candidate) => candidate.collectionId === collection.value)?.collectionName ??
    listing.value?.offered.find((candidate) => candidate.collectionId === collection.value)?.name ??
    t('tabs.route.entityDocumentation'),
)
usePageTitle(() => (entityName.value ? `${collectionLabel.value}: ${entityName.value}` : doc.value ? collectionLabel.value : undefined))

// ── a stale version ──
const stale = ref(false)

async function reload() {
  stale.value = false
  const keep = selectedId.value
  chapter.value = undefined
  selectedId.value = undefined
  if (await loadDocument()) {
    await select(tree.value.find((node) => node.id === keep)?.id ?? tree.value[0]?.id)
  }
}

/** Applies a rejected write: 412 asks for a reload, the other problems name their field. */
function rejected(rejection: Rejection) {
  if (rejection.status === 412) {
    stale.value = true
  } else if (rejection.status === 409 && rejection.problemType.endsWith('solution-completed')) {
    message.value = t('documentation.errors.solutionCompleted')
    void loadDocument()
  } else if (rejection.status === 409 && rejection.invalidFields.includes('readOnlyReason')) {
    message.value = t('documentation.errors.readOnly')
    void loadDocument()
  } else if (rejection.status === 409 && rejection.invalidFields.includes('alias')) {
    aliasError.value = t('documentation.errors.aliasTaken')
  } else if (rejection.invalidFields.includes('title')) {
    titleError.value = t('documentation.errors.title')
  } else if (rejection.invalidFields.includes('chapters')) {
    message.value = t('documentation.errors.chapters')
  } else if (rejection.invalidFields.includes('parentId')) {
    message.value = t('documentation.errors.parent')
  } else if (rejection.invalidFields.includes('position')) {
    message.value = t('documentation.errors.position')
  } else if (rejection.invalidFields.includes('templateId')) {
    message.value = t('documentation.errors.template')
  } else {
    fail(rejection)
  }
}

// ── save ──
async function save(): Promise<boolean> {
  if (!chapter.value || !writable.value || titleInvalid.value || aliasInvalid.value) return false
  saving.value = true
  message.value = titleError.value = aliasError.value = undefined
  const outcome = await adapter.value!.updateChapter(
    chapter.value.id,
    { title: draft.value.title.trim(), alias: draft.value.alias === '' ? null : draft.value.alias, content: draft.value.content },
    chapter.value.version,
    currentLanguage(),
  )
  saving.value = false
  if (outcome.ok) {
    chapter.value = outcome.value
    draft.value = { title: outcome.value.title, alias: outcome.value.alias ?? '', content: outcome.value.content }
    savedAt.value = true
    await loadDocument()
    return true
  }
  rejected(outcome.rejection)
  return false
}

// ── the structure ──
/**
 * A change of the structure on the version the page knows. In the shared text others change the structure all the time, so
 * a `412` reads the document again and repeats the change once on the current version (design D9 of us-178-document-co-editing);
 * with "Save" the person is asked to reload.
 */
async function onCurrentVersion<T extends { ok: boolean; rejection?: Rejection }>(call: (version: number) => Promise<T>): Promise<T> {
  let outcome = await call(doc.value!.version)
  if (!outcome.ok && outcome.rejection?.status === 412 && mode.value === 'session' && (await loadDocument())) {
    outcome = await call(doc.value!.version)
  }
  return outcome
}

async function applyStructure(outcome: Awaited<ReturnType<DocumentationAdapter['moveChapter']>>, afterwards?: string) {
  if (!outcome.ok) {
    rejected(outcome.rejection)
    return
  }
  message.value = undefined
  doc.value = outcome.value
  const keep = afterwards ?? selectedId.value
  if (!tree.value.some((node) => node.id === keep)) {
    selectedId.value = undefined
    chapter.value = undefined
    await select(tree.value[0]?.id)
  } else if (afterwards) {
    selectedId.value = undefined
    await select(afterwards)
  }
}

async function move(id: string, parentId: string | null, position: number) {
  if (!doc.value || !writable.value) return
  await applyStructure(await onCurrentVersion((version) => adapter.value!.moveChapter(id, { parentId, position }, version, currentLanguage())))
}

const dialog = ref<{ kind: 'new' | 'sub'; parentId?: string }>()
const dialogOpen = computed({
  get: () => dialog.value !== undefined,
  set: (value: boolean) => {
    if (!value) dialog.value = undefined
  },
})
const newChapter = ref({ title: '', alias: '' })
const newError = ref<string>()

function openNew(kind: 'new' | 'sub') {
  newChapter.value = { title: '', alias: '' }
  newError.value = undefined
  dialog.value = { kind, parentId: kind === 'sub' ? selectedId.value : undefined }
}

const newInvalid = computed(
  () =>
    newChapter.value.title.trim() === '' ||
    newChapter.value.title.length > DOCUMENTATION_LIMITS.title ||
    (newChapter.value.alias !== '' && (newChapter.value.alias.length > DOCUMENTATION_LIMITS.alias || !ALIAS_PATTERN.test(newChapter.value.alias))),
)

async function create(body: NewChapter): Promise<boolean> {
  if (!doc.value) return false
  const before = new Set(doc.value.chapters.map((node) => node.id))
  const outcome = await onCurrentVersion((version) => adapter.value!.createChapter(body, version, currentLanguage()))
  if (!outcome.ok) {
    if (outcome.rejection.invalidFields.includes('alias')) {
      newError.value = t('documentation.errors.aliasTaken')
    } else {
      rejected(outcome.rejection)
    }
    return false
  }
  const created = outcome.value.chapters.find((node) => !before.has(node.id))
  await applyStructure(outcome, created?.id)
  return true
}

async function submitNew() {
  if (newInvalid.value || !dialog.value) return
  const body: NewChapter = { title: newChapter.value.title.trim(), ...(newChapter.value.alias ? { alias: newChapter.value.alias } : {}), ...(dialog.value.parentId ? { parentId: dialog.value.parentId } : {}) }
  if (await create(body)) dialog.value = undefined
}

const newChapterItems = computed(() => [
  [{ label: t('documentation.tree.emptyChapter'), icon: 'i-lucide-file-plus', onSelect: () => openNew('new') }],
  ...(doc.value && doc.value.availableTemplates.length > 0
    ? [doc.value.availableTemplates.map((template) => ({ label: template.title, icon: 'i-lucide-file-text', onSelect: () => void create({ templateId: template.id }) }))]
    : []),
])

const titleField = ref<{ inputRef?: HTMLInputElement }>()
function rename() {
  titleField.value?.inputRef?.focus()
  titleField.value?.inputRef?.select()
}

const deleting = ref(false)
async function confirmDelete() {
  if (!doc.value || !selected.value) return
  if (dirty.value) draft.value = { title: chapter.value?.title ?? '', alias: chapter.value?.alias ?? '', content: chapter.value?.content ?? '' }
  const chosen = selected.value.id
  const outcome = await onCurrentVersion((version) => adapter.value!.deleteChapter(chosen, version, currentLanguage()))
  deleting.value = false
  await applyStructure(outcome)
}

// ── versions ──
const versionsOpen = ref(false)

async function restored(value: PageChapter) {
  chapter.value = value
  draft.value = { title: value.title, alias: value.alias ?? '', content: value.content }
  editorKey.value++
  await loadDocument()
}

// ── without a document ──
async function start() {
  starting.value = true
  startFailure.value = false
  const outcome = await startEntityDocument(entityId.value!, collection.value, currentLanguage(), props.fetchFn)
  starting.value = false
  if (outcome.ok) {
    await load()
  } else {
    startFailure.value = true
  }
}

// ── in the state of a solution ──
const startDialog = ref(false)
const discardDialog = ref(false)

/** "Edit in this solution": the choice is required with two or more sources, and the only source is copied. */
function openStart() {
  chosenSource.value = undefined
  startFailure.value = false
  startDialog.value = true
}

const startReady = computed(() => sources.value.length < 2 || chosenSource.value !== undefined)

/** "Edit in this solution" after the confirmation: copies the document of the source, else the repository document. */
async function startInSolution() {
  if (!startReady.value) return
  starting.value = true
  startFailure.value = false
  const source = sources.value.length === 1 ? sources.value[0].documentId : chosenSource.value
  const outcome = await startSolutionDocument(props.solutionId!, subject.value!, collection.value, currentLanguage(), props.fetchFn, source)
  starting.value = false
  startDialog.value = false
  if (outcome.ok) {
    repositoryShown.value = false
    await load()
  } else {
    startFailure.value = true
  }
}

async function discard() {
  if (!doc.value || !solutionDocumentId.value) return
  const outcome = await discardSolutionDocument(props.solutionId!, solutionDocumentId.value, doc.value.version, props.fetchFn)
  discardDialog.value = false
  if (outcome.ok) {
    repositoryShown.value = false
    if (byDocument.value) {
      await router.replace(`/solutions/${encodeURIComponent(props.solutionId!)}`)
      return
    }
    await load()
  } else if (outcome.rejection.status === 412) {
    stale.value = true
  } else {
    fail(outcome.rejection)
  }
}

/** The document was assigned to another subject: its page is now the page of that subject. */
async function assigned(document: PageDocument & { subject?: { entityId: number | null; deltaId: string | null } }) {
  assigning.value = false
  const target = document.subject
  const base = `/solutions/${encodeURIComponent(props.solutionId!)}`
  if (target?.entityId) {
    await router.replace(`${base}/entities/${target.entityId}/documentation/${encodeURIComponent(document.collectionId ?? collection.value)}`)
  } else if (target?.deltaId) {
    await router.replace(`${base}/deltas/${encodeURIComponent(target.deltaId)}/documentation/${encodeURIComponent(document.collectionId ?? collection.value)}`)
  } else {
    await load()
  }
}

function showDocumentDetails() {
  void showDetails(
    { ...(entityId.value !== undefined ? { entityId: entityId.value } : { deltaId: props.deltaId }), name: entityName.value },
    props.solutionId ? { solution: { id: props.solutionId, name: solutionName.value } } : {},
  )
}

/** The page of a solution revising the repository document. */
function revisionRoute(solutionId: string): string {
  return `/solutions/${encodeURIComponent(solutionId)}/entities/${entityId.value}/documentation/${encodeURIComponent(collection.value)}`
}

watch(() => [props.collectionId, props.documentId], () => void load())
watch(repositoryShown, () => void load())
const readOnlyReason = computed(() => (doc.value?.readOnlyReason ? t(`documentation.readOnly.${doc.value.readOnlyReason}`) : undefined))
const canDiscard = computed(() => editingSolution.value && canWrite.value && (!doc.value?.readOnly || orphaned.value))
const canAssign = computed(() => orphaned.value && editingSolution.value && canWrite.value && !doc.value?.readOnlyReason?.includes('solution-completed'))
const subjectReason = computed(() =>
  solutionMode.value && listing.value?.readOnlyReason && !editingSolution.value ? t(`documentation.readOnly.${listing.value.readOnlyReason}`) : undefined,
)

useRefreshWhenShown(readAgain, { busy: () => stale.value || dirty.value || renamePending.value })
</script>

<template>
  <div class="flex flex-col gap-4 p-4" data-testid="entity-documentation">
    <p v-if="state === 'loading'" class="text-sm text-muted" data-testid="documentation-loading">{{ t('documentation.loading') }}</p>
    <UAlert v-else-if="state === 'failed'" color="error" variant="subtle" :description="t('documentation.failed')" data-testid="documentation-failed" />
    <UAlert v-else-if="state === 'gone'" color="neutral" variant="subtle" :description="t('documentation.gone')" data-testid="documentation-gone" />

    <template v-else>
      <header class="flex flex-wrap items-center gap-3">
        <h1 class="text-xl font-semibold" data-testid="documentation-title">
          {{ t('documentation.title', { entity: entityName, collection: doc?.collectionName ?? '' }) }}
        </h1>
        <UButton v-if="!byDocument" size="xs" color="neutral" variant="outline" icon="i-lucide-info" :label="t('documentation.showDetails')" data-testid="documentation-details" @click="showDocumentDetails" />
        <UBadge v-if="solutionMode" color="primary" variant="subtle" icon="i-lucide-git-branch" :label="t('documentation.solution.marker', { name: solutionName })" data-testid="documentation-solution" />
        <template v-if="doc">
          <UBadge color="neutral" variant="subtle" :label="t('documentation.progress', { written: doc.progress.written, total: doc.progress.total })" data-testid="documentation-progress" />
          <UBadge v-if="readOnlyReason" color="warning" variant="subtle" icon="i-lucide-lock" :label="readOnlyReason" data-testid="documentation-readonly" />
          <UBadge v-if="editingSolution && doc.changedChapters" color="primary" variant="subtle" :label="t('documentation.solution.changedChapters', { count: doc.changedChapters })" data-testid="documentation-changed" />
        </template>
        <PresenceParticipants v-if="people.length > 1" :people="people" :class="solutionMode ? '' : 'ms-auto'" />
        <div v-if="solutionMode" class="ms-auto flex flex-wrap gap-2">
          <UButton v-if="entityId !== undefined && (editingSolution || repositoryShown)" size="xs" color="neutral" variant="outline" icon="i-lucide-archive" :label="repositoryShown ? t('documentation.solution.showSolutionState') : t('documentation.solution.showRepository')" data-testid="documentation-show-repository" @click="repositoryShown = !repositoryShown" />
          <UButton v-if="canAssign" size="xs" color="neutral" variant="outline" icon="i-lucide-replace" :label="t('documentation.solution.assign')" data-testid="documentation-assign" @click="assigning = true" />
          <UButton v-if="canDiscard" size="xs" color="error" variant="outline" icon="i-lucide-undo-2" :label="t('documentation.solution.discard')" data-testid="documentation-discard" @click="discardDialog = true" />
        </div>
      </header>

      <UAlert v-if="solutionMode && editingSolution && doc?.warnings?.length" color="warning" variant="subtle" icon="i-lucide-triangle-alert" data-testid="documentation-warnings">
        <template #description>
          <p v-for="warning in doc.warnings" :key="warning.solutionId">{{ t('documentation.solution.warning', { name: warning.name }) }}</p>
        </template>
      </UAlert>
      <UAlert v-if="orphaned" color="warning" variant="subtle" icon="i-lucide-unlink" data-testid="documentation-orphaned">
        <template #title>{{ t('documentation.solution.orphaned') }}</template>
        <template #description>
          <p>{{ t('documentation.solution.orphanedBody', { name: doc?.subject?.name ?? '' }) }}</p>
        </template>
      </UAlert>
      <UAlert v-if="solutionMode && editingSolution && doc?.sourceChanges" color="info" variant="subtle" icon="i-lucide-git-pull-request-arrow" data-testid="documentation-source-changes">
        <template #title>{{ t('documentation.solution.sourceChanged', { name: doc.sourceChanges.solution.name }) }}</template>
        <template #description>
          <p data-testid="documentation-source-chapters">{{ doc.sourceChanges.chapters.join(', ') }}</p>
        </template>
      </UAlert>
      <UAlert v-if="!solutionMode && doc?.revisedIn?.length" color="info" variant="subtle" icon="i-lucide-git-branch" data-testid="documentation-revised">
        <template #description>
          <p v-for="revision in doc.revisedIn" :key="revision.solutionId">
            {{ t('documentation.solution.revised') }}
            <RouterLink class="font-medium underline" :to="revisionRoute(revision.solutionId)" data-testid="documentation-revised-link">{{ revision.name }}</RouterLink>
          </p>
        </template>
      </UAlert>
      <UAlert v-if="solutionMode && !editingSolution && state !== 'none' && doc" color="neutral" variant="subtle" icon="i-lucide-info" data-testid="documentation-repository-notice">
        <template #description>
          <p>{{ subjectReason ? t('documentation.solution.repositoryReadOnly', { reason: subjectReason }) : t('documentation.solution.repositoryNotice') }}</p>
        </template>
      </UAlert>

      <div v-if="state === 'none'" class="flex flex-col items-start gap-3" data-testid="documentation-none">
        <p class="font-medium">{{ t('documentation.notDocumented') }}</p>
        <p class="text-sm text-muted">{{ solutionMode ? t('documentation.solution.notDocumentedHint') : t('documentation.notDocumentedHint') }}</p>
        <UButton v-if="!solutionMode && canWrite" :loading="starting" :label="t('documentation.start')" data-testid="documentation-start" @click="start" />
        <UButton v-else-if="canStartInSolution" :loading="starting" :label="t('documentation.solution.edit')" data-testid="documentation-edit-in-solution" @click="openStart" />
        <p v-else-if="subjectReason" class="text-sm text-muted" data-testid="documentation-subject-reason">{{ subjectReason }}</p>
        <p v-if="startFailure" class="text-sm text-error" role="alert">{{ t('documentation.startFailed') }}</p>
      </div>

      <div v-else-if="doc" class="grid gap-4 @4xl:grid-cols-[18rem_1fr]">
        <aside class="flex flex-col gap-3" data-testid="documentation-tree">
          <div v-if="writable" class="flex flex-wrap gap-1">
            <UDropdownMenu :items="newChapterItems">
              <UButton size="xs" icon="i-lucide-plus" :disabled="chapterCountReached" :label="t('documentation.tree.newChapter')" data-testid="tree-new-chapter" />
            </UDropdownMenu>
            <UButton size="xs" color="neutral" variant="outline" icon="i-lucide-corner-down-right" :disabled="!canSubchapter || chapterCountReached" :title="selected && !canSubchapter ? t('documentation.tree.maxDepth') : undefined" :label="t('documentation.tree.newSubchapter')" data-testid="tree-new-subchapter" @click="openNew('sub')" />
            <UButton size="xs" color="neutral" variant="outline" icon="i-lucide-pencil" :disabled="!selected" :label="t('documentation.tree.rename')" data-testid="tree-rename" @click="rename" />
            <UButton size="xs" color="error" variant="outline" icon="i-lucide-trash-2" :disabled="!selected" :label="t('documentation.tree.delete')" data-testid="tree-delete" @click="deleting = true" />
          </div>
          <UButton v-if="canStartInSolution && doc" size="xs" icon="i-lucide-pencil" :label="t('documentation.solution.edit')" data-testid="documentation-edit-in-solution" @click="openStart" />
          <p v-if="!writable && canWrite === false" class="text-sm text-muted" data-testid="documentation-reader">{{ t('documentation.readerNote') }}</p>
          <ChapterTree :chapters="doc.chapters" :selected-id="selectedId" :writable="writable" :markers="markers" @select="select" @move="move" />
          <p v-if="writable" class="text-xs text-muted">{{ t('documentation.tree.moveHint') }}</p>
          <p v-if="doc.chapters.length === 0" class="text-sm text-muted" data-testid="documentation-empty">{{ t('documentation.noChapters') }}</p>
        </aside>

        <div class="flex min-w-0 flex-col gap-3" data-testid="documentation-chapter">
          <UAlert v-if="message" color="error" variant="subtle" :description="message" data-testid="documentation-message" />
          <p v-if="!chapter" class="text-sm text-muted">{{ t('documentation.selectChapter') }}</p>
          <template v-else>
            <template v-if="writable">
              <div class="grid gap-3 @3xl:grid-cols-[1fr_16rem]">
                <UFormField :label="t('documentation.chapter.title')" :error="titleError">
                  <UInput ref="titleField" v-model="draft.title" :disabled="ended" class="w-full" :maxlength="DOCUMENTATION_LIMITS.title" data-testid="chapter-title" />
                </UFormField>
                <UFormField :label="t('documentation.chapter.alias')" :hint="t('documentation.dialog.aliasHint')" :error="aliasError ?? (aliasInvalid ? t('documentation.dialog.aliasInvalid') : undefined)">
                  <UInput v-model="draft.alias" :disabled="ended" class="w-full" :maxlength="DOCUMENTATION_LIMITS.alias" data-testid="chapter-alias" />
                </UFormField>
              </div>
            </template>
            <h2 v-else class="text-lg font-semibold" data-testid="chapter-heading">{{ chapter.title }}</h2>

            <p v-if="chapter.prompt" class="rounded-md bg-elevated px-3 py-2 text-sm text-toned" data-testid="guiding-question">
              <span class="font-medium">{{ t('documentation.chapter.guiding') }}:</span> {{ chapter.prompt }}
            </p>

            <UAlert v-if="notice" color="warning" variant="subtle" :description="t(`documentation.collab.closed.${notice.key}`, { person: notice.person ? t('documentation.collab.closed.deletedBy', { person: notice.person }) : '', limit: notice.limit ?? 0 })" data-testid="collab-notice">
              <template #actions>
                <UButton size="xs" color="neutral" variant="outline" :label="t('documentation.collab.closed.copy')" data-testid="collab-copy" @click="copyText" />
              </template>
            </UAlert>
            <p v-if="unavailable" class="text-sm text-muted" data-testid="collab-unavailable">{{ t('documentation.collab.status.unavailable') }}</p>
            <ChapterEditor v-if="writable && mode === 'save'" :key="editorKey" v-model="draft.content" :editable="true" :chapters="referenceTargets" :mention-search="mentionSearch" :mentions="mentionNames.resolve" :mention-revision="mentionNames.revision.value" :mention-context="mentionContext" :fetch-fn="fetchFn" @navigate="select" />
            <ChapterEditor v-else-if="chapterSession" :key="chapter.id" ref="editorRef" :session="chapterSession" :awareness="presence?.awareness" :revision="tick" :pointers="pointers" :editable="true" :chapters="referenceTargets" :mention-search="mentionSearch" :mentions="mentionNames.resolve" :mention-revision="mentionNames.revision.value" :mention-context="mentionContext" :fetch-fn="fetchFn" @navigate="select" @pointer="sendPointer" @content-error="contentFailed" />
            <PointerSurface v-else-if="!writable || claiming" :pointers="pointers" @pointer="sendPointer"><MarkdownView :source="chapter.content" :chapters="referenceTargets" :mentions="mentionNames.resolve" :mention-context="mentionContext" :fetch-fn="fetchFn" @navigate="select" /></PointerSurface>

            <div class="flex flex-wrap items-center gap-2">
              <template v-if="sessionActive">
                <UBadge v-if="statusLabel" :color="statusColour" variant="subtle" :label="statusLabel" role="status" data-testid="chapter-status" />
                <span class="ms-auto text-xs text-muted" :class="characters > MAX_CONTENT_CHARACTERS ? 'text-error' : ''">{{ t('documentation.chapter.count', { count: characters }) }}</span>
              </template>
              <template v-else-if="writable">
                <UButton :loading="saving" :disabled="!dirty || titleInvalid || aliasInvalid" :label="saving ? t('documentation.chapter.saving') : t('documentation.chapter.save')" data-testid="chapter-save" @click="save" />
                <UBadge v-if="dirty" color="warning" variant="subtle" :label="t('documentation.chapter.unsaved')" data-testid="chapter-unsaved" />
                <span v-else-if="savedAt" class="text-sm text-muted" data-testid="chapter-saved">{{ t('documentation.chapter.saved') }}</span>
                <span class="ms-auto text-xs text-muted">{{ t('documentation.chapter.count', { count: draft.content.length }) }}</span>
              </template>
              <UButton :class="writable ? '' : 'ms-auto'" size="sm" color="neutral" variant="outline" icon="i-lucide-history" :label="t('documentation.chapter.versions')" data-testid="chapter-versions" @click="versionsOpen = true" />
            </div>
          </template>
        </div>
      </div>
    </template>

    <VersionsPanel
      v-if="chapter && adapter"
      v-model:open="versionsOpen"
      :adapter="adapter"
      :chapter-id="chapter.id"
      :chapter-title="chapter.title"
      :chapter-version="chapter.version"
      :writable="writable"
      :chapters="referenceTargets"
      :mentions="mentionNames.resolve"
      :mention-context="mentionContext"
      :request-mentions="mentionNames.request"
      :fetch-fn="fetchFn"
      @navigate="select"
      @restored="restored"
      @stale="stale = true"
    />

    <UModal v-model:open="dialogOpen" :title="dialog?.kind === 'sub' ? t('documentation.dialog.newSubchapter', { parent: selected?.title ?? '' }) : t('documentation.dialog.newChapter')" :description="t('documentation.dialog.title')">
      <template #body>
        <form class="flex flex-col gap-3" data-testid="new-chapter-form" @submit.prevent="submitNew">
          <UFormField :label="t('documentation.dialog.title')" :error="newChapter.title !== '' && newInvalid && newChapter.title.trim() === '' ? t('documentation.dialog.titleRequired') : undefined">
            <UInput v-model="newChapter.title" class="w-full" autofocus :maxlength="DOCUMENTATION_LIMITS.title" data-testid="new-chapter-title" />
          </UFormField>
          <UFormField :label="t('documentation.dialog.alias')" :hint="t('documentation.dialog.aliasHint')" :error="newError">
            <UInput v-model="newChapter.alias" class="w-full" :maxlength="DOCUMENTATION_LIMITS.alias" data-testid="new-chapter-alias" />
          </UFormField>
          <div class="flex justify-end gap-2">
            <UButton color="neutral" variant="ghost" :label="t('common.cancel')" @click="dialog = undefined" />
            <UButton type="submit" :disabled="newInvalid" :label="t('documentation.dialog.create')" data-testid="new-chapter-submit" />
          </div>
        </form>
      </template>
    </UModal>

    <UModal v-model:open="startDialog" :title="t('documentation.solution.startTitle')" :description="t('documentation.solution.startBody', { solution: solutionName })">
      <template #body>
        <div class="flex flex-col gap-3" data-testid="start-solution-dialog">
          <p v-if="sources.length === 0">{{ t('documentation.solution.startBody', { solution: solutionName }) }}</p>
          <p v-else-if="sources.length === 1" data-testid="start-solution-source">
            {{ t('documentation.solution.startFrom', { solution: solutionName, source: sources[0].solution.name }) }}
          </p>
          <fieldset v-else class="flex flex-col gap-2" data-testid="start-solution-sources">
            <legend class="mb-1 text-sm font-medium">{{ t('documentation.solution.chooseSource') }}</legend>
            <label v-for="source in sources" :key="source.documentId" class="flex cursor-pointer items-start gap-2 rounded-md border border-default p-2 text-sm" :data-testid="`start-source-${source.documentId}`">
              <input v-model="chosenSource" type="radio" name="source" class="mt-1" :value="source.documentId" />
              <span class="flex flex-col">
                <span class="font-medium">{{ source.solution.name }}</span>
                <span class="text-xs text-muted">{{ t('documentation.solution.sourceDetail', { when: new Date(source.lastChangedAt).toLocaleString(currentLanguage()), changed: source.changedChapters }, source.changedChapters) }}</span>
              </span>
            </label>
          </fieldset>
          <p v-if="startFailure" class="text-sm text-error" role="alert" data-testid="start-solution-failure">{{ t('documentation.startFailed') }}</p>
          <div class="flex justify-end gap-2">
            <UButton color="neutral" variant="ghost" :label="t('common.cancel')" @click="startDialog = false" />
            <UButton :loading="starting" :disabled="!startReady" :label="sources.length === 1 ? t('documentation.solution.startFromConfirm', { source: sources[0].solution.name }) : t('documentation.solution.startConfirm')" data-testid="start-solution-confirm" @click="startInSolution" />
          </div>
        </div>
      </template>
    </UModal>

    <AssignSubjectDialog
      v-if="assigning && solutionId && doc && solutionDocumentId"
      v-model:open="assigning"
      :solution-id="solutionId"
      :document-id="solutionDocumentId"
      :collection-id="collection"
      :version="doc.version"
      :fetch-fn="fetchFn"
      @assigned="assigned"
    />

    <UModal v-model:open="discardDialog" :title="t('documentation.solution.discardTitle')" :description="t('documentation.solution.discardBody')">
      <template #body>
        <div class="flex flex-col gap-3" data-testid="discard-solution-dialog">
          <p>{{ t('documentation.solution.discardBody') }}</p>
          <div class="flex justify-end gap-2">
            <UButton color="neutral" variant="ghost" :label="t('common.cancel')" @click="discardDialog = false" />
            <UButton color="error" :label="t('documentation.solution.discardConfirm')" data-testid="discard-solution-confirm" @click="discard" />
          </div>
        </div>
      </template>
    </UModal>

    <UModal v-model:open="deleting" :title="t('documentation.delete.title')" :description="t('documentation.delete.body', { title: selected?.title ?? '' })">
      <template #body>
        <div class="flex flex-col gap-3" data-testid="delete-chapter-dialog">
          <p>{{ t('documentation.delete.body', { title: selected?.title ?? '' }) }}</p>
          <p v-if="(selected?.descendants ?? 0) > 0" class="font-medium text-error" data-testid="delete-subchapters">{{ t('documentation.delete.subchapters', { count: selected?.descendants ?? 0 }) }}</p>
          <div class="flex justify-end gap-2">
            <UButton color="neutral" variant="ghost" :label="t('common.cancel')" @click="deleting = false" />
            <UButton color="error" :label="t('documentation.delete.confirm')" data-testid="delete-chapter-confirm" @click="confirmDelete" />
          </div>
        </div>
      </template>
    </UModal>

    <UModal :open="leaving !== undefined" :dismissible="false" :title="t('documentation.leave.title')" :description="t('documentation.leave.body')" @update:open="(value: boolean) => !value && answerLeave(false)">
      <template #body>
        <div class="flex justify-end gap-2" data-testid="leave-dialog">
          <UButton color="neutral" variant="ghost" :label="t('documentation.leave.stay')" data-testid="leave-stay" @click="answerLeave(false)" />
          <UButton color="error" :label="t('documentation.leave.discard')" data-testid="leave-discard" @click="answerLeave(true)" />
        </div>
      </template>
    </UModal>

    <UModal v-model:open="stale" :dismissible="false" :title="t('documentation.stale.title')" :description="t('documentation.stale.body')">
      <template #body>
        <div class="flex flex-col gap-3" data-testid="stale-dialog">
          <p>{{ t('documentation.stale.body') }}</p>
          <div class="flex justify-end">
            <UButton :label="t('documentation.stale.reload')" data-testid="stale-reload" @click="reload" />
          </div>
        </div>
      </template>
    </UModal>
  </div>
</template>
