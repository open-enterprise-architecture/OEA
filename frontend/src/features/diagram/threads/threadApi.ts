import type { components } from '../../../shared/api/generated/schema'
import { api, orThrow, type Outcome } from '../../../shared/api/client'

// The comment threads of a diagram (US-165, design D3 of us-165-diagram-notes-and-threads): the REST operations of the contract.

export type ThreadSummary = components['schemas']['CommentThreadSummary']
export type ThreadComment = components['schemas']['ThreadComment']
export type CommentThread = components['schemas']['CommentThread']
export type ThreadAnchor = components['schemas']['ThreadAnchor']
export type MentionablePerson = components['schemas']['MentionablePerson']

/** The limits of the contract: 4000 characters of text, 20 mentions, 200 comments per thread, a name part of 1 to 100 characters. */
export const THREAD_LIMITS = { text: 4000, mentions: 20, comments: 200, threads: 500, namePart: 100, suggestions: 20 }

/** GET /diagrams/{id}/threads: the summaries, the open ones only or all. */
export async function fetchThreads(diagramId: string, status: 'open' | 'all', fetchFn: typeof fetch = fetch): Promise<ThreadSummary[]> {
  return orThrow(await api(fetchFn).get('/diagrams/{id}/threads', { path: { id: diagramId }, query: { status } })).items
}

/** GET /diagrams/{id}/threads/{threadId}: one thread with its comments; `undefined` for a 404. */
export async function fetchThread(diagramId: string, threadId: string, fetchFn: typeof fetch = fetch): Promise<CommentThread | undefined> {
  const outcome = await api(fetchFn).get('/diagrams/{id}/threads/{threadId}', { path: { id: diagramId, threadId } })
  if (!outcome.ok && outcome.rejection.status === 404) return undefined
  return orThrow(outcome)
}

export function createThread(diagramId: string, anchor: ThreadAnchor, text: string, mentions: number[], fetchFn: typeof fetch = fetch): Promise<Outcome<CommentThread>> {
  return api(fetchFn).post('/diagrams/{id}/threads', { path: { id: diagramId }, body: { anchor, text, mentions } })
}

export function addComment(diagramId: string, threadId: string, text: string, mentions: number[], fetchFn: typeof fetch = fetch): Promise<Outcome<ThreadComment>> {
  return api(fetchFn).post('/diagrams/{id}/threads/{threadId}/comments', { path: { id: diagramId, threadId }, body: { text, mentions } })
}

export function editComment(diagramId: string, threadId: string, commentId: string, text: string, mentions: number[], fetchFn: typeof fetch = fetch): Promise<Outcome<ThreadComment>> {
  return api(fetchFn).post('/diagrams/{id}/threads/{threadId}/comments/{commentId}/edit', { path: { id: diagramId, threadId, commentId }, body: { text, mentions } })
}

export function deleteComment(diagramId: string, threadId: string, commentId: string, fetchFn: typeof fetch = fetch): Promise<Outcome<void>> {
  return api(fetchFn).post('/diagrams/{id}/threads/{threadId}/comments/{commentId}/delete', { path: { id: diagramId, threadId, commentId } })
}

export function setThreadStatus(diagramId: string, threadId: string, status: 'open' | 'resolved', fetchFn: typeof fetch = fetch): Promise<Outcome<ThreadSummary>> {
  return api(fetchFn).post('/diagrams/{id}/threads/{threadId}/status', { path: { id: diagramId, threadId }, body: { status } })
}

/** GET /diagrams/{id}/mentionable-persons: at most 20 persons who may read the diagram, by a part of the name. */
export async function searchMentionable(diagramId: string, namePart: string, fetchFn: typeof fetch = fetch): Promise<MentionablePerson[]> {
  return orThrow(await api(fetchFn).get('/diagrams/{id}/mentionable-persons', { path: { id: diagramId }, query: { q: namePart } })).items
}
