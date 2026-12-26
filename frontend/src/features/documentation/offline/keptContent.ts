import type { SessionSnapshot } from '../collab/session'

// What a record of `oea-offline-document` holds inside its ciphertext (design D1, D3 and D5 of us-179-offline-document-text).

/** The document a kept chapter belongs to: of a repository entity or of a solution. */
export type DocumentRef = { kind: 'entity'; entityId: number; collectionId: string } | { kind: 'solution'; solutionId: string; documentId: string }

/** The names the list shows; they are text of the document, so they are in the ciphertext too. */
export interface KeptNames {
  document: string
  chapter: string
  subject: string
}

/** A rename not confirmed: the own value and the value the person started from. */
export interface Rename<T> {
  own: T
  base: T
}

interface KeptCommon {
  version: 1
  /** The record ID again, so a record that was moved to another ID does not pass as the one it claims to be. */
  recordId: string
  chapterId: string
  document: DocumentRef
  names: KeptNames
  title?: Rename<string>
  alias?: Rename<string | null>
}

/** Text of an open chapter or of one that waits for the runner: the session instead of Markdown. */
export interface KeptSession extends KeptCommon {
  kind: 'session'
  snapshot: SessionSnapshot
}

/** Why a record is listed, not transferred (D5). */
export type ListedReason = 'deleted' | 'read-only' | 'renamed' | 'too-long' | 'merge-too-large' | 'other-version'

/** A record the runner did not take or could not apply: the Markdown of both sides replaces the session. The list reads and deletes it. */
export interface KeptListed extends KeptCommon {
  kind: 'listed'
  reason: ListedReason
  /** The reason the document is read-only (`archived`, `not-assigned`, ...), when there is one. */
  detail?: string
  /** The own Markdown. */
  own: string
  /** The Markdown the person started from: the confirmed copy. */
  base: string
}

export type KeptContent = KeptSession | KeptListed
