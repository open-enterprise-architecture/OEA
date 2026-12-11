import { describe, expect, it } from 'vitest'
import { CONTINUUM_LIMITS, fetchAnalysisPlateaus, fetchCoverage, fetchCoverageDetail, fetchDrift } from './continuum'

// the client of the conformance analysis (us-118-abb-coverage tasks 4.1): the query strings carry scope, filters, sort and cursor;
// a name part is cut to 100 characters; 400, 403 and 422 answers become typed rejections

function recorder(status = 200, body: unknown = { items: [], nextCursor: null }, problem = false) {
  const requests: string[] = []
  const fetchFn: typeof fetch = async (input) => {
    const url = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, 'http://fake')
    requests.push(url.pathname + url.search)
    return new Response(JSON.stringify(body), { status, headers: { 'Content-Type': problem ? 'application/problem+json' : 'application/json' } })
  }
  return { requests, fetchFn }
}

const params = (path: string | undefined) => Object.fromEntries(new URL(path ?? '', 'http://fake').searchParams)

describe('Client of the conformance analysis', () => {
  it('sends the default page size and nothing else for the whole repository', async () => {
    const { requests, fetchFn } = recorder()
    await fetchCoverage({}, fetchFn)
    expect(requests[0]).toBe('/api/v1/continuum/coverage?pageSize=50')
  })

  it('sends the plateau or the solution, the filters, the sort and the cursor of the coverage', async () => {
    const { requests, fetchFn } = recorder()
    await fetchCoverage({ plateauId: 'p-1', coverage: 'uncovered', q: 'iam', sort: 'gaps', cursor: 'abc', pageSize: 200 }, fetchFn)
    await fetchCoverage({ solutionId: 's-1' }, fetchFn)
    expect(params(requests[0])).toEqual({ plateauId: 'p-1', coverage: 'uncovered', q: 'iam', sort: 'gaps', cursor: 'abc', pageSize: '200' })
    expect(params(requests[1])).toEqual({ solutionId: 's-1', pageSize: '50' })
  })

  it('leaves the defaults of the coverage out of the query', async () => {
    const { requests, fetchFn } = recorder()
    await fetchCoverage({ coverage: 'all', sort: 'name', q: '' }, fetchFn)
    expect(params(requests[0])).toEqual({ pageSize: '50' })
  })

  it('sends only the plateau when both are given', async () => {
    const { requests, fetchFn } = recorder()
    await fetchCoverage({ plateauId: 'p-1', solutionId: 's-1' }, fetchFn)
    expect(params(requests[0])).toEqual({ plateauId: 'p-1', pageSize: '50' })
  })

  // the name part: 100 characters are sent as they are, a 101st is cut before sending
  it.each([
    { length: 99, sent: 99 },
    { length: 100, sent: 100 },
    { length: 101, sent: 100 },
    { length: 300, sent: 100 },
  ])('sends a name part of $length characters as $sent in the coverage and in the drift', async ({ length, sent }) => {
    const coverage = recorder()
    await fetchCoverage({ q: 'a'.repeat(length) }, coverage.fetchFn)
    expect(params(coverage.requests[0]).q).toHaveLength(sent)
    const drift = recorder()
    await fetchDrift({ q: 'a'.repeat(length) }, drift.fetchFn)
    expect(params(drift.requests[0]).q).toHaveLength(sent)
    expect(CONTINUUM_LIMITS.nameFilter).toBe(100)
  })

  it('sends the status, the name and the cursor of the drift and the scope of the detail', async () => {
    const drift = recorder()
    await fetchDrift({ solutionId: 's-1', status: 'prohibited', q: 'hr', cursor: 'c', pageSize: 200 }, drift.fetchFn)
    expect(params(drift.requests[0])).toEqual({ solutionId: 's-1', status: 'prohibited', q: 'hr', cursor: 'c', pageSize: '200' })
    const detail = recorder()
    await fetchCoverageDetail(802, { plateauId: 'p-1' }, detail.fetchFn)
    await fetchCoverageDetail(802, {}, detail.fetchFn)
    expect(detail.requests).toEqual(['/api/v1/continuum/coverage/802?plateauId=p-1', '/api/v1/continuum/coverage/802'])
  })

  it('lists the plateaus of the analysis', async () => {
    const { requests, fetchFn } = recorder(200, { items: [{ id: 'p-1', name: 'Target 2027', status: 'target' }] })
    expect(await fetchAnalysisPlateaus(fetchFn)).toEqual([{ id: 'p-1', name: 'Target 2027', status: 'target' }])
    expect(requests[0]).toBe('/api/v1/continuum/analysis/plateaus')
  })

  // the answer and the typed rejection
  it.each([
    { status: 400, invalidFields: ['plateauId', 'solutionId'] },
    { status: 403, invalidFields: [] },
    { status: 422, invalidFields: ['plateauId'] },
  ])('turns a $status answer into a rejection', async ({ status, invalidFields }) => {
    const { fetchFn } = recorder(status, { type: 'urn:oea:problem:validation-failed', title: 'No', status, invalidFields }, true)
    for (const outcome of [await fetchCoverage({}, fetchFn), await fetchDrift({}, fetchFn), await fetchCoverageDetail(1, {}, fetchFn)]) {
      expect(outcome.ok).toBe(false)
      if (!outcome.ok) {
        expect(outcome.rejection.status).toBe(status)
        expect(outcome.rejection.invalidFields).toEqual(invalidFields)
      }
    }
  })

  it('fails the list of the plateaus on an error answer', async () => {
    const { fetchFn } = recorder(403, { type: 'urn:oea:problem:forbidden', title: 'No', status: 403 }, true)
    await expect(fetchAnalysisPlateaus(fetchFn)).rejects.toThrow()
  })
})
