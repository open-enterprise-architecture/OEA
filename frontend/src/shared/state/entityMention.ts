// The entity mention (design D1 of us-073-entity-mentions; US-073, REQ-070): the documentation of an entity names another
// entity of the repository with `[[Name#entity:<id>]]` in its Markdown, and in a solution document an entity the solution
// proposes with `[[Name#delta:<uuid>]]`. The separator is `#`, not `|`, so that a mention works in a table cell. The name is
// the name at the time of the insertion and only a fallback for the reader of the raw text; the read view and the editor show
// the current name of the entity. This module holds the one pattern the Markdown renderer and the editor share.

/** The length limits of the name in the source: the limits of an entity name. */
export const ENTITY_MENTION_NAME = { min: 1, max: 255 } as const

/** The largest entity ID of the contract. */
export const MAX_ENTITY_ID = 2147483647

/** The most IDs one request resolves, entity and delta IDs together. */
export const MENTION_RESOLVE_BATCH = 200

/** The most entities the search offers. */
export const MENTION_SUGGESTIONS = 10

/** The wait after the last keystroke before the search is sent. */
export const MENTION_DEBOUNCE_MS = 150

const UUID = '[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}'

/** The source of the pattern: the name (1 to 255 characters without `[`, `]`, `|` and line breaks) and the entity or delta. */
export const ENTITY_MENTION_SOURCE = `\\[\\[([^\\[\\]|\\n\\r]{${ENTITY_MENTION_NAME.min},${ENTITY_MENTION_NAME.max}})#(?:entity:([1-9][0-9]{0,9})|delta:(${UUID}))\\]\\]`

/** A decimal entity ID without a leading zero from 1 to 2147483647, as the sanitizer accepts it in the placeholder. */
export function isEntityId(value: string): boolean {
  return /^[1-9][0-9]{0,9}$/.test(value) && Number(value) <= MAX_ENTITY_ID
}

/** A UUID, as the sanitizer accepts it in the placeholder of a mention of a proposed entity. */
export const MENTION_DELTA_PATTERN = new RegExp(`^${UUID}$`)

/** A mention found in a text. */
export interface EntityMentionMatch {
  raw: string
  name: string
  /** set for a mention of an entity, `null` for one of a proposed entity */
  entityId: number | null
  /** set for a mention of a proposed entity as written in the text, `null` for one of an entity */
  deltaId: string | null
}

function matched(match: RegExpExecArray | null): EntityMentionMatch | undefined {
  if (!match) return undefined
  if (match[2] !== undefined && !isEntityId(match[2])) return undefined
  return { raw: match[0], name: match[1]!, entityId: match[2] !== undefined ? Number(match[2]) : null, deltaId: match[3] ?? null }
}

/** The mention that starts at `position` of the text, if there is one (the rule of the Markdown renderer). */
export function matchEntityMention(text: string, position: number): EntityMentionMatch | undefined {
  const pattern = new RegExp(ENTITY_MENTION_SOURCE, 'y')
  pattern.lastIndex = position
  return matched(pattern.exec(text))
}

/** The mention at the start of the text (the tokenizer of the editor). */
export function entityMentionAtStart(text: string): EntityMentionMatch | undefined {
  return matched(new RegExp(`^${ENTITY_MENTION_SOURCE}`).exec(text))
}

/** The name written into the source: `[`, `]`, `|` and line breaks replaced by a space, at most 255 characters. */
export function mentionName(name: string): string {
  return name.replace(/[[\]|\n\r]/g, ' ').slice(0, ENTITY_MENTION_NAME.max)
}

/** What a mention points to: an entity, or a proposed entity of a solution by its delta. */
export interface MentionTarget {
  entityId?: number | null
  deltaId?: string | null
}

/** The source text of a mention. */
export function entityMentionText(name: string, target: MentionTarget): string {
  return target.entityId != null ? `[[${name}#entity:${target.entityId}]]` : `[[${name}#delta:${target.deltaId ?? ''}]]`
}

/** The key of the target in the name map: `entity:<id>` or `delta:<uuid in lower case>`. */
export function mentionKey(target: MentionTarget): string {
  return target.entityId != null ? `entity:${target.entityId}` : `delta:${(target.deltaId ?? '').toLowerCase()}`
}

/** The attribute of a Draw.io shape that holds the mentions of its label (design D1 of us-180-drawio-label-names). */
export const MENTIONS_ATTRIBUTE = 'oeaMentions'

/** Every valid mention of the text one after another; anything between or around them is ignored. */
export function parseMentionList(text: string): EntityMentionMatch[] {
  if (!text.includes('[[')) return []
  return [...text.matchAll(new RegExp(ENTITY_MENTION_SOURCE, 'g'))].flatMap((found) => matched(found) ?? [])
}

/** The text with the XML entities of an attribute value resolved: the five predefined ones and numeric references. */
function decodeXmlEntities(value: string): string {
  return value.replace(/&(?:#([0-9]{1,7})|#[xX]([0-9a-fA-F]{1,6})|(amp|lt|gt|quot|apos));/g, (whole, decimal?: string, hex?: string, named?: string) => {
    if (named !== undefined) return { amp: '&', lt: '<', gt: '>', quot: '"', apos: "'" }[named]!
    const code = decimal !== undefined ? Number(decimal) : parseInt(hex!, 16)
    return code <= 0x10ffff && !(code >= 0xd800 && code <= 0xdfff) ? String.fromCodePoint(code) : whole
  })
}

/** The mentions in the `oeaMentions` attributes of the Draw.io XML of a text, with the XML entities of the value resolved. */
function attributeMentions(text: string): EntityMentionMatch[] {
  if (!text.includes(MENTIONS_ATTRIBUTE)) return []
  return [...text.matchAll(new RegExp(`${MENTIONS_ATTRIBUTE}\\s*=\\s*(?:"([^"]*)"|'([^']*)')`, 'g'))].flatMap((found) =>
    parseMentionList(decodeXmlEntities(found[1] ?? found[2] ?? '')),
  )
}

/** The distinct keys of the mentions of the texts, in the order of their first appearance; the names in Draw.io labels count too. */
export function collectMentionKeys(texts: readonly string[]): string[] {
  const keys = new Set<string>()
  for (const text of texts) {
    for (const match of [...parseMentionList(text), ...attributeMentions(text)]) keys.add(mentionKey(match))
  }
  return [...keys]
}

/** What a mention shows: the current name and the target to open, a deleted target, or a name not yet resolved. */
export type MentionResolution =
  | { status: 'resolved'; name: string; entityId: number | null; deltaId: string | null }
  | { status: 'deleted' }
  | { status: 'pending' }

/** Resolves the key of a mention to what it shows. */
export type MentionResolver = (key: string) => MentionResolution

/** An entity or a proposed entity the search offers. */
export interface MentionItem {
  entityId: number | null
  deltaId: string | null
  name: string
  metatype: string
}

/** The search of the `[[` list; a rejected promise is a failed search, an aborted request is dropped by the caller. */
export type MentionSearch = (query: string, signal: AbortSignal) => Promise<MentionItem[]>

/** The name in the source of each mention of the texts, by key: the first one of a key; for the mention that is not resolved yet. */
export function storedMentionNames(text: string): Map<string, string> {
  const names = new Map<string, string>()
  if (!text.includes('[[')) return names
  for (const found of text.matchAll(new RegExp(ENTITY_MENTION_SOURCE, 'g'))) {
    const match = matched(found)
    if (match && !names.has(mentionKey(match))) names.set(mentionKey(match), match.name)
  }
  return names
}
