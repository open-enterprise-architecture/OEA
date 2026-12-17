/** A fetch that records the requests and answers every one with the same status and body (api module specs). */
export interface Recorded {
  method: string
  path: string
  query: URLSearchParams
  body: unknown
  headers: Headers
}

export function recorder(status = 200, body: unknown = {}, problem = false) {
  const requests: Recorded[] = []
  const fetchFn: typeof fetch = async (input, init) => {
    const url = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, 'http://fake')
    requests.push({
      method: init?.method ?? 'GET',
      path: url.pathname,
      query: url.searchParams,
      body: typeof init?.body === 'string' ? JSON.parse(init.body) : init?.body,
      headers: new Headers(init?.headers),
    })
    const empty = status === 204
    return new Response(empty ? null : JSON.stringify(body), {
      status,
      headers: { 'Content-Type': problem ? 'application/problem+json' : 'application/json' },
    })
  }
  return { requests, fetchFn }
}

export const problemBody = (status: number, type: string, extra: object = {}) => ({ type: `urn:oea:problem:${type}`, title: type, status, ...extra })
