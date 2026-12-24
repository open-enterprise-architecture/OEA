// The unsaved inputs of the properties panel (US-174 AC6, design D7 of us-174-edit-in-properties-panel). They live in memory with the
// subject, the base they started from and the person who typed them, never in the storage of the browser. When a session merely ends the
// panel unmounts and the inputs stay; the same person finds them after logging in, the next read merges. A logout and another person
// clear them (`refreshSession`, `endSession`). While inputs exist a `beforeunload` listener of its own asks before the page is left, so
// that reloading the login page after a session end asks too (the listener of the work area is unmounted there).
import { reactive, watch } from 'vue'
import { knownPrincipal } from '../state/principal'
import type { Values } from './merge'

/** What the panel keeps of one subject. */
export interface PanelDraft {
  /** the key of the subject (`selectionKey`) */
  key: string
  /** the person who typed it */
  principal?: string
  /** the name of the subject, for the question */
  name: string
  /** what the form took from the server */
  base: Values
  /** what the inputs hold, by field */
  own: Values
  /** the version of the read the base belongs to; what the next save starts from */
  version?: number
  /** the adapter's own state, e.g. the delta of a solution */
  extra?: Record<string, unknown>
}

const state = reactive<{ draft?: PanelDraft }>({})

/** Whether any field differs from its base. */
export function differs(base: Values, own: Values): boolean {
  const keys = new Set([...Object.keys(base), ...Object.keys(own)])
  for (const key of keys) {
    if ((base[key] ?? '') !== (own[key] ?? '')) return true
  }
  return false
}

/** The inputs of the subject of this key and of the person known now. */
export function draftOf(key: string): PanelDraft | undefined {
  const draft = state.draft
  return draft && draft.key === key && draft.principal === knownPrincipal.key ? draft : undefined
}

/** Keeps the inputs of a subject; a draft with no difference is not kept. */
export function keepDraft(draft: Omit<PanelDraft, 'principal'>): void {
  if (!differs(draft.base, draft.own)) {
    if (state.draft?.key === draft.key) state.draft = undefined
    return
  }
  state.draft = { ...draft, principal: knownPrincipal.key }
}

/** Drops the inputs of the subject of this key, or all of them. */
export function dropDraft(key?: string): void {
  if (key === undefined || state.draft?.key === key) state.draft = undefined
}

/** Whether the panel holds inputs that are not stored; also while the panel is unmounted. */
export function hasDraft(): boolean {
  return state.draft !== undefined && differs(state.draft.base, state.draft.own)
}

function beforeUnload(event: BeforeUnloadEvent): void {
  event.preventDefault()
  event.returnValue = ''
}

// the listener exists exactly while inputs exist
if (typeof window !== 'undefined') {
  watch(
    hasDraft,
    (held) => {
      if (held) window.addEventListener('beforeunload', beforeUnload)
      else window.removeEventListener('beforeunload', beforeUnload)
    },
    { flush: 'sync' },
  )
}
