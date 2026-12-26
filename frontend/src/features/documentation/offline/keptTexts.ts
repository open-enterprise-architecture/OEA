import { ALIAS_PATTERN, DOCUMENTATION_LIMITS } from '../api/entityDocumentation'
import { hasMarkers, mergeTexts } from '../state/merge'
import type { KeptListed } from './keptContent'

// What the list of kept texts decides when a text is resolved (US-179, design D5 of us-179-offline-document-text; SCR-073). The page and its
// resolve pane call these; they hold the rules, so that the specs test them with every boundary.

/** The labels in the conflict markers of the merge: the own text and the current text of the chapter. */
export const OWN_LABEL = 'Your text'
export const OTHER_LABEL = 'Current text'

/** Characters as the server counts them: code points, so a character outside the BMP counts once. */
export function characterCount(text: string): number {
  let count = 0
  for (let index = 0; index < text.length; index++) {
    const unit = text.charCodeAt(index)
    // the high half of a pair and the low half after it are one character
    if (unit >= 0xd800 && unit <= 0xdbff && index + 1 < text.length) {
      const next = text.charCodeAt(index + 1)
      if (next >= 0xdc00 && next <= 0xdfff) index++
    }
    count++
  }
  return count
}

/** The text of the chapter as the server holds it now. */
export interface CurrentChapter {
  title: string
  alias: string | null
  content: string
  version: number
}

/** What the person edits: the merged text and the names. */
export interface Resolution {
  title: string
  alias: string
  content: string
}

/** Whether the entry shows the text: a name that was changed meanwhile only shows title and alias, its text was merged already. */
export function resolvesText(entry: KeptListed): boolean {
  return entry.reason !== 'renamed'
}

/** The merge to start from: line by line, the own changes against the current text, a conflict block for every overlap; own names first. */
export function prepareResolution(entry: KeptListed, current: CurrentChapter): Resolution {
  return {
    title: entry.title?.own ?? current.title,
    alias: (entry.alias ? entry.alias.own : current.alias) ?? '',
    content: resolvesText(entry) ? mergeTexts(entry.base, current.content, entry.own, OTHER_LABEL, OWN_LABEL) : current.content,
  }
}

export interface Checks {
  markersLeft: boolean
  /** The characters of the text; the limit is checked only here, when the person resolves. */
  characters: number
  tooLong: boolean
  /** By how many characters the text exceeds the limit; 0 when it does not. */
  excess: number
  titleInvalid: boolean
  aliasInvalid: boolean
}

export function checkResolution(entry: KeptListed, draft: Resolution): Checks {
  const text = resolvesText(entry)
  const characters = characterCount(draft.content)
  const title = draft.title.trim()
  return {
    markersLeft: text && hasMarkers(draft.content, OTHER_LABEL, OWN_LABEL),
    characters,
    tooLong: text && characters > DOCUMENTATION_LIMITS.content,
    excess: text ? Math.max(0, characters - DOCUMENTATION_LIMITS.content) : 0,
    titleInvalid: title === '' || characterCount(title) > DOCUMENTATION_LIMITS.title,
    aliasInvalid: draft.alias !== '' && (characterCount(draft.alias) > DOCUMENTATION_LIMITS.alias || !ALIAS_PATTERN.test(draft.alias)),
  }
}

export const canSave = (checks: Checks): boolean => !checks.markersLeft && !checks.tooLong && !checks.titleInvalid && !checks.aliasInvalid

/** The record with another reason, after the chapter turned out to be deleted or read-only while the person resolved. */
export function withReason(entry: KeptListed, reason: 'deleted' | 'read-only', detail?: string): KeptListed {
  const { detail: _former, ...rest } = entry
  return { ...rest, reason, ...(detail ? { detail } : {}) }
}
