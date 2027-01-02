import { DOMAIN_RULE, DOMAINS } from './catalogs'

// A mandatory connection for the tests and stories of the panels (US-069).

/** The rule as the server names it in `missingMandatory`. */
export const DOMAIN_LABEL = 'Belongs To → Domain'

/** Lays the rule over a fake backend: the type names it, the details lack it until the connection is written. */
export function withDomainRule(inner: typeof fetch, state: { connected: boolean; posts: unknown[]; reject?: { status: number; message?: string } }): typeof fetch {
  const json = (body: unknown, status = 200) => new Response(JSON.stringify(body), { status, headers: { 'Content-Type': status >= 400 ? 'application/problem+json' : 'application/json' } })
  return (async (input: RequestInfo | URL, init?: RequestInit) => {
    const url = new URL(String(input instanceof Request ? input.url : input), 'http://oea.test')
    if (url.pathname === '/api/v1/connections') {
      state.posts.push(JSON.parse(String(init?.body)))
      if (state.reject) return json({ type: 'urn:oea:problem:validation-failed', title: 'x', status: state.reject.status, errors: state.reject.message ? [{ field: 'targetId', message: state.reject.message }] : undefined }, state.reject.status)
      state.connected = true
      return json({ id: 7001, version: 1 }, 201)
    }
    if (url.searchParams.has('mandatoryConnectionId')) {
      return json({ items: DOMAINS.map((domain) => ({ ...domain, metatype: DOMAIN_RULE.otherMetatype, childCount: 0, parentEntityId: null })), page: { page: 0, pageSize: 50, totalElements: 2, totalPages: 1 } })
    }
    const answer = await inner(input, init)
    if (/\/metamodel\/metatypes\/[^/]+$/.test(url.pathname)) return json({ ...(answer.ok ? await answer.json() : { propertyMappings: [] }), mandatoryConnections: [DOMAIN_RULE] })
    if (/\/entities\/\d+\/details$|\/views\/diagrams\/[^/]+\/entities\/\d+$|\/entity-details$/.test(url.pathname) && answer.ok) {
      const details = (await answer.json()) as { missingMandatory: string[] }
      return json({ ...details, ...(state.connected ? {} : { missingMandatory: [...details.missingMandatory, DOMAIN_LABEL], missingConnections: [DOMAIN_RULE.id] }) })
    }
    return answer
  }) as typeof fetch
}
