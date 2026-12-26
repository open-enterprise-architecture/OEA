<script setup lang="ts">
import type { Editor } from '@tiptap/core'
import type { Node as ProseMirrorNode } from '@tiptap/pm/model'
import { absolutePositionToRelativePosition, relativePositionToAbsolutePosition, ySyncPluginKey } from '@tiptap/y-tiptap'
import { useToast } from '@nuxt/ui/composables/useToast'
import Collaboration from '@tiptap/extension-collaboration'
import type { Awareness } from 'y-protocols/awareness'
import * as Y from 'yjs'
import { computed, nextTick, onBeforeUnmount, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import type { Diagram } from '../../diagram/api/diagrams'
import { DOCUMENTATION_LIMITS } from '../api/entityDocumentation'
import { checkSpelling, SPELL_CHECK_LANGUAGES, type SpellCheckingPreferences, type SpellCheckLanguage } from '../api/spellChecking'
import { isAllowedLink, markdownOptions, starterKitOptions, tableExtensions } from '../state/editor'
import { renderDocument, replaceBlockSource } from '../../../shared/state/markdown'
import type { ChapterReferenceTarget } from '../../../shared/state/chapterReference'
import { chapterReferenceExtensions, type ChapterSuggestionState } from '../state/chapterReference'
import { entityMentionExtensions, type MentionSuggestionState } from '../state/entityMention'
import { spellCheckExtension, type SpellSuggestionState } from '../state/spellCheck'
import { automaticSpellLanguage, changeSpellPreferences, spellCheckLanguage, spellPreferences } from '../state/spellPreferences'
import type { MentionResolver, MentionSearch } from '../../../shared/state/entityMention'
import type { SolutionContext } from '../../../shared/state/entityDetails'
import { capabilities, ensureCapabilities } from '../state/rendering/capabilities'
import { session } from '../../../shared/state/session'
import { usePageInView } from '../../../shared/workspace/inView'
import { adoptCaret } from '../collab/caret'
import { FRAGMENT } from '../collab/codec'
import { presenceCursors } from '../collab/cursors'
import { lengthLimit } from '../collab/lengthLimit'
import { encodePosition } from '../collab/presence'
import type { PointerView } from '../collab/pointers'
import type { ChapterSession } from '../collab/session'
import '../collab/presence.css'
import PointerSurface from './PointerSurface.vue'
import DrawioEditorModal from './DrawioEditorModal.vue'
import InsertDiagramDialog from './InsertDiagramDialog.vue'
import MarkdownView from './MarkdownView.vue'
import SpellSuggestionPanel from './SpellSuggestionPanel.vue'
import { useIds } from '../../../shared/workspace/ids'

const ids = useIds(['code-language'])
// The chapter editor of SCR-069 (design D7 of us-071-entity-documentation; REQ-068): the editor of Nuxt UI (TipTap) over
// the Markdown of the chapter, with headings H1 to H4, lists, tables, links, bold, italic, inline code and code blocks with
// a language. "Preview" shows the chapter as the read view does, with the rendered Mermaid and OEA diagram blocks.
// "Insert diagram" searches the diagrams and inserts an `oea-diagram` block. With a Draw.io editor configured,
// "Insert Draw.io diagram" inserts an empty `drawio` block and opens the editor; a block of the preview is edited in place
// (design D6 of us-078-plantuml-drawio). XML that would push the content over the limit is refused. Typing `{{` offers the
// chapters of the document (`chapters`) and inserts a reference to the chosen one (design D2 of us-131-chapter-cross-references).
// Typing `[[` searches the entities (`mentionSearch`) and inserts a mention of the chosen one; `mentions` gives the names the
// mentions show (design D2 of us-073-entity-mentions).
// The browser checks the spelling of the root (`spellcheck`, `lang`); with a LanguageTool server configured, the plugin of
// `state/spellCheck.ts` underlines what the server finds, and a click or `Mod-.` opens the suggestions (design D6 to D8 of
// us-082-spell-checking). The toolbar switches the check, the style hints and the language, saved per person.
const props = withDefaults(
  defineProps<{
    editable: boolean
    fetchFn?: typeof fetch
    chapters?: ChapterReferenceTarget[]
    mentionSearch?: MentionSearch
    mentions?: MentionResolver
    /** grows when the names behind `mentions` changed */
    mentionRevision?: number
    /** the solution whose state the names and the details are in */
    mentionContext?: SolutionContext
    /** the shared text of the chapter (design D3 of us-178-document-co-editing): without it the editor holds `v-model` */
    session?: ChapterSession
    /** the cursors of the other writers */
    awareness?: Awareness
    /** the pointers of the others over this chapter */
    pointers?: PointerView[]
    revision?: number
  }>(),
  { chapters: () => [] },
)
const content = defineModel<string>({ default: '' })
const emit = defineEmits<{ navigate: [chapterId: string]; pointer: [block: number, x: number, y: number]; contentError: [] }>()
const { t } = useI18n()

const editorRef = ref<{ editor?: Editor }>()
const shared = computed(() => props.session !== undefined)
const revision = ref(0)
const preview = ref(false)
const linkOpen = ref(false)
const linkUrl = ref('')
const diagramOpen = ref(false)
const drawioOpen = ref(false)
const drawioOrdinal = ref(0)
const editorKey = ref(0)

void ensureCapabilities(props.fetchFn)
const canInsertDrawio = computed(
  () => props.editable && capabilities.drawioEditorUrl !== null && (session.me?.permissions ?? []).some((entry) => entry.permission === 'entity:write'),
)

// the lists lie in the body: they close with the page, which hides them no longer (US-173, design D7)
const inView = usePageInView()
const suggestion = ref<ChapterSuggestionState>()
const reference = chapterReferenceExtensions(
  { targets: () => props.chapters, deleted: () => t('documentation.reference.deleted') },
  (state) => (suggestion.value = state),
)
const mentionSuggestion = ref<MentionSuggestionState>()
watch(inView, (shown) => {
  if (shown) return
  suggestion.value = undefined
  mentionSuggestion.value = undefined
  spellSuggestion.value?.close()
})
const mention = entityMentionExtensions(
  {
    search: props.mentionSearch ? (query, signal) => props.mentionSearch!(query, signal) : undefined,
    resolve: (key) => props.mentions?.(key) ?? { status: 'pending' },
    deleted: () => t('documentation.mention.deleted'),
  },
  (state) => (mentionSuggestion.value = state),
)

const toast = useToast()
const spellSuggestion = ref<SpellSuggestionState>()
const spellFailed = ref(false)
const spellPopover = ref<InstanceType<typeof SpellSuggestionPanel>>()
const spell = spellCheckExtension({
  active: () => props.editable && !preview.value && capabilities.spellChecking && spellPreferences().enabled,
  browser: () => spellPreferences().enabled,
  language: () => spellCheckLanguage(),
  styleHints: () => spellPreferences().styleHints,
  check: async (text, language, signal) => {
    try {
      const outcome = await checkSpelling(text, language as SpellCheckLanguage, props.fetchFn, signal)
      return outcome.ok ? { ok: true, matches: outcome.value.matches } : { ok: false }
    } catch {
      return { ok: false }
    }
  },
  onFailure: (failed) => (spellFailed.value = failed),
  onSuggest: (state) => (spellSuggestion.value = state),
})
const extensions = [...tableExtensions(), ...reference.extensions, ...mention.extensions, spell.extension]
// the shared text (D3): the editor is bound to the Yjs document of the session; its own undo history is off and the one of
// the binding undoes the own changes only. The editor is created again for a new document (another epoch).
// the page raises `revision` whenever the session changed (a new document after another epoch, the state of the text)
const generation = computed(() => {
  void props.revision
  return props.session?.generation ?? 0
})
const sharedExtensions = computed(() => {
  // the document of the session is a plain field: `generation` says that it was replaced, and the editor binds to the new one
  void generation.value
  return props.session
    ? [
        ...extensions,
        Collaboration.configure({ document: props.session.doc, field: FRAGMENT }),
        ...(props.awareness ? [presenceCursors(props.awareness)] : []),
        lengthLimit(() => props.session?.tooLong === true),
      ]
    : extensions
})
const editorStarterKit = computed(() => (shared.value ? { ...starterKitOptions, undoRedo: false as const } : starterKitOptions))
const editableNow = computed(() => {
  void props.revision
  return props.editable && (props.session ? props.session.editable : true)
})
// the editor does not follow `editable` after it was created; a closed chapter or a withdrawn right makes it read-only at once
// While the session joins, the editor is read-only and then created again for the new document, and both take the focus: a
// person who was in the text goes on where the cursor was, unless another field was chosen meanwhile.
/** the shared text ended for this person: it stays for copying, without tools */
const ended = computed(() => {
  void props.revision
  return props.session !== undefined && (props.session.closedReason !== null || !props.session.writable)
})
let caret: { from: number; to: number } | undefined
const takeShownCaret = () => {
  const current = editorRef.value?.editor
  if (current && !current.isDestroyed) adoptCaret(current.view)
}
watch(
  () => props.session,
  (next, previous) => {
    if (previous?.beforeRemote === takeShownCaret) previous.beforeRemote = undefined
    if (next) next.beforeRemote = takeShownCaret
  },
  { immediate: true },
)
onBeforeUnmount(() => {
  if (props.session?.beforeRemote === takeShownCaret) props.session.beforeRemote = undefined
})
const holdCaret = () => {
  const current = editorRef.value?.editor
  if (shared.value && current?.isFocused) caret = { from: current.state.selection.from, to: current.state.selection.to }
}
async function restoreCaret(current: Editor) {
  const { from, to } = caret!
  caret = undefined
  // a new editor is put into the page a moment after it exists; only then it takes the focus
  for (let tick = 0; tick < 5 && !current.isDestroyed && !current.view.dom.isConnected; tick++) await nextTick()
  if (current.isDestroyed || (document.activeElement && document.activeElement !== document.body)) return
  const size = current.state.doc.content.size
  current.commands.setTextSelection({ from: Math.min(from, size), to: Math.min(to, size) })
  // at once, not in the next frame as the command `focus` does: keys typed meanwhile would be lost
  current.view.focus()
}
watch(generation, holdCaret, { flush: 'pre' })
watch(
  () => [editableNow.value, editorRef.value?.editor] as const,
  ([value, current]) => {
    if (!current) return
    if (!value) holdCaret()
    if (current.isEditable !== value) current.setEditable(value)
    if (value && caret) void restoreCaret(current)
  },
  { flush: 'post' },
)
/** The Markdown the chapter holds now, for the preview and for the limit of a block. */
const previewSource = computed(() => {
  void revision.value
  void props.revision
  return preview.value ? currentText() : ''
})
function currentText(): string {
  return props.session ? (editor()?.getMarkdown() ?? props.session.text()) : content.value
}
const markdown = markdownOptions()
// a renamed or deleted chapter changes what the nodes show, not the text
watch(() => props.chapters, () => reference.handle.refresh(), { deep: true })
watch(() => props.mentionRevision, () => mention.handle.refresh())
// the switch and the language change the attributes of the root and the underlines; the capability arrives with the document
watch([() => spellPreferences().enabled, () => spellCheckLanguage(), () => spellPreferences().styleHints], () => {
  spell.handle.refresh()
  spell.handle.recheck()
})
watch([() => capabilities.spellChecking, () => props.editable], () => spell.handle.recheck())
watch(spellSuggestion, async (state) => {
  if (!state) return
  await nextTick()
  spellPopover.value?.focusFirst()
})

const spellPreferencesNow = computed(() => spellPreferences())
const spellLanguageLabel = (language: SpellCheckLanguage) => t(`documentation.spell.languages.${language}`)
const spellMenu = computed(() => [
  [
    { label: t('documentation.spell.language'), type: 'label' as const },
    {
      label: t('documentation.spell.automatic', { language: spellLanguageLabel(automaticSpellLanguage()) }),
      type: 'checkbox' as const,
      checked: spellPreferencesNow.value.language === null,
      onSelect: (event: Event) => {
        event.preventDefault()
        void changeSpell({ language: null })
      },
    },
    ...SPELL_CHECK_LANGUAGES.map((language) => ({
      label: spellLanguageLabel(language),
      type: 'checkbox' as const,
      checked: spellPreferencesNow.value.language === language,
      onSelect: (event: Event) => {
        event.preventDefault()
        void changeSpell({ language })
      },
    })),
  ],
  [
    {
      label: t('documentation.spell.styleHints'),
      type: 'checkbox' as const,
      checked: spellPreferencesNow.value.styleHints,
      onSelect: (event: Event) => {
        event.preventDefault()
        void changeSpell({ styleHints: !spellPreferencesNow.value.styleHints })
      },
    },
  ],
])

/** Applies a change of the spell checking preferences at once; a failed save keeps it for the session and says so. */
async function changeSpell(change: Partial<SpellCheckingPreferences>) {
  if (!(await changeSpellPreferences(change, props.fetchFn))) {
    toast.add({ title: t('documentation.spell.saveFailed'), color: 'error' })
  }
}

function closeSpell() {
  spellSuggestion.value?.close()
  editor()?.commands.focus()
}

function applySpell(suggestion: string) {
  spellSuggestion.value?.apply(suggestion)
}

function editor(): Editor | undefined {
  return editorRef.value?.editor
}

// the toolbar follows the selection
const active = computed(() => {
  void revision.value
  const current = editor()
  const state = (name: string, attributes?: Record<string, unknown>) => current?.isActive(name, attributes) === true
  return {
    bold: state('bold'),
    italic: state('italic'),
    code: state('code'),
    codeBlock: state('codeBlock'),
    link: state('link'),
    bulletList: state('bulletList'),
    orderedList: state('orderedList'),
    table: state('table'),
    headings: [1, 2, 3, 4].map((level) => state('heading', { level })),
    language: (current?.getAttributes('codeBlock').language as string | undefined) ?? '',
  }
})

function run(command: (chain: ReturnType<Editor['chain']>) => ReturnType<Editor['chain']>) {
  const current = editor()
  if (current) command(current.chain().focus()).run()
}

const headings = [1, 2, 3, 4] as const

function setLanguage(language: string) {
  run((chain) => chain.updateAttributes('codeBlock', { language: language.trim() || null }))
}

function insertMermaid() {
  run((chain) =>
    chain.insertContent({ type: 'codeBlock', attrs: { language: 'mermaid' }, content: [{ type: 'text', text: 'graph LR\n  A[Start] --> B[End]' }] }),
  )
}

function openLink() {
  linkUrl.value = (editor()?.getAttributes('link').href as string | undefined) ?? ''
  linkOpen.value = true
}

const linkInvalid = computed(() => linkUrl.value.trim() !== '' && !isAllowedLink(linkUrl.value))

function applyLink() {
  const url = linkUrl.value.trim()
  if (url === '') {
    run((chain) => chain.unsetLink())
  } else if (isAllowedLink(url)) {
    run((chain) => chain.setLink({ href: url }))
  } else {
    return
  }
  linkOpen.value = false
}

function insertDiagram(diagram: Diagram) {
  run((chain) => chain.insertContent({ type: 'codeBlock', attrs: { language: 'oea-diagram' }, content: [{ type: 'text', text: diagram.id }] }))
}

/** The content after replacing a block, or `undefined` when it would be refused (the fence or the content limit). */
function replaced(markdownText: string, index: number, xml: string): string | undefined {
  const block = renderDocument(markdownText).blocks[index]
  const next = block ? replaceBlockSource(markdownText, block, xml) : undefined
  return next !== undefined && next.length <= DOCUMENTATION_LIMITS.content ? next : undefined
}

/** A block of the preview: whether the chapter would hold the XML. */
function accepts(index: number, xml: string): boolean {
  return replaced(currentText(), index, xml) !== undefined
}

interface CodeBlock {
  pos: number
  node: ProseMirrorNode
}

/** The code blocks of a language in the editor, in order. */
function codeBlocks(language: string): CodeBlock[] {
  const found: CodeBlock[] = []
  editor()?.state.doc.descendants((node, pos) => {
    if (node.type.name === 'codeBlock' && node.attrs.language === language) found.push({ pos, node })
  })
  return found
}

/** Replaces the text of a code block with a transaction of its own, so that the rest of the shared text is not touched. */
function writeBlock(block: CodeBlock, xml: string): void {
  editor()
    ?.chain()
    .command(({ tr, state }) => {
      const from = block.pos + 1
      const to = block.pos + block.node.nodeSize - 1
      if (xml === '') tr.delete(from, to)
      else tr.replaceWith(from, to, state.schema.text(xml))
      return true
    })
    .run()
}

/** A block of the preview was edited in Draw.io. */
function replaceBlock(index: number, xml: string) {
  const text = currentText()
  const next = replaced(text, index, xml)
  if (next === undefined) return
  if (!props.session) {
    content.value = next
    return
  }
  if (inserted.value) {
    saveInserted(xml)
    return
  }
  // the n-th block of its kind of the preview is the n-th code block of that language in the editor
  const blocks = renderDocument(text).blocks
  const kind = blocks[index]?.kind
  const ordinal = blocks.slice(0, index).filter((block) => block.kind === kind).length
  const target = kind === undefined ? undefined : codeBlocks(kind)[ordinal]
  if (target) writeBlock(target, xml)
}

/** The Draw.io window opened for a block of the preview: the block is held, others may write above it meanwhile. */
function holdBlock(index: number) {
  if (!props.session) return
  const blocks = renderDocument(currentText()).blocks
  if (blocks[index]?.kind !== 'drawio') return
  const ordinal = blocks.slice(0, index).filter((block) => block.kind === 'drawio').length
  const block = codeBlocks('drawio')[ordinal]
  inserted.value = block ? { relative: heldPosition(block), ordinal, xml: block.node.textContent } : undefined
}

/** The block the Draw.io window was opened for, held by a position of the shared text and the XML it had when the window opened. */
const inserted = ref<{ relative: Y.RelativePosition | null; ordinal: number; xml: string }>()
const drawioChanged = ref<{ xml: string }>()

/** "Insert Draw.io diagram": an empty block at the cursor, and the editor for it. */
function insertDrawio() {
  const current = editor()
  if (!current) return
  const from = current.state.selection.from
  let ordinal = 0
  current.state.doc.descendants((node, position) => {
    if (node.type.name === 'codeBlock' && node.attrs.language === 'drawio' && position < from) ordinal++
  })
  drawioOrdinal.value = ordinal
  run((chain) => chain.insertContent({ type: 'codeBlock', attrs: { language: 'drawio' } }))
  inserted.value = { relative: heldPosition(codeBlocks('drawio')[ordinal]), ordinal, xml: '' }
  drawioOpen.value = true
}

/** The relative position (in the shared text) inside a block, so that it is found again after others typed. */
function heldPosition(block: CodeBlock | undefined): Y.RelativePosition | null {
  const current = editor()
  if (!block || !current || !props.session) return null
  const sync = ySyncPluginKey.getState(current.state) as { type: Y.XmlFragment; binding: { mapping: Map<Y.AbstractType<unknown>, unknown> } } | undefined
  return sync ? absolutePositionToRelativePosition(block.pos + 1, sync.type, sync.binding.mapping as never) : null
}

/** The block held by `relative` now, if it is still a Draw.io block. */
function heldBlock(): CodeBlock | undefined {
  const current = editor()
  const hold = inserted.value
  if (!current || !hold) return undefined
  if (!hold.relative || !props.session) return codeBlocks('drawio')[hold.ordinal]
  const sync = ySyncPluginKey.getState(current.state) as { type: Y.XmlFragment; binding: { mapping: Map<Y.AbstractType<unknown>, unknown> } } | undefined
  if (!sync) return undefined
  const position = relativePositionToAbsolutePosition(props.session.doc, sync.type, hold.relative, sync.binding.mapping as never)
  if (position === null) return undefined
  const $pos = current.state.doc.resolve(Math.min(position, current.state.doc.content.size))
  for (let depth = $pos.depth; depth > 0; depth--) {
    const node = $pos.node(depth)
    if (node.type.name === 'codeBlock' && node.attrs.language === 'drawio') return { pos: $pos.before(depth), node }
  }
  return undefined
}

function acceptInserted(xml: string): boolean {
  const block = heldBlock()
  const text = currentText()
  if (!props.session) return replaced(content.value, insertedIndex(), xml) !== undefined
  if (!block) return true
  // the limit of the content is checked on the Markdown of the result, as before
  return (text.length - block.node.textContent.length + xml.length) <= DOCUMENTATION_LIMITS.content
}

/** The index of the inserted block among the blocks of the content: the n-th `drawio` block. */
function insertedIndex(): number {
  let seen = -1
  return renderDocument(content.value).blocks.findIndex((block) => block.kind === 'drawio' && ++seen === drawioOrdinal.value)
}

function saveInserted(xml: string) {
  if (!props.session) {
    const next = replaced(content.value, insertedIndex(), xml)
    if (next !== undefined) {
      content.value = next
      editorKey.value++
    }
    return
  }
  const block = heldBlock()
  const hold = inserted.value
  // a block that another person changed or removed meanwhile is not overwritten: the person decides
  if (!block || (hold && block.node.textContent !== hold.xml)) {
    drawioChanged.value = { xml }
    return
  }
  writeBlock(block, xml)
  inserted.value = undefined
}

/** The decision after "the block changed meanwhile": replace what is there, or insert the own drawing below it. */
function resolveDrawio(replaceIt: boolean) {
  const xml = drawioChanged.value?.xml
  drawioChanged.value = undefined
  const block = heldBlock()
  inserted.value = undefined
  if (xml === undefined) return
  if (replaceIt && block) {
    writeBlock(block, xml)
    return
  }
  const current = editor()
  if (!current) return
  const at = block ? block.pos + block.node.nodeSize : current.state.doc.content.size
  current.chain().insertContentAt(at, { type: 'codeBlock', attrs: { language: 'drawio' }, content: xml ? [{ type: 'text', text: xml }] : undefined }).run()
}

/** The index of the top-level block of a position of the shared text; undefined when it does not resolve (design D8). */
function blockOf(position: Y.RelativePosition): number | undefined {
  const current = editor()
  if (!current || !props.session) return undefined
  const sync = ySyncPluginKey.getState(current.state) as { type: Y.XmlFragment; binding: { mapping: Map<Y.AbstractType<unknown>, unknown> } } | undefined
  if (!sync) return undefined
  const absolute = relativePositionToAbsolutePosition(props.session.doc, sync.type, position, sync.binding.mapping as never)
  if (absolute === null || absolute < 0 || absolute > current.state.doc.content.size) return undefined
  return current.state.doc.resolve(absolute).index(0)
}

/** The position of a top-level block in the shared text, so that a pointer over it moves with the text above. */
function positionOf(block: number): string | undefined {
  const current = editor()
  if (!current || !props.session || block < 0 || block >= current.state.doc.childCount) return undefined
  let pos = 0
  for (let index = 0; index < block; index++) pos += current.state.doc.child(index).nodeSize
  const sync = ySyncPluginKey.getState(current.state) as { type: Y.XmlFragment; binding: { mapping: Map<Y.AbstractType<unknown>, unknown> } } | undefined
  return sync ? encodePosition(absolutePositionToRelativePosition(pos + 1, sync.type, sync.binding.mapping as never)) : undefined
}

defineExpose({ editor, blockOf, positionOf, holdBlock, insertDrawio, saveInserted, replaceBlock })
</script>

<template>
  <div class="flex flex-col gap-2" data-testid="chapter-editor">
    <div v-if="editable && !ended" class="flex flex-wrap items-center gap-1" role="toolbar" :aria-label="t('documentation.editor.toolbar')" data-testid="editor-toolbar">
      <template v-if="!preview">
        <UButton v-for="(level, index) in headings" :key="level" size="xs" color="neutral" :variant="active.headings[index] ? 'solid' : 'ghost'" :label="`H${level}`" :title="t('documentation.editor.heading', { level })" :aria-pressed="active.headings[index]" :data-testid="`editor-h${level}`" @click="run((chain) => chain.toggleHeading({ level }))" />
        <UButton size="xs" color="neutral" :variant="active.bold ? 'solid' : 'ghost'" icon="i-lucide-bold" :aria-label="t('documentation.editor.bold')" :aria-pressed="active.bold" data-testid="editor-bold" @click="run((chain) => chain.toggleBold())" />
        <UButton size="xs" color="neutral" :variant="active.italic ? 'solid' : 'ghost'" icon="i-lucide-italic" :aria-label="t('documentation.editor.italic')" :aria-pressed="active.italic" data-testid="editor-italic" @click="run((chain) => chain.toggleItalic())" />
        <UButton size="xs" color="neutral" :variant="active.code ? 'solid' : 'ghost'" icon="i-lucide-code" :aria-label="t('documentation.editor.code')" :aria-pressed="active.code" data-testid="editor-code" @click="run((chain) => chain.toggleCode())" />
        <UButton size="xs" color="neutral" :variant="active.codeBlock ? 'solid' : 'ghost'" icon="i-lucide-square-code" :aria-label="t('documentation.editor.codeBlock')" :aria-pressed="active.codeBlock" data-testid="editor-code-block" @click="run((chain) => chain.toggleCodeBlock())" />
        <UButton size="xs" color="neutral" :variant="active.bulletList ? 'solid' : 'ghost'" icon="i-lucide-list" :aria-label="t('documentation.editor.bulletList')" :aria-pressed="active.bulletList" data-testid="editor-bullet-list" @click="run((chain) => chain.toggleBulletList())" />
        <UButton size="xs" color="neutral" :variant="active.orderedList ? 'solid' : 'ghost'" icon="i-lucide-list-ordered" :aria-label="t('documentation.editor.orderedList')" :aria-pressed="active.orderedList" data-testid="editor-ordered-list" @click="run((chain) => chain.toggleOrderedList())" />
        <UButton size="xs" color="neutral" :variant="active.table ? 'solid' : 'ghost'" icon="i-lucide-table" :aria-label="t('documentation.editor.table')" :aria-pressed="active.table" data-testid="editor-table" @click="run((chain) => chain.insertTable({ rows: 3, cols: 3, withHeaderRow: true }))" />
        <UButton size="xs" color="neutral" :variant="active.link ? 'solid' : 'ghost'" icon="i-lucide-link" :aria-label="t('documentation.editor.link')" :aria-pressed="active.link" data-testid="editor-link" @click="openLink()" />
        <UButton size="xs" color="neutral" variant="ghost" icon="i-lucide-workflow" :label="t('documentation.editor.mermaid')" data-testid="editor-mermaid" @click="insertMermaid()" />
        <UButton size="xs" color="neutral" variant="ghost" icon="i-lucide-image-plus" :label="t('documentation.editor.insertDiagram')" data-testid="editor-insert-diagram" @click="diagramOpen = true" />
        <UButton v-if="canInsertDrawio" size="xs" color="neutral" variant="ghost" icon="i-lucide-shapes" :label="t('documentation.editor.insertDrawio')" data-testid="editor-insert-drawio" @click="insertDrawio()" />
      </template>
      <template v-if="!preview">
        <UButton class="ms-auto" size="xs" color="neutral" :variant="spellPreferencesNow.enabled ? 'solid' : 'ghost'" icon="i-lucide-spell-check" :aria-label="t('documentation.spell.toggle')" :title="spellPreferencesNow.enabled ? t('documentation.spell.on') : t('documentation.spell.off')" :aria-pressed="spellPreferencesNow.enabled" data-testid="spell-toggle" @click="changeSpell({ enabled: !spellPreferencesNow.enabled })" />
        <UDropdownMenu :items="spellMenu" :modal="false" :content="{ align: 'end' }">
          <UButton size="xs" color="neutral" variant="ghost" icon="i-lucide-chevron-down" :aria-label="t('documentation.spell.menu')" data-testid="spell-menu" />
        </UDropdownMenu>
        <UIcon v-if="spellFailed" name="i-lucide-triangle-alert" class="size-4 text-warning" role="img" :aria-label="t('documentation.spell.unavailable')" :title="t('documentation.spell.unavailable')" data-testid="spell-unavailable" />
      </template>
      <UButton :class="preview ? 'ms-auto' : ''" size="xs" color="neutral" variant="outline" :icon="preview ? 'i-lucide-pencil' : 'i-lucide-eye'" :label="preview ? t('documentation.editor.edit') : t('documentation.editor.preview')" data-testid="editor-preview-toggle" @click="preview = !preview" />
    </div>

    <form v-if="editable && linkOpen && !preview" class="flex flex-wrap items-center gap-2" data-testid="editor-link-form" @submit.prevent="applyLink">
      <UInput v-model="linkUrl" class="min-w-64 flex-1" size="sm" :placeholder="t('documentation.editor.linkUrl')" :aria-label="t('documentation.editor.linkUrl')" :maxlength="2000" data-testid="editor-link-url" />
      <UButton type="submit" size="sm" :label="t('documentation.editor.linkApply')" :disabled="linkInvalid" data-testid="editor-link-apply" />
      <UButton size="sm" color="neutral" variant="ghost" :label="t('common.cancel')" @click="linkOpen = false" />
      <p v-if="linkInvalid" class="w-full text-sm text-error" role="alert" data-testid="editor-link-invalid">{{ t('documentation.editor.linkInvalid') }}</p>
    </form>

    <div v-if="editable && active.codeBlock && !preview" class="flex items-center gap-2 text-sm" data-testid="editor-language">
      <label :for="ids['code-language']" class="text-muted">{{ t('documentation.editor.language') }}</label>
      <UInput :id="ids['code-language']" :model-value="active.language" size="xs" :maxlength="30" :placeholder="t('documentation.editor.languageHint')" @update:model-value="setLanguage($event as string)" />
    </div>

    <PointerSurface :pointers="pointers" :send="!preview" :revision="revision" @pointer="(block, x, y) => emit('pointer', block, x, y)">
      <MarkdownView v-if="preview" class="rounded-md border border-default p-3" :source="previewSource" :fetch-fn="fetchFn" :editable="editable" :accept="accepts" :chapters="chapters" :mentions="mentions" :mention-context="mentionContext" @edit="holdBlock" @replace="replaceBlock" @navigate="emit('navigate', $event)" />
      <!-- in the shared text the editor stays mounted behind the preview, so that its cursor and the changes of others go on (D10) -->
      <UEditor
        v-if="!preview || shared"
        v-show="!preview"
        :key="`${editorKey}-${generation}`"
        ref="editorRef"
        :model-value="shared ? undefined : content"
        content-type="markdown"
        :editable="editableNow"
        :markdown="markdown"
        :starter-kit="editorStarterKit"
        :extensions="sharedExtensions"
        :image="false"
        :mention="false"
        :enable-content-check="shared"
        :on-content-error="() => emit('contentError')"
        :aria-label="t('documentation.editor.content')"
        :on-transaction="() => revision++"
        class="min-h-48 rounded-md border border-default p-3"
        data-testid="editor-content"
        @update:model-value="!shared && (content = $event as string)"
      />
    </PointerSurface>
    <!-- placed at window coordinates, so they go to the body: the work area is a container and holds `position: fixed` (design D1 of us-170-main-window) -->
    <Teleport to="body">
      <ul
        v-if="suggestion && !preview && inView"
        class="fixed z-50 max-h-64 w-80 overflow-y-auto rounded-md border border-default bg-default p-1 shadow-lg"
        role="listbox"
        :aria-label="t('documentation.reference.list')"
        :style="{ left: `${suggestion.rect?.left ?? 0}px`, top: `${(suggestion.rect?.bottom ?? 0) + 4}px` }"
        data-testid="chapter-suggestions"
        @mousedown.prevent
      >
        <li
          v-for="(item, index) in suggestion.items"
          :key="item.referenceId"
          role="option"
          :aria-selected="index === suggestion.selected"
          class="cursor-pointer rounded px-2 py-1 text-sm"
          :class="index === suggestion.selected ? 'bg-elevated font-medium' : ''"
          data-testid="chapter-suggestion"
          @mousedown.prevent="suggestion.choose(item)"
        >
          {{ item.title }}<span v-if="item.alias" class="ms-2 text-xs text-muted">{{ item.alias }}</span>
        </li>
      </ul>
      <ul
        v-if="mentionSuggestion && !preview && inView"
        class="fixed z-50 max-h-64 w-96 overflow-y-auto rounded-md border border-default bg-default p-1 shadow-lg"
        role="listbox"
        :aria-label="t('documentation.mention.list')"
        :style="{ left: `${mentionSuggestion.rect?.left ?? 0}px`, top: `${(mentionSuggestion.rect?.bottom ?? 0) + 4}px` }"
        data-testid="mention-suggestions"
        @mousedown.prevent
      >
        <li v-if="mentionSuggestion.failed" class="px-2 py-1 text-sm text-error" role="alert" data-testid="mention-search-failed">{{ t('documentation.mention.searchFailed') }}</li>
        <li
          v-for="(item, index) in mentionSuggestion.items"
          :key="item.entityId ?? item.deltaId ?? index"
          role="option"
          :aria-selected="index === mentionSuggestion.selected"
          class="flex cursor-pointer items-baseline gap-2 rounded px-2 py-1 text-sm"
          :class="index === mentionSuggestion.selected ? 'bg-elevated font-medium' : ''"
          data-testid="mention-suggestion"
          @mousedown.prevent="mentionSuggestion.choose(item)"
        >
          <span class="truncate">{{ item.name }}</span>
          <span class="shrink-0 text-xs text-toned">{{ item.metatype }}</span>
          <span class="ms-auto shrink-0 text-xs text-toned">{{ item.entityId !== null ? `#${item.entityId}` : t('documentation.mention.proposed') }}</span>
        </li>
      </ul>
      <SpellSuggestionPanel
        v-if="spellSuggestion && !preview"
        ref="spellPopover"
        class="fixed"
        :state="spellSuggestion"
        :style="{ left: `${spellSuggestion.rect?.left ?? 0}px`, top: `${(spellSuggestion.rect?.bottom ?? 0) + 4}px` }"
        @apply="applySpell"
        @close="closeSpell()"
      />
    </Teleport>
    <UModal :open="drawioChanged !== undefined" :title="t('documentation.collab.drawioChanged.title')" :description="t('documentation.collab.drawioChanged.body')" :dismissible="false">
      <template #footer>
        <div class="flex gap-2">
          <UButton color="neutral" variant="outline" :label="t('documentation.collab.drawioChanged.replace')" data-testid="drawio-replace" @click="resolveDrawio(true)" />
          <UButton :label="t('documentation.collab.drawioChanged.below')" data-testid="drawio-below" @click="resolveDrawio(false)" />
        </div>
      </template>
    </UModal>
    <InsertDiagramDialog v-model:open="diagramOpen" :fetch-fn="fetchFn" @pick="insertDiagram" />
    <DrawioEditorModal v-if="canInsertDrawio && capabilities.drawioEditorUrl" v-model:open="drawioOpen" :editor-url="capabilities.drawioEditorUrl" xml="" :accept="acceptInserted" :search="mentionSearch" @save="saveInserted" />
  </div>
</template>
