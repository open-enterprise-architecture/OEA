import {
  MENTIONS_ATTRIBUTE,
  entityMentionText,
  mentionKey,
  mentionName,
  parseMentionList,
  type EntityMentionMatch,
  type MentionResolver,
} from '../../../../shared/state/entityMention'

// The names of entities in the labels of a Draw.io diagram (design D1, D3, D4 and D5 of us-180-drawio-label-names; US-180,
// REQ-070 AC11 to AC14): a shape that holds a name chosen with `[[` has the attribute `oeaMentions` with the mentions of its
// label one after another, on its `object` or `UserObject` element. This module finds the occurrence of each mention in the
// label and gives the XML for the preview (current names, deleted ones marked), for the editor (current names, no mark) and
// for saving (a mention whose name was edited away is removed). It is pure: it reads and writes XML text only. XML without
// the attribute is returned as the same string.

/** The color of the name of a deleted entity in the preview; at least 4.5:1 on the white ground of the preview. */
export const DELETED_COLOR = '#b91c1c'

/** The mark of a deleted name: a `span` with a style, which the sanitizer of the viewer keeps, red and struck through. */
const DELETED_STYLE = `color:${DELETED_COLOR};text-decoration:line-through`

/** What the preview needs: the XML and the stored names of the deleted entities that appear in a label. */
export interface PreviewModel {
  xml: string
  deleted: string[]
}

/** A shape with mentions: its element, the label and what is known about it. */
interface Shape {
  element: Element
  label: string
  html: boolean
  mentions: EntityMentionMatch[]
}

/** The place of a name in one of the texts of a label. */
interface Occurrence {
  part: number
  start: number
  end: number
}

const LETTER_OR_DIGIT_BEFORE = /[\p{L}\p{N}]$/u
const LETTER_OR_DIGIT_AFTER = /^[\p{L}\p{N}]/u

/** `[`, `]`, `|`, line breaks and the no-break space count as a space, as `mentionName` writes them. One character each. */
function normalized(text: string): string {
  return text.replace(/[[\]|\n\r\u00a0]/g, ' ')
}

function escapeHtml(text: string): string {
  return text.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;').replace(/"/g, '&quot;')
}

/**
 * The occurrence of each name in the texts (design D3): within one text, not touching a letter or a digit, upper and lower
 * case counting. Longer names first, then from left to right, without overlap; one occurrence for each name of the list.
 * Where a name is listed more often than it occurs, the last ones of the list get it: they were chosen later, for example
 * another entity of the same name. `undefined` where there is none.
 */
export function locate(texts: readonly string[], names: readonly string[]): (Occurrence | undefined)[] {
  const parts = texts.map(normalized)
  const claimed: Occurrence[] = []
  const found: (Occurrence | undefined)[] = names.map(() => undefined)
  const groups = new Map<string, number[]>()
  names.forEach((name, index) => groups.set(normalized(name), [...(groups.get(normalized(name)) ?? []), index]))
  for (const [name, indexes] of [...groups].sort(([a], [b]) => b.length - a.length)) {
    if (name.trim() === '') continue
    const occurrences: Occurrence[] = []
    parts.forEach((text, part) => {
      for (let at = text.indexOf(name); at >= 0 && occurrences.length < indexes.length; at = text.indexOf(name, at + 1)) {
        const end = at + name.length
        if (LETTER_OR_DIGIT_BEFORE.test(text.slice(Math.max(0, at - 2), at)) || LETTER_OR_DIGIT_AFTER.test(text.slice(end, end + 2))) continue
        if (claimed.some((other) => other.part === part && at < other.end && end > other.start)) continue
        const occurrence = { part, start: at, end }
        claimed.push(occurrence)
        occurrences.push(occurrence)
      }
    })
    const chosen = indexes.slice(indexes.length - occurrences.length)
    occurrences.forEach((occurrence, position) => (found[chosen[position]!] = occurrence))
  }
  return found
}

function parseXml(xml: string): Document | undefined {
  if (!xml.includes(MENTIONS_ATTRIBUTE)) return undefined
  const parsed = new DOMParser().parseFromString(xml, 'application/xml')
  return parsed.getElementsByTagName('parsererror').length === 0 ? parsed : undefined
}

/** The shapes of the document that hold at least one valid mention: `object` and `UserObject` elements only. */
function shapesOf(parsed: Document): Shape[] {
  const shapes: Shape[] = []
  for (const element of Array.from(parsed.querySelectorAll('object, UserObject'))) {
    const mentions = parseMentionList(element.getAttribute(MENTIONS_ATTRIBUTE) ?? '')
    if (mentions.length === 0) continue
    const cell = Array.from(element.children).find((child) => child.localName === 'mxCell')
    const html = (cell?.getAttribute('style') ?? '').split(';').includes('html=1')
    shapes.push({ element, label: element.getAttribute('label') ?? '', html, mentions })
  }
  return shapes
}

/** The text nodes of an HTML label, in document order. */
function textNodes(root: Node): Text[] {
  const nodes: Text[] = []
  const walker = root.ownerDocument!.createTreeWalker(root, NodeFilter.SHOW_TEXT)
  for (let node = walker.nextNode(); node; node = walker.nextNode()) nodes.push(node as Text)
  return nodes
}

/** What replaces the name of a mention in the label. `mark` puts a deleted name in the red, struck-through span. */
type Replacement = { text: string; mark: boolean } | undefined

/** The label of an HTML shape with the replacements made; `undefined` when nothing changes. */
function rewriteHtml(shape: Shape, replacements: readonly Replacement[]): string | undefined {
  const parsed = new DOMParser().parseFromString(shape.label, 'text/html')
  const nodes = textNodes(parsed.body)
  const found = locate(nodes.map((node) => node.data), shape.mentions.map((mention) => mention.name))
  const work = found
    .map((occurrence, index) => ({ occurrence, replacement: replacements[index] }))
    .filter((entry): entry is { occurrence: Occurrence; replacement: NonNullable<Replacement> } => entry.occurrence !== undefined && entry.replacement !== undefined)
    .filter((entry) => entry.replacement.mark || entry.replacement.text !== nodes[entry.occurrence.part]!.data.slice(entry.occurrence.start, entry.occurrence.end))
    .sort((a, b) => b.occurrence.part - a.occurrence.part || b.occurrence.start - a.occurrence.start)
  if (work.length === 0) return undefined
  for (const { occurrence, replacement } of work) {
    const node = nodes[occurrence.part]!
    node.splitText(occurrence.end)
    const middle = node.splitText(occurrence.start)
    if (replacement.mark) {
      const span = parsed.createElement('span')
      span.setAttribute('style', DELETED_STYLE)
      span.textContent = replacement.text
      middle.replaceWith(span)
    } else {
      middle.data = replacement.text
    }
  }
  return parsed.body.innerHTML
}

/**
 * The label of a shape without `html=1` with the replacements made. For the preview (`asHtml`) the label is escaped as a whole,
 * because the viewer draws every label as HTML; for the editor it stays text. `undefined` when nothing changes.
 */
function rewriteText(shape: Shape, replacements: readonly Replacement[], asHtml: boolean): string | undefined {
  const found = locate([shape.label], shape.mentions.map((mention) => mention.name))
  const pieces: { start: number; end: number; replacement: NonNullable<Replacement> }[] = []
  found.forEach((occurrence, index) => {
    const replacement = replacements[index]
    if (occurrence && replacement) pieces.push({ start: occurrence.start, end: occurrence.end, replacement })
  })
  pieces.sort((a, b) => a.start - b.start)
  if (!asHtml && pieces.every((piece) => piece.replacement.text === shape.label.slice(piece.start, piece.end))) return undefined
  const lines = (text: string) => escapeHtml(text).replace(/\r?\n/g, '<br>')
  let out = ''
  let at = 0
  for (const piece of pieces) {
    out += asHtml ? lines(shape.label.slice(at, piece.start)) : shape.label.slice(at, piece.start)
    if (!asHtml) out += piece.replacement.text
    else out += piece.replacement.mark ? `<span style="${DELETED_STYLE}">${escapeHtml(piece.replacement.text)}</span>` : escapeHtml(piece.replacement.text)
    at = piece.end
  }
  out += asHtml ? lines(shape.label.slice(at)) : shape.label.slice(at)
  return out === shape.label ? undefined : out
}

/**
 * The XML for the preview (design D4): the current name of a resolved entity in place of the stored one, the stored name of
 * one that is not resolved, the stored name of a deleted one in a red, struck-through span. A label without `html=1` that
 * holds a mention is escaped as a whole. `deleted` lists the stored names of the deleted entities that appear in a label.
 */
export function previewModel(xml: string, resolve: MentionResolver): PreviewModel {
  const parsed = parseXml(xml)
  if (!parsed) return { xml, deleted: [] }
  const deleted = new Set<string>()
  let changed = false
  for (const shape of shapesOf(parsed)) {
    const texts = shape.html ? textNodes(new DOMParser().parseFromString(shape.label, 'text/html').body).map((node) => node.data) : [shape.label]
    const found = locate(texts, shape.mentions.map((mention) => mention.name))
    const replacements: Replacement[] = shape.mentions.map((mention, index) => {
      const resolution = resolve(mentionKey(mention))
      if (resolution.status === 'resolved') return { text: resolution.name, mark: false }
      if (resolution.status === 'deleted') {
        if (found[index]) deleted.add(mention.name)
        return { text: mention.name, mark: true }
      }
      return undefined
    })
    const label = shape.html ? rewriteHtml(shape, replacements) : rewriteText(shape, replacements, true)
    if (label !== undefined) {
      shape.element.setAttribute('label', label)
      changed = true
    }
  }
  return changed ? { xml: new XMLSerializer().serializeToString(parsed.documentElement), deleted: [...deleted] } : { xml, deleted: [...deleted] }
}

/**
 * The XML the Draw.io editor opens with (design D5): the current names in the labels and in `oeaMentions`; a deleted or not
 * resolved entity keeps its stored name, unmarked. A label without `html=1` gets the name as text, not escaped.
 */
export function editorXml(xml: string, resolve: MentionResolver): string {
  const parsed = parseXml(xml)
  if (!parsed) return xml
  let changed = false
  for (const shape of shapesOf(parsed)) {
    const replacements: Replacement[] = shape.mentions.map((mention) => {
      const resolution = resolve(mentionKey(mention))
      return resolution.status === 'resolved' ? { text: resolution.name, mark: false } : undefined
    })
    const label = shape.html ? rewriteHtml(shape, replacements) : rewriteText(shape, replacements, false)
    if (label === undefined) continue
    const found = locate(shape.html ? textNodes(new DOMParser().parseFromString(shape.label, 'text/html').body).map((node) => node.data) : [shape.label], shape.mentions.map((mention) => mention.name))
    const names = shape.mentions.map((mention, index) => {
      const replacement = found[index] ? replacements[index] : undefined
      return entityMentionText(replacement ? mentionName(replacement.text) : mention.name, mention)
    })
    shape.element.setAttribute('label', label)
    shape.element.setAttribute(MENTIONS_ATTRIBUTE, names.join(''))
    changed = true
  }
  return changed ? new XMLSerializer().serializeToString(parsed.documentElement) : xml
}

/**
 * The XML to store (design D5): a mention whose name is no longer in its label as a whole word is removed; without a mention
 * left the attribute is removed. The label is not changed.
 */
export function savedXml(xml: string): string {
  const parsed = parseXml(xml)
  if (!parsed) return xml
  let changed = false
  for (const shape of shapesOf(parsed)) {
    const texts = shape.html ? textNodes(new DOMParser().parseFromString(shape.label, 'text/html').body).map((node) => node.data) : [shape.label]
    const found = locate(texts, shape.mentions.map((mention) => mention.name))
    const kept = shape.mentions.filter((_, index) => found[index] !== undefined)
    if (kept.length === shape.mentions.length) continue
    if (kept.length === 0) shape.element.removeAttribute(MENTIONS_ATTRIBUTE)
    else shape.element.setAttribute(MENTIONS_ATTRIBUTE, kept.map((mention) => entityMentionText(mention.name, mention)).join(''))
    changed = true
  }
  return changed ? new XMLSerializer().serializeToString(parsed.documentElement) : xml
}
