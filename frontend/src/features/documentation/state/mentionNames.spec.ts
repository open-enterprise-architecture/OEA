import { describe, expect, it } from 'vitest'
import type { EntityNameQuery } from '../../../shared/api/entityDetails'
import { mentionBatches, useMentionNames } from './mentionNames'

// spec repository/entity-details "Entity names by ID" and repository/documentation-rendering "Entity mentions" (design D3 and D4
// of us-073-entity-mentions): the batches of 200 IDs, the state of a solution and the failed request
const DELTA = '0b9f1a52-6d2e-4c1e-9a53-5b6f3c2d7e81'
const mention = (id: number) => `[[E#entity:${id}]]`
const keys = (count: number) => Array.from({ length: count }, (_value, index) => `entity:${index + 1}`)

function names(answer: (body: EntityNameQuery) => { status?: number; entities?: { id: number; name: string }[]; deltas?: { deltaId: string; name: string; entityId: number | null }[] }) {
  const requests: EntityNameQuery[] = []
  const fetchFn = (async (_input: RequestInfo | URL, init?: RequestInit) => {
    const body = JSON.parse(String(init?.body)) as EntityNameQuery
    requests.push(body)
    const result = answer(body)
    return new Response(JSON.stringify({ entities: result.entities ?? [], deltas: result.deltas ?? [] }), {
      status: result.status ?? 200,
      headers: { 'Content-Type': (result.status ?? 200) >= 400 ? 'application/problem+json' : 'application/json' },
    })
  }) as typeof fetch
  return { requests, fetchFn }
}

describe('mentionBatches', () => {
  it.each([
    [1, [1]],
    [200, [200]],
    [201, [200, 1]],
    [400, [200, 200]],
    [401, [200, 200, 1]],
  ])('%i IDs are sent in batches of %j', (count, sizes) => {
    expect(mentionBatches(keys(count)).map((batch) => (batch.ids?.length ?? 0) + (batch.deltaIds?.length ?? 0))).toEqual(sizes)
  })

  it('splits entity and delta IDs and adds the solution', () => {
    expect(mentionBatches(['entity:3', `delta:${DELTA}`], 'solution-1')).toEqual([{ ids: [3], deltaIds: [DELTA], solutionId: 'solution-1' }])
    expect(mentionBatches(['entity:3'])).toEqual([{ ids: [3], deltaIds: [] }])
  })
})

// design D3 of us-071-portal-entity-documentation: the portal passes its own operation, which never gets a solution
describe('useMentionNames with another operation', () => {
  it('asks the given resolver instead of the work-area operation', async () => {
    const asked: EntityNameQuery[] = []
    const resolver = useMentionNames({
      solutionId: () => undefined,
      resolver: async (query) => {
        asked.push(query)
        return { ok: true, value: { entities: [{ id: 7, name: 'PostgreSQL' }], deltas: [] } }
      },
    })
    await resolver.request([mention(7), mention(9)])
    expect(asked).toEqual([{ ids: [7, 9], deltaIds: [] }])
    expect(resolver.resolve('entity:7')).toEqual({ status: 'resolved', name: 'PostgreSQL', entityId: 7, deltaId: null })
    expect(resolver.resolve('entity:9')).toEqual({ status: 'deleted' })
  })
})

describe('useMentionNames', () => {
  it('resolves the distinct IDs of the texts in one request and marks the left-out ones deleted', async () => {
    const { requests, fetchFn } = names(() => ({ entities: [{ id: 7, name: 'CRM-System' }] }))
    const resolver = useMentionNames({ solutionId: () => undefined, fetchFn })
    await resolver.request([`${mention(7)} ${mention(7)} ${mention(9)}`, `[[D#delta:${DELTA.toUpperCase()}]]`])
    expect(requests).toEqual([{ ids: [7, 9], deltaIds: [DELTA.toLowerCase()] }])
    expect(resolver.resolve('entity:7')).toEqual({ status: 'resolved', name: 'CRM-System', entityId: 7, deltaId: null })
    expect(resolver.resolve('entity:9')).toEqual({ status: 'deleted' })
    expect(resolver.resolve(`delta:${DELTA}`)).toEqual({ status: 'deleted' })
    expect(resolver.resolve('entity:11')).toEqual({ status: 'pending' })
  })

  it.each([
    [200, 1],
    [201, 2],
  ])('%i distinct IDs send %i request(s)', async (count, requests) => {
    const answered = names(() => ({}))
    const resolver = useMentionNames({ solutionId: () => undefined, fetchFn: answered.fetchFn })
    await resolver.request([Array.from({ length: count }, (_value, index) => mention(index + 1)).join(' ')])
    expect(answered.requests).toHaveLength(requests)
  })

  it('asks for an ID only once', async () => {
    const { requests, fetchFn } = names(() => ({ entities: [{ id: 7, name: 'A' }] }))
    const resolver = useMentionNames({ solutionId: () => undefined, fetchFn })
    await resolver.request([mention(7)])
    await resolver.request([`${mention(7)} ${mention(8)}`])
    await resolver.request([mention(7)])
    expect(requests.map((body) => body.ids)).toEqual([[7], [8]])
  })

  it('resolves a proposed entity that went live to its entity and one that has not to its delta', async () => {
    const other = '11111111-2222-4333-8444-555555555555'
    const { fetchFn } = names(() => ({ deltas: [{ deltaId: DELTA, name: 'Portal', entityId: 12 }, { deltaId: other, name: 'Backend', entityId: null }] }))
    const resolver = useMentionNames({ solutionId: () => 'solution-1', fetchFn })
    await resolver.request([`[[A#delta:${DELTA}]] [[B#delta:${other}]]`])
    expect(resolver.resolve(`delta:${DELTA}`)).toEqual({ status: 'resolved', name: 'Portal', entityId: 12, deltaId: null })
    expect(resolver.resolve(`delta:${other}`)).toEqual({ status: 'resolved', name: 'Backend', entityId: null, deltaId: other })
  })

  it('sends the solution and starts again when the state shown changes', async () => {
    let solution: string | undefined = 'solution-1'
    const { requests, fetchFn } = names((body) => ({ entities: [{ id: 7, name: body.solutionId ? 'CRM Cloud' : 'CRM-System' }] }))
    const resolver = useMentionNames({ solutionId: () => solution, fetchFn })
    await resolver.request([mention(7)])
    expect(resolver.resolve('entity:7')).toMatchObject({ name: 'CRM Cloud' })
    solution = undefined
    await resolver.request([mention(7)])
    expect(requests.map((body) => body.solutionId)).toEqual(['solution-1', undefined])
    expect(resolver.resolve('entity:7')).toMatchObject({ name: 'CRM-System' })
  })

  it('keeps a mention pending when the request fails and asks again with the next text', async () => {
    let status = 500
    const { requests, fetchFn } = names(() => ({ status, entities: [{ id: 7, name: 'CRM-System' }] }))
    const resolver = useMentionNames({ solutionId: () => undefined, fetchFn })
    await resolver.request([mention(7)])
    expect(resolver.resolve('entity:7')).toEqual({ status: 'pending' })
    expect(resolver.failed.value).toBe(true)
    status = 200
    await resolver.request([mention(7)])
    expect(requests).toHaveLength(2)
    expect(resolver.resolve('entity:7')).toMatchObject({ status: 'resolved' })
  })

  it('treats a network failure like a failed request', async () => {
    const fetchFn = (async () => {
      throw new TypeError('offline')
    }) as typeof fetch
    const resolver = useMentionNames({ solutionId: () => undefined, fetchFn })
    await expect(resolver.request([mention(7)])).resolves.toBeUndefined()
    expect(resolver.resolve('entity:7')).toEqual({ status: 'pending' })
  })

  it('sends no request for a text without a mention', async () => {
    const { requests, fetchFn } = names(() => ({}))
    const resolver = useMentionNames({ solutionId: () => undefined, fetchFn })
    await resolver.request(['plain text', '[[A#entity:0]]', ''])
    expect(requests).toEqual([])
  })
})
