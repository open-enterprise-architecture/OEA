import DOMPurify from 'dompurify'
import MarkdownIt from 'markdown-it'
import { matchChapterReference, REFERENCE_ID_PATTERN } from './chapterReference'
import { isEntityId, matchEntityMention, MENTION_DELTA_PATTERN } from './entityMention'

// The shared Markdown renderer (design D7 of us-071-entity-documentation; REQ-180): the text widget of a dashboard
// (US-059) and the documentation of an entity (SCR-069) render through it. Raw HTML in the source is shown as text
// (`html: false`); the output passes through DOMPurify with an allowlist of tags and attributes and of the URL schemes
// http, https and mailto, so that no script, event handler or unknown tag reaches the page. The result is the only
// content the pages set with v-html.
//
// The documentation additionally replaces the fences `mermaid`, `oea-diagram`, `plantuml` and `drawio` by placeholders (`div` with
// `data-oea-block` holding the index of the block): the page mounts a component into each. The source of a block stays
// in the result and never passes through the DOM. The widget keeps its fences as code.
//
// The chapter cross-references `{{name#chapter:<referenceId>}}` (design D1 of us-131-chapter-cross-references) become a
// placeholder `span` with `data-oea-chapter` holding the reference ID: the page mounts a component into it that shows the
// current title of the chapter. The name of the source never enters the HTML. The widget keeps them as text.
//
// The entity mentions `[[name#entity:<id>]]` and `[[name#delta:<uuid>]]` (design D1 of us-073-entity-mentions) become a
// placeholder `span` with `data-oea-entity` holding the entity ID or `data-oea-delta` holding the UUID of the delta. Their
// rule runs before the one of links and stays text inside a link label; the name of the source never enters the HTML. The
// widget keeps them as text.
const markdown = new MarkdownIt({ html: false, linkify: false, breaks: false })

/** The kinds of a fence that the documentation renders as a block. */
export type BlockKind = 'mermaid' | 'oea-diagram' | 'plantuml' | 'drawio'

/** A fence the page renders as a component. */
export interface DocumentBlock {
  kind: BlockKind
  source: string
  /** the lines of the fence in the Markdown source: the opening line to the line after the closing one (zero-based) */
  lines: [number, number]
}

const BLOCK_KINDS: readonly string[] = ['mermaid', 'oea-diagram', 'plantuml', 'drawio']

interface RenderEnvironment {
  blocks?: DocumentBlock[]
  /** the documentation reads chapter references; the widget does not */
  chapterReferences?: boolean
  /** the documentation reads entity mentions; the widget does not */
  entityMentions?: boolean
  [key: string]: unknown
}

// outside of a link label (no link inside a link) and outside of code (code spans are consumed by their own rule)
markdown.inline.ruler.push('chapter_reference', (state, silent) => {
  if ((state.env as RenderEnvironment | undefined)?.chapterReferences !== true || state.linkLevel > 0) return false
  const match = matchChapterReference(state.src, state.pos)
  if (!match || state.pos + match.raw.length > state.posMax) return false
  if (!silent) {
    const token = state.push('chapter_reference', '', 0)
    token.meta = { referenceId: match.referenceId.toLowerCase() }
  }
  state.pos += match.raw.length
  return true
})

// before links, outside of a link label (no link inside a link); code spans and fences never reach the inline rules
// A rule that consumes `[` and more in the silent pass would make the link rule take the label for a nested link and drop the
// link, so the rule answers only the real pass.
markdown.inline.ruler.before('link', 'entity_mention', (state, silent) => {
  if (silent || (state.env as RenderEnvironment | undefined)?.entityMentions !== true || state.linkLevel > 0) return false
  const match = matchEntityMention(state.src, state.pos)
  if (!match || state.pos + match.raw.length > state.posMax) return false
  const token = state.push('entity_mention', '', 0)
  token.meta = match.entityId !== null ? { entityId: String(match.entityId) } : { deltaId: match.deltaId!.toLowerCase() }
  state.pos += match.raw.length
  return true
})

markdown.renderer.rules.entity_mention = (tokens, index) => {
  const meta = tokens[index]!.meta as { entityId?: string; deltaId?: string }
  return meta.entityId !== undefined ? `<span data-oea-entity="${meta.entityId}"></span>` : `<span data-oea-delta="${meta.deltaId}"></span>`
}

markdown.renderer.rules.chapter_reference = (tokens, index) => `<span data-oea-chapter="${(tokens[index]!.meta as { referenceId: string }).referenceId}"></span>`

const fence = markdown.renderer.rules.fence!
markdown.renderer.rules.fence = (tokens, index, options, environment, self) => {
  const env = (environment ?? {}) as RenderEnvironment
  const token = tokens[index]!
  const language = token.info.trim().split(/\s+/)[0] ?? ''
  if (env.blocks && BLOCK_KINDS.includes(language)) {
    env.blocks.push({ kind: language as BlockKind, source: token.content, lines: [token.map?.[0] ?? 0, token.map?.[1] ?? 0] })
    return `<div data-oea-block="${env.blocks.length - 1}"></div>\n`
  }
  return fence(tokens, index, options, environment, self)
}

const BASE_TAGS = [
  'p', 'br', 'strong', 'em', 'del', 'code', 'pre', 'blockquote', 'ul', 'ol', 'li', 'a', 'h1', 'h2', 'h3', 'h4', 'h5', 'h6', 'hr',
  'table', 'thead', 'tbody', 'tr', 'th', 'td',
]
const ALLOWED_ATTR = ['href', 'title', 'rel', 'target', 'class', 'data-oea-block', 'data-oea-chapter', 'data-oea-entity', 'data-oea-delta']
const ALLOWED_URI_REGEXP = /^(?:https?:|mailto:)/i
const LANGUAGE_CLASS = /^language-[a-z0-9-]+$/
const BLOCK_INDEX = /^\d{1,4}$/

const purifier = DOMPurify(window)

// links open outside of the application and keep no reference to it
purifier.addHook('afterSanitizeAttributes', (node) => {
  if (node.tagName === 'A') {
    node.setAttribute('rel', 'noopener noreferrer')
    node.setAttribute('target', '_blank')
  }
})

// `class` stays only on `code` as the language of a fence, `data-oea-block` only on the placeholder `div` and `data-oea-chapter`
// only on a `span`, with a UUID; `data-oea-entity` only on a `span`, with an entity ID, and `data-oea-delta` only on a `span`, with a UUID
purifier.addHook('uponSanitizeAttribute', (node, data) => {
  if (data.attrName === 'class') {
    data.keepAttr = node.nodeName === 'CODE' && LANGUAGE_CLASS.test(data.attrValue)
  } else if (data.attrName === 'data-oea-block') {
    data.keepAttr = node.nodeName === 'DIV' && BLOCK_INDEX.test(data.attrValue)
  } else if (data.attrName === 'data-oea-chapter') {
    data.keepAttr = node.nodeName === 'SPAN' && REFERENCE_ID_PATTERN.test(data.attrValue)
  } else if (data.attrName === 'data-oea-entity') {
    data.keepAttr = node.nodeName === 'SPAN' && isEntityId(data.attrValue)
  } else if (data.attrName === 'data-oea-delta') {
    data.keepAttr = node.nodeName === 'SPAN' && MENTION_DELTA_PATTERN.test(data.attrValue)
  }
})

/** The sanitized HTML; `blocks` allows the placeholders of the documentation. */
export function sanitize(html: string, blocks = false): string {
  return purifier.sanitize(html, {
    ALLOWED_TAGS: blocks ? [...BASE_TAGS, 'div', 'span'] : BASE_TAGS,
    ALLOWED_ATTR,
    ALLOWED_URI_REGEXP,
  })
}

/** The sanitized HTML of Markdown text with every fence as code (the text widget). */
export function renderMarkdown(source: string): string {
  return sanitize(markdown.render(source, {}))
}

/** The rendered chapter: its sanitized HTML with a placeholder per block, and the blocks by their index. */
export interface RenderedDocument {
  html: string
  blocks: DocumentBlock[]
}

/** The sanitized HTML of a chapter; the fences `mermaid`, `oea-diagram`, `plantuml` and `drawio` become placeholders and `blocks`. */
export function renderDocument(source: string): RenderedDocument {
  const blocks: DocumentBlock[] = []
  const html = sanitize(markdown.render(source, { blocks, chapterReferences: true, entityMentions: true } satisfies RenderEnvironment), true)
  return { html, blocks }
}

const CLOSING_FENCE = /^\s{0,3}(`{3,}|~{3,})\s*$/

/**
 * The Markdown with the source of one block replaced (the Draw.io editor saves into its block): the lines between the
 * fences are replaced, the fences stay. A source that holds a fence line would end the block early and is refused.
 */
export function replaceBlockSource(markdownText: string, block: DocumentBlock, source: string): string | undefined {
  if (/(^|\n)\s{0,3}(`{3,}|~{3,})/.test(source)) return undefined
  const lines = markdownText.split(/\r?\n/)
  const [start, end] = block.lines
  const closed = end - 1 > start && CLOSING_FENCE.test(lines[end - 1] ?? '')
  const inner = source === '' ? [] : source.replace(/\n$/, '').split('\n')
  return [...lines.slice(0, start + 1), ...inner, ...lines.slice(closed ? end - 1 : end)].join('\n')
}
