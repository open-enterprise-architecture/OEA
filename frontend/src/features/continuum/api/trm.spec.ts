import { describe, expect, it } from 'vitest'
import { createTrmCategory, getTrmCategory, listTrmCategories, TRM_LIMITS, updateTrmCategory } from './trm'

// the client of the Technical Reference Model (us-115-trm-categories task 4.1): path and query parameters, the version as
// `If-Match`, the answers of the reads with their missing parts, and the rejections 412, 422 with a field and 422
// CONTINUUM_MODEL_INCOMPLETE as typed rejections

interface Recorded {
  method: string
  path: string
  ifMatch: string | null
  body: unknown
}

function recorder(status = 200, body: unknown = {}, problem = false) {
  const requests: Recorded[] = []
  const fetchFn: typeof fetch = async (input, init) => {
    const url = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, 'http://fake')
    const headers = new Headers(init?.headers)
    requests.push({
      method: init?.method ?? 'GET',
      path: url.pathname + url.search,
      ifMatch: headers.get('If-Match'),
      body: typeof init?.body === 'string' ? JSON.parse(init.body) : undefined,
    })
    return new Response(JSON.stringify(body), { status, headers: { 'Content-Type': problem ? 'application/problem+json' : 'application/json' } })
  }
  return { requests, fetchFn }
}

const UPDATE = { name: 'Database', description: '', evaluationCriteria: '', preferredStandardId: null, acceptedAlternativeIds: [], deprecatedOptionIds: [] }

describe('Client of the Technical Reference Model', () => {
  it('lists with the default interval of twelve months and with the chosen one', async () => {
    const { requests, fetchFn } = recorder(200, { items: [], truncated: false, missingParts: [] })
    await listTrmCategories(undefined, fetchFn)
    await listTrmCategories(6, fetchFn)
    expect(requests.map((request) => request.path)).toEqual(['/api/v1/continuum/trm?staleMonths=12', '/api/v1/continuum/trm?staleMonths=6'])
    expect(TRM_LIMITS.reviewMonths).toEqual([6, 12, 24])
  })

  it('returns the tree with its missing parts and truncation', async () => {
    const tree = { items: [], truncated: true, missingParts: ['trmCategory'] }
    const outcome = await listTrmCategories(12, recorder(200, tree).fetchFn)
    expect(outcome).toEqual({ ok: true, value: tree })
  })

  it('reads one category by its ID', async () => {
    const { requests, fetchFn } = recorder(200, { entityId: 7 })
    await getTrmCategory(7, fetchFn)
    expect(requests[0]).toMatchObject({ method: 'GET', path: '/api/v1/continuum/trm/7' })
  })

  it('creates a category with the body as given', async () => {
    const { requests, fetchFn } = recorder(201, { entityId: 8 })
    await createTrmCategory({ name: 'Cache', parentEntityId: 7 }, fetchFn)
    expect(requests[0]).toMatchObject({ method: 'POST', path: '/api/v1/continuum/trm', body: { name: 'Cache', parentEntityId: 7 } })
  })

  it('saves with the version read as If-Match', async () => {
    const { requests, fetchFn } = recorder(200, { entityId: 7 })
    await updateTrmCategory(7, 3, UPDATE, fetchFn)
    expect(requests[0]).toMatchObject({ method: 'PUT', path: '/api/v1/continuum/trm/7', ifMatch: '"3"', body: UPDATE })
  })

  it('maps 412 to a stale-version rejection with the current version', async () => {
    const outcome = await updateTrmCategory(7, 3, UPDATE, recorder(412, { type: 'urn:oea:problem:stale-version', status: 412, currentVersion: 5 }, true).fetchFn)
    expect(outcome).toMatchObject({ ok: false, rejection: { status: 412, problemType: 'stale-version', currentVersion: 5 } })
  })

  it('maps 422 to the fields and their messages', async () => {
    const problem = {
      type: 'urn:oea:problem:validation-failed',
      status: 422,
      invalidFields: ['acceptedAlternativeIds'],
      errors: [{ field: 'acceptedAlternativeIds', message: 'Not an SBB', code: 'TARGET_NOT_ALLOWED' }],
    }
    const outcome = await updateTrmCategory(7, 3, UPDATE, recorder(422, problem, true).fetchFn)
    expect(outcome).toMatchObject({ ok: false, rejection: { status: 422, invalidFields: ['acceptedAlternativeIds'], errors: [{ field: 'acceptedAlternativeIds' }] } })
  })

  it('maps 422 CONTINUUM_MODEL_INCOMPLETE with the part it names', async () => {
    const problem = {
      type: 'urn:oea:problem:validation-failed',
      status: 422,
      invalidFields: ['lastReviewed'],
      errors: [{ field: 'lastReviewed', message: 'The part is unset', code: 'CONTINUUM_MODEL_INCOMPLETE' }],
    }
    const outcome = await createTrmCategory({ name: 'Cache' }, recorder(422, problem, true).fetchFn)
    expect(outcome).toMatchObject({ ok: false, rejection: { status: 422, invalidFields: ['lastReviewed'] } })
  })
})
