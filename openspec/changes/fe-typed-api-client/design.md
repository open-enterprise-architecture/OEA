# Design

## Context

- `openapi-typescript` generates `src/api/generated/schema.d.ts` (`npm run generate:api`) with `paths`, `operations` and `components`; CI checks that it is current.
- The modules call `fetchFn(url, init)` with a hand-written URL. Every exported function takes an optional `fetchFn: typeof fetch = fetch`; pages and stories pass fake functions that read `url` as a string and `init` for method, headers and body. More than 200 stories and specs rely on this shape.
- Shared today: `problem.ts` (`readRejection`, `RequestRejected`, `Rejection`), `ifMatch.ts` (`ifMatch`, `etagVersion`, `isStale`) and `session.ts` (`currentCsrfToken`). The CSRF header is set in 34 places.

## Goals / Non-Goals

**Goals:** every request goes through one client typed against the contract paths; the CSRF header, credentials, JSON handling, `If-Match` and the problem handling exist once.

**Non-Goals:** no change of requests, results, rejections, signatures of exported functions or of pages and stories; no moving of files (`fe-feature-folders`); no change of the contract.

## Decisions

### D1 Own typed client instead of `openapi-fetch`

`client.ts` exposes `api(fetchFn)` returning `get`, `post`, `put`, `patch` and `delete`. Each takes a path that is a key of `paths` having that method, and an options object whose `path`, `query`, `body`, `version` and `signal` members are typed from the operation:

```ts
const solution = await api(fetchFn).get('/solutions/{id}', { path: { id } })
await api(fetchFn).put('/plateaus/{id}', { path: { id }, body, version })
```

The base `/api/v1` is prepended; path parameters are encoded with `encodeURIComponent`; query parameters that are `undefined` are left out, arrays are repeated (`?a=1&a=2`) as the modules do today. The result type is the JSON body of the first 2xx response of the operation; `void` for 204. A variant `raw` returns the `Response` for the few callers that read headers (`etagVersion`), binary bodies (rendering, exports) or event streams.

Rationale: `openapi-fetch` calls `fetch` with a `Request` object; the fake functions of the stories and specs read the URL as a string and `init` as an object, so every fake (200+) would change, and a relative `Request` URL fails outside a browser. An own client keeps `fetch(url, init)` and costs about 150 lines on top of the generated types, with no new dependency.

Alternative considered: `openapi-fetch` with an adapter that turns the `Request` back into `(url, init)` for fakes. Rejected: the adapter would have to read the body stream, and the app would depend on a library for what is a small typed URL builder.

### D2 What the client does once

- `Accept: application/json, application/problem+json`, `credentials: 'same-origin'`.
- On `POST`, `PUT`, `PATCH`, `DELETE`: the CSRF header from `currentCsrfToken()` when one is known, exactly as the modules set it today.
- A `body` is sent as JSON with `Content-Type: application/json`; `FormData` and `Blob` bodies are passed through unchanged.
- `version` sets `If-Match: ifMatch(version)`.
- A non-2xx answer throws `RequestRejected(await readRejection(response))`.

Where a module today differs from this (a different `Accept`, no CSRF header on a specific call, a special status treated as success such as 404 meaning "none"), the module keeps that behavior through an option of the client (`accept`, `okStatuses`) or uses `raw`; the engineer lists each such case in the PR. No request may change.

### D3 Module migration

Every exported function of the 33 modules keeps its name, parameters, return type and default `fetchFn`, and builds its request with the client. Local `read()`/`write()` helpers, `JSON_HEADERS` constants and CSRF code are removed. Types keep coming from `components['schemas']`. `session.ts` keeps its login and session calls; it uses the client where the call is a contract operation.

### D4 Type test

`src/api/client.types.spec.ts` (run by `vue-tsc`, not by vitest at runtime) with `// @ts-expect-error` lines: an unknown path, a method the path does not have, a missing path parameter, a misspelled query parameter, a body of the wrong schema. Each line must fail to compile, so the test fails if the client stops checking.

## Data Model

No impact.

## Risks / Trade-offs

- A migrated function could send a slightly different request (header order is irrelevant, but a missing CSRF header or a changed query encoding is not) → the existing module specs and story tests assert URLs, methods and bodies and must pass unchanged; `client.spec.ts` fixes the request the client builds.
- The type mapping of `openapi-typescript` for operations without a 2xx JSON body → covered by `raw` and by the type test.
