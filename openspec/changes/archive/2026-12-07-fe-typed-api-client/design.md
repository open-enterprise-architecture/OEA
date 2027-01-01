# Design

## Context

- `openapi-typescript` 7 generates `src/api/generated/schema.d.ts` (`npm run generate:api`) with `paths`, `operations` and `components` ([ADR-013](../../../../adrs/ADR-013-api-style.md)). The file is not committed (`.gitignore`); the `pre*` scripts of `type-check`, `test`, `test:stories` and `build` regenerate it, so CI always types against the current contract.
- `frontend/src/api/` holds 31 modules (255 exported functions); 26 of them send requests (about 125 `fetchFn(` call sites), the others are helpers without requests (`problem.ts`, `ifMatch.ts`, `cursors.ts`, `documentationAdapter.ts`, `passkey.ts`, which calls `session.ts`). Many modules already funnel their requests through a local `read()`/`write()`/`send()`/`headers()` helper, so the call sites to touch are far fewer than the exported functions.
- Every exported function takes an optional `fetchFn: typeof fetch = fetch`. About 120 spec and story files and 23 helpers in `src/test/` pass fakes. They read the URL as a string (`routedFetch` in `src/test/fetch.ts` keys its routes by the full path **including the query string**), `init.headers` as a plain `Record<string, string>` (about 20 assertions on `If-Match` and `X-XSRF-TOKEN`), `init.body` as a JSON string (57 `JSON.parse(...body)` sites) and `init.credentials`. 17 assertions compare a returned outcome with `toEqual({ ok: … })`.
- Shared today: `problem.ts` (`readRejection`, `RequestRejected`, `Rejection`), `ifMatch.ts` (`ifMatch`, `etagVersion`, `isStale`) and `session.ts` (`currentCsrfToken`, `Outcome`). The CSRF header is set in 34 places.
- Every URL the modules build is a path of the contract (checked against the generated `paths`); no module calls a path outside the contract. `oidcLoginUrl` in `session.ts` builds a navigation URL, not a request, and stays as it is.
- No module uses multipart, CSV or the event stream (`/events/stream`); none uses `PATCH` except `renameFolder` (navigation).

## Goals / Non-Goals

**Goals:** every request of `src/api/` goes through one client typed against the contract paths; the CSRF header, credentials, JSON handling, `If-Match` and the problem handling exist once.

**Non-Goals:** no change of results, rejections, signatures of exported functions or of pages and stories; no moving of files (`fe-feature-folders`); no change of the contract. Requests stay the same except for the normalizations listed in D2.

## Decisions

### D1 Own typed client instead of `openapi-fetch`

`client.ts` exposes `api(fetchFn)` returning `get`, `post`, `put`, `patch`, `delete` and `raw`. Each takes a path that is a key of `paths` having that method, and an options object whose `path`, `query`, `body`, `version` and `signal` members are typed from the operation:

```ts
const result = await api(fetchFn).get('/solutions/{id}', { path: { id } })          // Outcome<Solution>
await api(fetchFn).put('/plateaus/{id}', { path: { id }, body, version })
```

Rationale: `openapi-fetch` builds a `Request` and calls `fetch(request)` without a second argument. The fakes read the URL as a string and `init` as an object, so every fake that inspects headers or the body (see Context) would change, and `new Request('/api/v1/…')` throws in the unit tests (jsdom on Node uses the `Request` of undici, which has no base URL). An own client keeps `fetchFn(url, init)` and costs about 150 lines on top of the generated types, with no new dependency.

Alternative considered: `openapi-fetch` with an adapter that turns the `Request` back into `(url, init)` for fakes. Rejected: the adapter would have to read the body stream back into a string, and the app would depend on a library for what is a small typed URL builder.

Type-level notes for the implementation (`openapi-typescript` 7 output):

- A path entry has `parameters` and the keys `get`, `put`, `post`, `delete`, `options`, `head`, `patch`, `trace`; a method the path does not have is `put?: never`, which reads as `undefined`. The method filter must test `[NonNullable<paths[P][M]>] extends [never]` (non-distributive) to drop those paths.
- `parameters.path` is `path?: never` for paths without parameters and a required object otherwise; the same for `query` (`query?: never` or `query?: {...}`). `requestBody` is `requestBody?: never`, `requestBody: {...}` or `requestBody?: {...}` with `content['application/json']`. Map each to a forbidden, required or optional member of the options.
- Path parameter names are those of the contract, not the module's variable names (e.g. `/entities/{id}/undelete` while the module calls it `entityId`; some are `integer` → `number`).
- The value type is the union of the `content['application/json']` of the 2xx responses (`200`, `201`; some are `components['responses'][…]` references, so infer `content` structurally); `undefined` when the 2xx response has no content (`204`, `content?: never`). Operations whose 2xx is not JSON (`image/svg+xml` of `POST /rendering/plantuml`) are called with `raw`.
- Query parameters may be objects (`joinMode` of `GET /catalogs/{id}/query` is `style: deepObject` → `{ [joinId]: JoinMode }`), arrays (`filter`, `decision`), booleans and numbers.
- `/auth/oidc/callback` has no 2xx response (generator warning); it is never called by the client.
- Call `fetchFn` as a plain function (`const send = fetchFn; send(url, init)`), never as a method of an object: `obj.fetchFn(url)` with the global `fetch` throws "Illegal invocation" in browsers.

### D2 What the client does once

- URL: `/api/v1` + the path with each path parameter `encodeURIComponent(String(value))`; the query is built with `URLSearchParams` in the key order of the `query` object: `undefined` and `null` are left out, arrays are repeated (`?filter=a&filter=b`, empty array → nothing), objects become `key[sub]=value` (deepObject), booleans and numbers are stringified, an empty string and `0` are kept. Which values a function leaves out (blank `q`, page `0`, `includeDeleted` false, `filterMode` `and`) stays the module's decision: it passes `undefined` for them, so the query strings stay byte-identical, including their order.
- `init` is a plain object: `method` (omitted for `GET`, as today), `credentials: 'same-origin'`, `headers` as a plain `Record<string, string>` with the keys `Accept`, `Content-Type`, `If-Match`, `X-XSRF-TOKEN` spelled exactly so, `body` as a JSON string, and `signal` and `cache` only when given.
- `Accept: application/json, application/problem+json`; the option `accept` overrides it (only `renderPlantuml`: `image/svg+xml, application/problem+json`).
- On `POST`, `PUT`, `PATCH`, `DELETE`: `X-XSRF-TOKEN` from `currentCsrfToken()` when one is known.
- A `body` is sent as `JSON.stringify(body)` with `Content-Type: application/json`; without a body neither is sent.
- `version` sets `If-Match: ifMatch(version)`; the option `headers` adds further headers (only `If-None-Match` of `fetchLabels`).
- Result: `get` … `delete` return `Promise<Outcome<T>>` with exactly `{ ok: true, value }` or `{ ok: false, rejection }` and no further members (the `toEqual` assertions). Any 2xx is success; the body is read as text, empty → `undefined`, else `JSON.parse`. A non-2xx answer is `{ ok: false, rejection: await readRejection(response) }`. A network error (rejected `fetchFn`) propagates unchanged.
- `orThrow(outcome)` returns the value or throws `RequestRejected(rejection)`; the throwing modules use it.
- `raw(method, path, options)` returns the `Response` unread, with the same URL, headers and init, for the callers that read headers or non-JSON bodies.

`Outcome` moves from `session.ts` to `client.ts`; the CSRF token store (`currentCsrfToken`, set by the login and `fetchMe`) moves to `csrf.ts`. `session.ts` re-exports both, so no importer changes and `client.ts` does not import `session.ts` (no import cycle).

**Normalizations** (the only request differences; wire-equivalent or contract-conforming, listed in the PR):

| Where | Today | After |
|---|---|---|
| `fetchHealth`, `fetchSetupRequired`, `completeSetup`, `fetchLoginProviders` | no `credentials` | `credentials: 'same-origin'` (the default of `fetch`, so the same on the wire) |
| `fetchHealth`, `fetchSetupRequired`, `fetchLoginProviders`, `fetchMe`, `listOwnSecondFactors`, `fetchLabels` | `Accept: application/json` | the common `Accept` |
| `removeOwnSecondFactor` | `Accept: application/problem+json` | the common `Accept` |
| `session.ts` `post()` (e.g. `suggestPassword`, passwordless `passkeyChallenge`), `writeHeaders()` of `plateaus.ts` and `solutions.ts` | `Content-Type` also without a body | `Content-Type` only with a body |
| `logout` | body `{}` | no body (`POST /auth/logout` defines no request body) |

Any further difference the compiler reveals between a module and the contract (a body or parameter the contract does not define) is not resolved in this change: the call keeps today's request through a cast with a comment `// contract mismatch, see PR`, and the PR lists it for a follow-up issue. The contract is not changed here.

### D3 Module migration

Every exported function keeps its name, parameters, return type and default `fetchFn` and builds its request with the client. Local `read()`/`write()`/`send()`/`headers()`/`writeHeaders()` helpers, `JSON_HEADERS` constants, local `etag()` and CSRF code are removed. Types keep coming from `components['schemas']`. Paths that a function chooses at runtime (`archive`/`unarchive` in `metamodel.ts`, the two passkey paths in `session.ts`) become two typed calls.

Failure behavior per function stays as it is today; the cases that need more than `get`/`post`/… plus `orThrow`:

| Behavior | Functions | With the client |
|---|---|---|
| 404 means "none" (`undefined`), other failures throw | `fetchCatalog` (catalogs), `fetchDashboard` (dashboards), `fetchDiagram` (diagrams), `fetchDiagramView`, `fetchDiagramEntityDetails` (diagramView), `fetchPortalDashboard` (portal) | `!result.ok && result.rejection.status === 404 → undefined`, else `orThrow` |
| failure means a fallback value, network errors caught | `fetchHealth` (`'DOWN'`), `fetchSetupRequired` (`false`), `fetchLoginProviders` (`[]`) | outcome mapped to the fallback; the `try/catch` stays in the module |
| failure means a fallback value | `listOwnSecondFactors` (`[]`), `fetchMe` (`undefined`, forgets the CSRF token) | outcome mapped |
| outcome with a module-specific shape | `completeSetup` (`SetupOutcome`), the login steps (`LoginOutcome`), `renderPlantuml` (`PlantumlResult`) | built from the outcome or, for `renderPlantuml`, from `raw` (SVG via `response.text()`, `accept` option, `signal`) |
| reads the `ETag` of the answer | `fetchMetamodelLabels`, `updateMetamodelLabels` (metamodel, `requiredVersion`), `fetchPropertyVisibility` (visibility, `requiredVersion`), `fetchRenderingSettings`, `updateRenderingSettings` (diagramRendering, `versionOf`), `fetchLabels` (labels) | `raw`, then `readRejection` or `response.json()` as today |
| reads the problem body beyond `Rejection` | `importStarterPackage` (409 `conflictList`) | `raw` |
| 304 as a result, `cache: 'no-store'`, `If-None-Match` | `fetchLabels` | `raw` with `headers` and `cache` |
| throws a plain `Error` today | `fetchMetatypes`, `fetchPropertyDefinitions`, `fetchStarterPackages`, `read()` and `fetchMetamodelLabels` (metamodel), `lineageModel.ts`, two reads of `organization.ts`, `fetchLabels` | `orThrow`, i.e. `RequestRejected`, a subclass of `Error`; no caller reads the message (checked). The `'the answer carries no ETag'` errors stay. |

Modules that check one specific 2xx status today (`=== 200`, `=== 201`, `=== 204`, `dashboardOutcome`, `diagramOutcome`) accept any 2xx after the migration; each of those operations has exactly one 2xx response in the contract. A fake that answers such a call with another 2xx is a wrong fake: fix its status, not the assertion.

### D4 Type test

`src/api/client.typecheck.ts` (checked by `vue-tsc` through `src/**/*.ts` of `tsconfig.app.json`; not a `*.spec.ts`, because the unit project of vitest collects every `src/**/*.spec.ts` and fails on a file without tests; never imported, so not bundled). It exports one function that is never called, with `// @ts-expect-error` lines: an unknown path, a method the path does not have, a missing path parameter, a misspelled path parameter, a misspelled query parameter, a body of the wrong schema, a body on an operation without a request body, and a positive line per method that must compile. An unused `@ts-expect-error` is error TS2578, so the check fails if the client stops checking.

## Data Model

No impact.

## Risks / Trade-offs

- A migrated function could send a slightly different request (header order is irrelevant; a missing CSRF header, a changed query order or encoding is not) → the existing module specs and story tests assert URLs, methods, headers and bodies and must pass unchanged; `client.spec.ts` fixes the request the client builds.
- `decisionQuery` in `metamodel.ts` encodes with `encodeURIComponent` today, the client with `URLSearchParams`; both give the same string for the values sent (`{uuid}:{decision}`, `plateau:{uuid}:{decision}`), they differ only for spaces and `!'()~`.
- Size: 26 request-sending modules in one change. The work is mechanical; the tasks go module group by module group with the tests run after each group, so a failure is local.
