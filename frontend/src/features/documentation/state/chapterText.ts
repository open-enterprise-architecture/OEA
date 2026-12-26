import { computed, type ComputedRef, type Ref } from 'vue'
import type { ChapterSession } from '../collab/session'
import type { ConnectionState } from '../collab/connection'
import { capabilities } from './rendering/capabilities'

// The text of the open chapter, behind one interface with two implementations (design D11 of us-178-document-co-editing):
// the shared text of a session, which saves by itself, and the text of "Save", which the person saves with a button. Only
// the answer `documentCollaboration: false` of the capabilities selects "Save": a failed upgrade, a full document or an
// unreadable answer keep the session, which goes on offline and joins when the connection returns.

export type TextMode = 'session' | 'save'

/** What the status line of the chapter says; `idle` shows nothing. */
export type TextStatus = 'live' | 'saving' | 'saved' | 'offline' | 'tooLong' | 'readOnly' | 'connecting' | 'idle'

export interface ChapterText {
  readonly mode: TextMode
  /** Own changes that are not stored yet. */
  readonly dirty: ComputedRef<boolean>
  readonly status: ComputedRef<TextStatus>
  /** Stores what is open (a session sends it and waits); true when nothing is lost. */
  flush(timeoutMs: number): Promise<boolean>
}

/** `false` only when the instance switched the collaboration off; before the answer is known the session is assumed. */
export function textMode(): TextMode {
  return capabilities.documentCollaboration === false ? 'save' : 'session'
}

/** The text of a session; `tick` is raised whenever the session changed, so that the computed values follow it. */
export function sessionText(session: () => ChapterSession | undefined, connection: () => ConnectionState | undefined, tick: Ref<number>): ChapterText {
  return {
    mode: 'session',
    dirty: computed(() => {
      void tick.value
      return session()?.unsaved === true
    }),
    status: computed(() => {
      void tick.value
      const current = session()
      const live = connection()
      if (!current) return 'idle'
      if (current.closedReason !== null || !current.writable) return 'readOnly'
      if (current.tooLong) return 'tooLong'
      if (!current.connected || live?.status !== 'live') return live?.status === 'connecting' && !live.everLive ? 'connecting' : 'offline'
      // the shared text is not there yet: the editor does not take input
      if (!current.joined) return 'connecting'
      if (current.unsaved) return 'saving'
      return current.stored ? 'saved' : 'live'
    }),
    flush: async (timeoutMs) => (await session()?.flush(timeoutMs)) ?? true,
  }
}

/** The text of "Save": the draft is dirty against the chapter as loaded; saving is the page's own button. */
export function saveText(dirty: () => boolean, saving: () => boolean, saved: () => boolean, save: () => Promise<boolean>): ChapterText {
  return {
    mode: 'save',
    dirty: computed(dirty),
    status: computed(() => (saving() ? 'saving' : dirty() ? 'idle' : saved() ? 'saved' : 'idle')),
    flush: async () => (dirty() ? save() : true),
  }
}
