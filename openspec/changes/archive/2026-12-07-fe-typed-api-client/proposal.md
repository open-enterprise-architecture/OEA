# Proposal

## Why

The frontend types the bodies of the contract from the generated `src/api/generated/schema.d.ts`, but the 31 modules in `frontend/src/api/` (255 exported functions, 26 modules sending requests) write paths, methods and query parameters as strings, and most of them define their own JSON headers, `read()` helper, credentials and CSRF handling. A renamed path, a removed operation or a renamed query parameter compiles and fails only at runtime (API-4). The repeated helpers drift apart (ARCH-8).

This is the first part of issue #261. The second part, feature folders and the query state of the catalog page (ARCH-9), is a change of its own (`fe-feature-folders`), because it moves the files this change edits.

## Traceability

| Artifact | Reference |
|---|---|
| Issue | [#261](https://github.com/open-enterprise-architecture/OEA/issues/261) (part 1) |
| Review | [Architecture review 2026-11](../../../../docs/reviews/architecture-2026-11.md), findings API-4 (Medium) and ARCH-8 (Low) |
| ADRs | [ADR-011](../../../../adrs/ADR-011-frontend-framework.md) (frontend), [ADR-013](../../../../adrs/ADR-013-api-style.md) (spec-first contract), [ADR-052](../../../../adrs/ADR-052-optimistic-locking-shared-resources.md) (`If-Match`) |
| Sprint | not assigned in `docs/sprint-plan.md`; review follow-up |
| Screens | none changed |

## What Changes

- **One client (D1, D2):** `frontend/src/api/client.ts` sends every request of the app: the path is a key of the generated `paths`, the method one of its operations, and path and query parameters, request body and response body are typed from that operation. It adds `Accept`, `credentials: 'same-origin'`, the CSRF header on writes, the JSON body, `If-Match` when a version is given, and returns the `Outcome` (value or `Rejection` of `problem.ts`), with `orThrow` for the functions that throw `RequestRejected`.
- **Modules (D3):** the 26 request-sending modules keep their exported functions, signatures and the injectable `fetchFn` and call the client instead of `fetch`; their local `read()`, header constants and CSRF code are removed.
- **No dependency (D1):** the client is about 150 lines on top of `openapi-typescript`, which is already a dependency.
- **Check (D4):** a type test proves that an unknown path, a wrong method, a missing or misspelled parameter and a wrong body do not compile.

No behavior change: the same results and rejections, and the same requests (URL, method, headers, body) except for the wire-equivalent or contract-conforming normalizations listed in D2 (e.g. `Content-Type` only with a body, no `{}` body on logout). Stories and unit tests keep their fake `fetch` functions.

## Capabilities

### New Capabilities

none

### Modified Capabilities

none: no requirement changes (`skip_specs`).

## Impact

- `frontend/src/api/`: new `client.ts`, `csrf.ts`, `client.spec.ts`, `client.typecheck.ts`; the 26 request-sending modules; fakes in specs only where one answers with a 2xx status the contract does not define (D3).
- Backend, contract, database, manual: none. `THIRD-PARTY-LICENSES.md`: unchanged (no new dependency).
