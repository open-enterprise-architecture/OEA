import { describe, expect, it } from 'vitest'
import { hasPackageExtension, importShippedPackage, importUploadedPackage, listContinuumPackages, previewShippedPackage, previewUploadedPackage } from './packages'

// the client of the content packages (us-112-continuum-content-import task 4.1): the multipart body, the path, and the rejections
// 413, 422 with errors and truncated, 422 UNSUPPORTED_FILE_TYPE, 422 PACKAGE_UPDATE_NOT_ALLOWED and 409

interface Recorded {
  method: string
  path: string
  body: unknown
  contentType: string | null
}

function recorder(status = 200, body: unknown = {}, problem = false) {
  const requests: Recorded[] = []
  const fetchFn: typeof fetch = async (input, init) => {
    const url = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, 'http://fake')
    const headers = new Headers(init?.headers)
    requests.push({
      method: init?.method ?? 'GET',
      path: url.pathname,
      body: typeof init?.body === 'string' ? JSON.parse(init.body) : init?.body,
      contentType: headers.get('Content-Type'),
    })
    return new Response(JSON.stringify(body), { status, headers: { 'Content-Type': problem ? 'application/problem+json' : 'application/json' } })
  }
  return { requests, fetchFn }
}

const FILE = new File(['{"a":1}'], 'package.json', { type: 'application/json' })

describe('Client of the content packages', () => {
  it('lists, previews and imports a shipped package with the chosen IDs', async () => {
    const { requests, fetchFn } = recorder(200, [])
    await listContinuumPackages(fetchFn)
    await previewShippedPackage('oea-trm', fetchFn)
    await importShippedPackage('oea-trm', ['a', 'b'], fetchFn)
    expect(requests.map((request) => `${request.method} ${request.path}`)).toEqual([
      'GET /api/v1/continuum/packages',
      'GET /api/v1/continuum/packages/oea-trm/preview',
      'POST /api/v1/continuum/packages/oea-trm/import',
    ])
    expect(requests[2]?.body).toEqual({ update: ['a', 'b'] })
  })

  it('sends the file of an upload as multipart without its own content type', async () => {
    const { requests, fetchFn } = recorder(200, {})
    await previewUploadedPackage(FILE, fetchFn)
    await importUploadedPackage(FILE, ['x'], fetchFn)
    expect(requests[0]?.path).toBe('/api/v1/continuum/packages/preview')
    expect(requests[0]?.contentType).toBeNull()
    const preview = requests[0]?.body as FormData
    expect((preview.get('file') as File).name).toBe('package.json')
    expect(preview.has('update')).toBe(false)
    const imported = requests[1]?.body as FormData
    expect(requests[1]?.path).toBe('/api/v1/continuum/packages/import')
    expect(await (imported.get('update') as Blob).text()).toBe('["x"]')
  })

  it('maps 422 invalid-package with the errors with line and truncated', async () => {
    const problem = { type: 'urn:oea:problem:invalid-package', errors: [{ line: 7, field: '/elements/0/name', code: 'REQUIRED', message: 'missing' }], truncated: true }
    const outcome = await previewUploadedPackage(FILE, recorder(422, problem, true).fetchFn)
    expect(outcome.ok).toBe(false)
    if (!outcome.ok) {
      expect(outcome.rejection.status).toBe(422)
      expect(outcome.rejection.problemType).toBe('invalid-package')
      expect(outcome.rejection.errors).toEqual(problem.errors)
      expect(outcome.rejection.truncated).toBe(true)
    }
  })

  it.each([
    [413, 'package-too-large'],
    [409, 'conflict'],
  ])('maps %i to %s', async (status, type) => {
    const outcome = await importUploadedPackage(FILE, [], recorder(status, { type: `urn:oea:problem:${type}` }, true).fetchFn)
    expect(outcome.ok).toBe(false)
    if (!outcome.ok) {
      expect(outcome.rejection.status).toBe(status)
      expect(outcome.rejection.problemType).toBe(type)
    }
  })

  it.each(['UNSUPPORTED_FILE_TYPE', 'PACKAGE_UPDATE_NOT_ALLOWED'])('keeps the code %s of a 422', async (code) => {
    const problem = { type: 'urn:oea:problem:invalid-package', errors: [{ field: 'file', code, message: 'm' }], truncated: false }
    const outcome = await importShippedPackage('oea-trm', [], recorder(422, problem, true).fetchFn)
    expect(!outcome.ok && outcome.rejection.errors?.[0]?.code).toBe(code)
  })

  it.each([
    ['a.json', true],
    ['a.YAML', true],
    ['a.yml', true],
    ['a.txt', false],
    ['a.json.txt', false],
    ['json', false],
  ])('accepts the file %s: %s', (name, accepted) => {
    expect(hasPackageExtension(name)).toBe(accepted)
  })
})
