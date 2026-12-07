// The chapter cross-reference (design D1 of us-131-chapter-cross-references; US-131, REQ-134): a chapter of an entity
// document refers to another chapter of the same document with `{{Chapter name#chapter:<referenceId>}}` in its Markdown.
// The separator is `#`, not `|`, so that a reference works in a table cell. The name is the title at the time of the
// insertion and only a fallback for the reader of the raw text; the read view and the editor show the current title of
// the chapter with the reference ID. This module holds the one pattern the Markdown renderer and the editor share.

/** The length limits of the name in the source: the limits of a chapter title. */
export const CHAPTER_REFERENCE_NAME = { min: 1, max: 200 } as const

const UUID = '[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}'

/** The source of the pattern: the name (1 to 200 characters without `{`, `}`, `|` and line breaks) and the UUID. */
export const CHAPTER_REFERENCE_SOURCE = `\\{\\{([^{}|\\n\\r]{${CHAPTER_REFERENCE_NAME.min},${CHAPTER_REFERENCE_NAME.max}})#chapter:(${UUID})\\}\\}`

/** The pattern anchored at the start of the text (the tokenizer of the editor). */
export const CHAPTER_REFERENCE_AT_START = new RegExp(`^${CHAPTER_REFERENCE_SOURCE}`)

/** A UUID, as the sanitizer accepts it in the placeholder of a reference. */
export const REFERENCE_ID_PATTERN = new RegExp(`^${UUID}$`)

/** A reference found at a position of a text. */
export interface ChapterReferenceMatch {
  raw: string
  name: string
  referenceId: string
}

/** The reference that starts at `position` of the text, if there is one (the rule of the Markdown renderer). */
export function matchChapterReference(text: string, position: number): ChapterReferenceMatch | undefined {
  const pattern = new RegExp(CHAPTER_REFERENCE_SOURCE, 'y')
  pattern.lastIndex = position
  const match = pattern.exec(text)
  return match ? { raw: match[0], name: match[1]!, referenceId: match[2]! } : undefined
}

/** The name written into the source: the title with `{`, `}`, `|` and line breaks replaced by a space. */
export function referenceName(title: string): string {
  return title.replace(/[{}|\n\r]/g, ' ').slice(0, CHAPTER_REFERENCE_NAME.max)
}

/** The source text of a reference to a chapter. */
export function chapterReferenceText(name: string, referenceId: string): string {
  return `{{${name}#chapter:${referenceId}}}`
}

/** What a reference needs of the chapter it points to; `referenceId` is the one the text holds, `id` selects the chapter. */
export interface ChapterReferenceTarget {
  referenceId: string
  id: string
  title: string
  alias: string | null
}

/** The chapters by their reference ID in lower case, for the resolution of a reference. */
export function targetsByReference(targets: readonly ChapterReferenceTarget[]): Map<string, ChapterReferenceTarget> {
  return new Map(targets.map((target) => [target.referenceId.toLowerCase(), target]))
}

/** The most chapters the suggestion lists. */
export const REFERENCE_SUGGESTIONS = 20

/**
 * The chapters whose title or alias matches the query, ignoring case: those where one starts with the query first, then
 * those containing it, each in the order given (the tree); at most 20.
 */
export function suggestChapters(targets: readonly ChapterReferenceTarget[], query: string): ChapterReferenceTarget[] {
  const needle = query.trim().toLowerCase()
  const starting: ChapterReferenceTarget[] = []
  const containing: ChapterReferenceTarget[] = []
  for (const target of targets) {
    const fields = [target.title.toLowerCase(), (target.alias ?? '').toLowerCase()].filter((field) => field !== '')
    if (fields.some((field) => field.startsWith(needle))) starting.push(target)
    else if (fields.some((field) => field.includes(needle))) containing.push(target)
  }
  return [...starting, ...containing].slice(0, REFERENCE_SUGGESTIONS)
}
