// The one HTTP client of the app, typed against the generated contract (issue #261, ADR-013): the path is a key of
// `paths`, the method one of its operations, and path and query parameters, request body and response body come from
// that operation. It sets headers, credentials, CSRF token, JSON handling and `If-Match` once.
import { currentCsrfToken } from './csrf'
import type { components, paths } from './generated/schema'
import { ifMatch } from './ifMatch'
import { readRejection, RequestRejected, type Rejection } from './problem'

export type Outcome<T> = { ok: true; value: T } | { ok: false; rejection: Rejection }

const BASE = '/api/v1'
const ACCEPT = 'application/json, application/problem+json'

/** The locales of the contract (`DocumentLocale`), the same four values as `Language` of `i18n/index.ts`. */
export type ContractLocale = components['schemas']['DocumentLocale']

export type Method = 'get' | 'post' | 'put' | 'patch' | 'delete'

/** The paths of the contract that have the method; a path without it has `put?: never`, i.e. `undefined`. */
export type PathsWith<M extends Method> = {
  [P in keyof paths]: [NonNullable<paths[P][M]>] extends [never] ? never : P
}[keyof paths]

type Op<P extends keyof paths, M extends Method> = NonNullable<paths[P][M]>

type Param<O, K extends string> = O extends { parameters: infer Ps } ? (K extends keyof Ps ? Ps[K] : never) : never

type PathOpt<O> = [NonNullable<Param<O, 'path'>>] extends [never]
  ? { path?: never }
  : { path: NonNullable<Param<O, 'path'>> }

type QueryOpt<O> = [NonNullable<Param<O, 'query'>>] extends [never]
  ? { query?: never }
  : undefined extends Param<O, 'query'>
    ? { query?: NonNullable<Param<O, 'query'>> }
    : { query: Param<O, 'query'> }

type BodyOf<O> = O extends { requestBody?: infer R }
  ? [NonNullable<R>] extends [never]
    ? never
    : NonNullable<R> extends { content: { 'application/json': infer B } }
      ? B
      : never
  : never

type BodyOpt<O> = [BodyOf<O>] extends [never]
  ? { body?: never }
  : O extends { requestBody: unknown }
    ? { body: BodyOf<O> }
    : { body?: BodyOf<O> }

interface CommonOptions {
  /** the version read before, sent as `If-Match` (ADR-052) */
  version?: number
  signal?: AbortSignal
  /** replaces the `Accept` header */
  accept?: string
  /** further headers, e.g. `If-None-Match` */
  headers?: Record<string, string>
  cache?: RequestCache
  /** a read without user input: sent as `OEA-Background: true`, so it does not extend the idle timeout (US-167) */
  background?: boolean
}

export type Options<O> = CommonOptions & PathOpt<O> & QueryOpt<O> & BodyOpt<O>

type Args<O> = {} extends Options<O> ? [options?: Options<O>] : [options: Options<O>]

type SuccessCode = 200 | 201 | 202 | 203 | 204 | 205 | 206

/** The JSON body of the 2xx responses of an operation; `undefined` for those without content. */
export type Value<O> = O extends { responses: infer R }
  ? {
      [K in Extract<keyof R, SuccessCode>]: R[K] extends { content: { 'application/json': infer J } } ? J : undefined
    }[Extract<keyof R, SuccessCode>]
  : never

interface RuntimeOptions extends CommonOptions {
  path?: Record<string, string | number>
  query?: Record<string, unknown>
  body?: unknown
}

function addQuery(params: URLSearchParams, key: string, value: unknown): void {
  if (value === undefined || value === null) {
    return
  }
  if (Array.isArray(value)) {
    value.forEach((item) => addQuery(params, key, item))
  } else if (typeof value === 'object') {
    Object.entries(value).forEach(([sub, item]) => addQuery(params, `${key}[${sub}]`, item))
  } else {
    params.append(key, String(value))
  }
}

function urlOf(path: string, options: RuntimeOptions): string {
  let url = BASE + path.replace(/\{([^}]+)\}/g, (_, name: string) => encodeURIComponent(String(options.path?.[name])))
  const params = new URLSearchParams()
  Object.entries(options.query ?? {}).forEach(([key, value]) => addQuery(params, key, value))
  const query = params.toString()
  if (query) {
    url += `?${query}`
  }
  return url
}

const WRITES = new Set(['POST', 'PUT', 'PATCH', 'DELETE'])

async function send(fetchFn: typeof fetch, method: Method, path: string, options: RuntimeOptions): Promise<Response> {
  const verb = method.toUpperCase()
  const headers: Record<string, string> = { Accept: options.accept ?? ACCEPT }
  const csrf = currentCsrfToken()
  if (WRITES.has(verb) && csrf) {
    headers['X-XSRF-TOKEN'] = csrf
  }
  if (options.version !== undefined) {
    headers['If-Match'] = ifMatch(options.version)
  }
  if (options.background) {
    headers['OEA-Background'] = 'true'
  }
  Object.assign(headers, options.headers)
  const init: RequestInit = { credentials: 'same-origin', headers }
  if (method !== 'get') {
    init.method = verb
  }
  if (options.body !== undefined) {
    headers['Content-Type'] = 'application/json'
    init.body = JSON.stringify(options.body)
  }
  if (options.signal) {
    init.signal = options.signal
  }
  if (options.cache) {
    init.cache = options.cache
  }
  // a plain function call: `obj.fetchFn(...)` with the global fetch throws "Illegal invocation" in browsers
  const call = fetchFn
  return call(urlOf(path, options), init)
}

async function request(fetchFn: typeof fetch, method: Method, path: string, options: RuntimeOptions): Promise<Outcome<never>> {
  const response = await send(fetchFn, method, path, options)
  if (response.status < 200 || response.status > 299) {
    return { ok: false, rejection: await readRejection(response) }
  }
  const text = await response.text()
  return { ok: true, value: (text === '' ? undefined : JSON.parse(text)) as never }
}

/** The value of a successful outcome; throws `RequestRejected` with the rejection otherwise. */
export function orThrow<T>(outcome: Outcome<T>): T {
  if (!outcome.ok) {
    throw new RequestRejected(outcome.rejection)
  }
  return outcome.value
}

function verb<M extends Method>(fetchFn: typeof fetch, method: M) {
  return <P extends PathsWith<M>>(path: P, ...args: Args<Op<P, M>>): Promise<Outcome<Value<Op<P, M>>>> =>
    request(fetchFn, method, path, (args[0] ?? {}) as RuntimeOptions) as Promise<Outcome<Value<Op<P, M>>>>
}

/** A client over a fetch function; every module takes the function as its injectable `fetchFn`. */
export function api(fetchFn: typeof fetch = fetch) {
  return {
    get: verb(fetchFn, 'get'),
    post: verb(fetchFn, 'post'),
    put: verb(fetchFn, 'put'),
    patch: verb(fetchFn, 'patch'),
    delete: verb(fetchFn, 'delete'),
    /** The unread `Response`, for callers that read headers or non-JSON bodies. */
    raw<M extends Method, P extends PathsWith<M>>(method: M, path: P, ...args: Args<Op<P, M>>): Promise<Response> {
      return send(fetchFn, method, path, (args[0] ?? {}) as RuntimeOptions)
    },
  }
}
