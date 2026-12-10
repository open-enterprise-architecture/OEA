<script setup lang="ts">
import type { Editor } from '@tiptap/core'
import { useToast } from '@nuxt/ui/composables/useToast'
import { computed, nextTick, ref, watch } from 'vue'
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
import DrawioEditorModal from './DrawioEditorModal.vue'
import InsertDiagramDialog from './InsertDiagramDialog.vue'
import MarkdownView from './MarkdownView.vue'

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
  }>(),
  { chapters: () => [] },
)
const content = defineModel<string>({ required: true })
const emit = defineEmits<{ navigate: [chapterId: string] }>()
const { t } = useI18n()

const editorRef = ref<{ editor?: Editor }>()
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

const suggestion = ref<ChapterSuggestionState>()
const reference = chapterReferenceExtensions(
  { targets: () => props.chapters, deleted: () => t('documentation.reference.deleted') },
  (state) => (suggestion.value = state),
)
const mentionSuggestion = ref<MentionSuggestionState>()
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
const spellPopover = ref<HTMLElement>()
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
  spellPopover.value?.querySelector('button')?.focus()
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
  return replaced(content.value, index, xml) !== undefined
}

/** A block of the preview was edited in Draw.io. */
function replaceBlock(index: number, xml: string) {
  const next = replaced(content.value, index, xml)
  if (next !== undefined) content.value = next
}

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
  drawioOpen.value = true
}

/** The index of the inserted block among the blocks of the content: the n-th `drawio` block. */
function insertedIndex(): number {
  let seen = -1
  return renderDocument(content.value).blocks.findIndex((block) => block.kind === 'drawio' && ++seen === drawioOrdinal.value)
}

function acceptInserted(xml: string): boolean {
  return replaced(content.value, insertedIndex(), xml) !== undefined
}

function saveInserted(xml: string) {
  const next = replaced(content.value, insertedIndex(), xml)
  if (next !== undefined) {
    content.value = next
    editorKey.value++
  }
}

defineExpose({ editor })
</script>

<template>
  <div class="flex flex-col gap-2" data-testid="chapter-editor">
    <div v-if="editable" class="flex flex-wrap items-center gap-1" role="toolbar" :aria-label="t('documentation.editor.toolbar')" data-testid="editor-toolbar">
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
      <label for="code-language" class="text-muted">{{ t('documentation.editor.language') }}</label>
      <UInput id="code-language" :model-value="active.language" size="xs" :maxlength="30" :placeholder="t('documentation.editor.languageHint')" @update:model-value="setLanguage($event as string)" />
    </div>

    <MarkdownView v-if="preview" class="rounded-md border border-default p-3" :source="content" :fetch-fn="fetchFn" :editable="editable" :accept="accepts" :chapters="chapters" :mentions="mentions" :mention-context="mentionContext" @replace="replaceBlock" @navigate="emit('navigate', $event)" />
    <UEditor
      v-else
      :key="editorKey"
      ref="editorRef"
      v-model="content"
      content-type="markdown"
      :editable="editable"
      :markdown="markdown"
      :starter-kit="starterKitOptions"
      :extensions="extensions"
      :image="false"
      :mention="false"
      :aria-label="t('documentation.editor.content')"
      :on-transaction="() => revision++"
      class="min-h-48 rounded-md border border-default p-3"
      data-testid="editor-content"
    />
    <ul
      v-if="suggestion && !preview"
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
      v-if="mentionSuggestion && !preview"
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
    <div
      v-if="spellSuggestion && !preview"
      ref="spellPopover"
      class="fixed z-50 flex w-72 flex-col gap-2 rounded-md border border-default bg-default p-3 shadow-lg"
      role="dialog"
      :aria-label="t('documentation.spell.popover')"
      :style="{ left: `${spellSuggestion.rect?.left ?? 0}px`, top: `${(spellSuggestion.rect?.bottom ?? 0) + 4}px` }"
      data-testid="spell-popover"
      @keydown.esc.prevent.stop="closeSpell()"
    >
      <p class="text-xs font-medium uppercase text-muted" data-testid="spell-category">{{ t(`documentation.spell.category.${spellSuggestion.category}`) }}</p>
      <p class="text-sm" data-testid="spell-message">{{ spellSuggestion.message }}</p>
      <ul v-if="spellSuggestion.suggestions.length > 0" class="flex flex-wrap gap-1" :aria-label="t('documentation.spell.suggestions')">
        <li v-for="suggestion in spellSuggestion.suggestions" :key="suggestion">
          <UButton size="xs" color="primary" variant="soft" :label="suggestion" data-testid="spell-suggestion" @click="applySpell(suggestion)" />
        </li>
      </ul>
      <p v-else class="text-sm text-muted" data-testid="spell-no-suggestion">{{ t('documentation.spell.noSuggestions') }}</p>
      <div class="flex justify-end">
        <UButton size="xs" color="neutral" variant="ghost" :label="t('documentation.spell.ignore')" data-testid="spell-ignore" @click="spellSuggestion.ignore()" />
      </div>
    </div>
    <InsertDiagramDialog v-model:open="diagramOpen" :fetch-fn="fetchFn" @pick="insertDiagram" />
    <DrawioEditorModal v-if="canInsertDrawio && capabilities.drawioEditorUrl" v-model:open="drawioOpen" :editor-url="capabilities.drawioEditorUrl" xml="" :accept="acceptInserted" :search="mentionSearch" @save="saveInserted" />
  </div>
</template>

<style>
/* The underlines of the spell checking (design D6 of us-082-spell-checking): the colour is not the only signal, the popover names the category */
.oea-spell {
  text-decoration-line: underline;
  text-decoration-style: wavy;
  text-decoration-thickness: 1.5px;
  text-underline-offset: 3px;
  cursor: pointer;
}
.oea-spell-spelling {
  text-decoration-color: var(--ui-error);
}
.oea-spell-grammar {
  text-decoration-color: var(--ui-info);
}
.oea-spell-style {
  text-decoration-color: var(--ui-text-dimmed);
}
</style>
