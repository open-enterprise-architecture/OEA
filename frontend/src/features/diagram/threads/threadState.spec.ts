import { describe, expect, it } from 'vitest'
import type { ThreadMessage } from '../collab/session'
import { createThreadState, newer, withComment } from './threadState'
import type { ThreadComment, ThreadSummary } from './threadApi'

// spec diagram/comment-threads "Thread messages in the session" (US-165, design D3)
const actor = { id: 1, name: 'Anna' }

function summary(id: string, updatedAt: string, status: 'open' | 'resolved' = 'open', createdAt = '2026-12-18T10:00:00Z'): ThreadSummary {
  return {
    id,
    anchor: { kind: 'position', x: 1, y: 2 },
    detached: false,
    status,
    resolvedBy: null,
    resolvedAt: null,
    author: actor,
    firstCommentAt: createdAt,
    commentCount: 1,
    createdAt,
    updatedAt,
  }
}

function comment(id: string, text: string | null): ThreadComment {
  return { id, author: actor, text, mentions: [], createdAt: '2026-12-18T10:00:00Z', editedAt: null, deleted: text === null }
}

function message(thread: ThreadSummary, entry: ThreadComment | null): ThreadMessage {
  return { type: 'thread', thread, comment: entry }
}

describe('thread state', () => {
  it('replaces a summary by one that is not older and keeps one that is newer', () => {
    const current = summary('t1', '2026-12-18T10:00:05Z')
    expect(newer(current, summary('t1', '2026-12-18T10:00:06Z')).updatedAt).toBe('2026-12-18T10:00:06Z')
    expect(newer(current, summary('t1', '2026-12-18T10:00:05Z', 'resolved')).status).toBe('resolved')
    expect(newer(current, summary('t1', '2026-12-18T10:00:04Z', 'resolved')).status).toBe('open')
    expect(newer(undefined, current)).toBe(current)
  })

  it('puts a comment in by its ID: replaced where known, appended otherwise', () => {
    const list = [comment('c1', 'a')]
    expect(withComment(list, comment('c1', 'b'))).toEqual([comment('c1', 'b')])
    expect(withComment(list, comment('c2', 'c'))).toHaveLength(2)
  })

  it('updates the stored summary and the open panel from a thread message, and ignores an older one', async () => {
    const state = createThreadState('d1')
    state.put(summary('t1', '2026-12-18T10:00:00Z'))
    state.open.value = { summary: state.summaries.t1, comments: [comment('c1', 'First')] }
    state.handle(message(summary('t1', '2026-12-18T10:00:10Z'), comment('c2', 'Reply')))
    expect(state.summaries.t1.updatedAt).toBe('2026-12-18T10:00:10Z')
    expect(state.open.value?.comments.map((entry) => entry.id)).toEqual(['c1', 'c2'])
    state.handle(message(summary('t1', '2026-12-18T10:00:20Z'), comment('c2', null)))
    expect(state.open.value?.comments[1].deleted).toBe(true)
    state.handle(message(summary('t1', '2026-12-18T10:00:01Z', 'resolved'), null))
    expect(state.summaries.t1.status).toBe('open')
  })

  it('keeps the panel as it is for a message about another thread', () => {
    const state = createThreadState('d1')
    state.open.value = { summary: summary('t1', '2026-12-18T10:00:00Z'), comments: [comment('c1', 'First')] }
    state.handle(message(summary('t2', '2026-12-18T10:00:10Z'), comment('c9', 'Elsewhere')))
    expect(state.open.value?.comments).toHaveLength(1)
    expect(state.summaries.t2).toBeDefined()
  })

  it('hides resolved threads until "Show resolved"', () => {
    const state = createThreadState('d1')
    state.put(summary('t1', '2026-12-18T10:00:00Z', 'open', '2026-12-18T09:00:00Z'))
    state.put(summary('t2', '2026-12-18T10:00:00Z', 'resolved', '2026-12-18T09:30:00Z'))
    expect(state.list.value.map((entry) => entry.id)).toEqual(['t1'])
    state.showResolved.value = true
    expect(state.list.value.map((entry) => entry.id)).toEqual(['t1', 't2'])
  })

  it('reads the threads and drops the ones that are gone', async () => {
    const fetchFn = (async () => new Response(JSON.stringify({ items: [summary('t1', '2026-12-18T10:00:00Z')] }), { status: 200, headers: { 'Content-Type': 'application/json' } })) as unknown as typeof fetch
    const state = createThreadState('d1', fetchFn)
    state.put(summary('gone', '2026-12-18T10:00:00Z'))
    await state.load()
    expect(Object.keys(state.summaries)).toEqual(['t1'])
  })
})
