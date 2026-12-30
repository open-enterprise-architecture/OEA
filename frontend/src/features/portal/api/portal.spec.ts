import { describe, expect, it } from 'vitest'
import { exportPortalCatalog } from './portal'

// spec portal/portal-catalogs "Export of a shared catalog" (US-181)
describe('exportPortalCatalog', () => {
  function fetchOf(status: number, recorded: string[] = [], headers: Record<string, string> = {}): typeof fetch {
    return async (input) => {
      recorded.push(typeof input === 'string' ? input : input instanceof URL ? input.pathname + input.search : input.url)
      return new Response(status === 200 ? 'a\r\n' : JSON.stringify({ type: 'urn:oea:problem:not-found', status }), {
        status,
        headers: { 'Content-Type': status === 200 ? 'text/csv' : 'application/problem+json', ...headers },
      })
    }
  }

  it('sends the sort and the language and returns the file', async () => {
    const recorded: string[] = []
    const outcome = await exportPortalCatalog('c-1', { sort: { column: 'name', direction: 'asc' }, locale: 'de' }, fetchOf(200, recorded, { 'Content-Disposition': 'attachment; filename="inventar.csv"' }))
    expect(recorded).toEqual(['/api/v1/portal/catalogs/c-1/export?sort=name%3Aasc&locale=de'])
    expect(outcome.ok && outcome.value).toMatchObject({ filename: 'inventar.csv', truncated: false })
  })

  it('sends only the language without a sort', async () => {
    const recorded: string[] = []
    await exportPortalCatalog('c-1', { locale: 'en' }, fetchOf(200, recorded))
    expect(recorded).toEqual(['/api/v1/portal/catalogs/c-1/export?locale=en'])
  })

  it('reports 404 for a personal or unknown catalog', async () => {
    expect(await exportPortalCatalog('c-1', { locale: 'en' }, fetchOf(404))).toMatchObject({ ok: false, rejection: { status: 404 } })
  })
})
