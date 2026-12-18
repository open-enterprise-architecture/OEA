import type { CommentThread, MentionablePerson, ThreadComment, ThreadSummary } from '../features/diagram/threads/threadApi'

// A fake backend for the comment threads of a diagram (US-165): the list, one thread, the replies, the status and the mention search,
// in front of another fake (`diagramApi`). Everything is kept in memory; the calls are recorded.

export interface ThreadsBackend {
  fetch: typeof fetch
  /** the calls to the thread operations: method, path and body */
  calls: { method: string; path: string; body?: unknown }[]
  threads: Map<string, CommentThread>
}

const ANNA = { id: 21, name: 'Anna Alt' }
/** The signed-in person of the fixtures `ME_DIAGRAM_WRITER` and `ME_DIAGRAM_READER`. */
const ME = { id: 7, name: 'Anna' }

export function comment(id: string, text: string | null, author = ANNA): ThreadComment {
  return { id, author, text, mentions: [], createdAt: '2026-12-18T10:00:00Z', editedAt: null, deleted: text === null }
}

export function thread(id: string, comments: ThreadComment[], over: Partial<ThreadSummary> = {}): CommentThread {
  return {
    id,
    anchor: { kind: 'position', x: 40, y: 40 },
    detached: false,
    status: 'open',
    resolvedBy: null,
    resolvedAt: null,
    author: comments[0]?.author ?? ANNA,
    firstCommentAt: '2026-12-18T10:00:00Z',
    commentCount: comments.length,
    createdAt: '2026-12-18T10:00:00Z',
    updatedAt: '2026-12-18T10:00:00Z',
    ...over,
    comments,
  }
}

export const MENTIONABLE: MentionablePerson[] = [
  { id: 31, displayName: 'Erika Muster' },
  { id: 32, displayName: 'Erik Beispiel' },
]

export function withThreads(next: typeof fetch, initial: CommentThread[], persons: MentionablePerson[] = MENTIONABLE): ThreadsBackend {
  const threads = new Map(initial.map((entry) => [entry.id, structuredClone(entry)]))
  const calls: ThreadsBackend['calls'] = []
  const json = (body: unknown, status = 200) => new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } })
  let counter = 100
  const summaryOf = (entry: CommentThread): ThreadSummary => {
    const { comments: _comments, ...summary } = entry
    return summary
  }
  const fetchFn = (async (input: RequestInfo | URL, init?: RequestInit) => {
    const url = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, 'http://localhost')
    const match = /^\/api\/v1\/diagrams\/[^/]+\/(threads|mentionable-persons)(?:\/([^/]+))?(?:\/(status|comments)(?:\/([^/]+)\/(edit|delete))?)?$/.exec(url.pathname)
    if (!match) return next(input, init)
    const method = (init?.method ?? 'GET').toUpperCase()
    const body = init?.body ? JSON.parse(String(init.body)) : undefined
    calls.push({ method, path: url.pathname + url.search, body })
    const [, resource, threadId, action, commentId, commentAction] = match
    if (resource === 'mentionable-persons') {
      const part = (url.searchParams.get('q') ?? '').toLowerCase()
      return json({ items: persons.filter((person) => person.displayName.toLowerCase().includes(part)) })
    }
    if (!threadId) {
      if (method === 'GET') return json({ items: [...threads.values()].map(summaryOf) })
      const created = thread(`t1000000-0000-4000-8000-${String(++counter).padStart(12, '0')}`, [comment(`c-${counter}`, body.text, ME)], { anchor: body.anchor })
      threads.set(created.id, created)
      return json(created, 201)
    }
    const found = threads.get(threadId)
    if (!found) return json({ type: 'urn:oea:problem:not-found', title: 'Not found', status: 404 }, 404)
    if (!action) return json(found)
    if (action === 'status') {
      found.status = body.status
      found.updatedAt = new Date().toISOString()
      return json(summaryOf(found))
    }
    if (!commentId) {
      const added = comment(`c-${++counter}`, body.text, ME)
      found.comments.push(added)
      found.commentCount += 1
      found.updatedAt = new Date().toISOString()
      return json(added, 201)
    }
    const target = found.comments.find((entry) => entry.id === commentId)
    if (!target) return json({ type: 'urn:oea:problem:not-found', title: 'Not found', status: 404 }, 404)
    if (commentAction === 'delete') {
      target.text = null
      target.deleted = true
      return new Response(null, { status: 204 })
    }
    target.text = body.text
    target.editedAt = new Date().toISOString()
    return json(target)
  }) as typeof fetch
  return { fetch: Object.assign(fetchFn, next) as typeof fetch, calls, threads }
}
