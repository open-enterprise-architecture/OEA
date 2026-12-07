# Tasks

## 1. Client

- [ ] 1.1 `frontend/src/api/client.ts` per D1 and D2 (`get`, `post`, `put`, `patch`, `delete`, `raw`; options `path`, `query`, `body`, `version`, `signal`, `accept`, `okStatuses`).

  Verification: `client.spec.ts` with a recording fake `fetch`: the URL with base, encoded path parameter (`a/b` → `a%2Fb`) and query (undefined left out, an array repeated, an empty string kept); `Accept` and `credentials`; the CSRF header on `POST`, `PUT`, `PATCH`, `DELETE` and not on `GET`, and none when no token is known; JSON body with `Content-Type`, `FormData` passed through; `version: 1` gives `If-Match: "1"`; 200 returns the body, 204 returns undefined; 400, 412 and 500 throw `RequestRejected` with status and problem type; an `okStatuses` entry is returned instead of thrown.
- [ ] 1.2 Type test `client.types.spec.ts` per D4.

  Verification: `vue-tsc --build --force` passes with the test; removing one `@ts-expect-error` target from the test (checked once locally) makes it fail.

## 2. Modules

- [ ] 2.1 The 33 modules of `frontend/src/api/` use the client (D3); local `read()`/`write()`, header constants and CSRF code are gone; every deviation kept by an option or `raw` is listed in the PR.

  Verification: `grep` finds no `fetchFn(` or `fetch(` call outside `client.ts` in `src/api/` (except `raw` users documented in the PR); the module specs (`sharedResources.spec.ts`, `catalogs.spec.ts`, `dashboards.spec.ts`, `diagrams.spec.ts`, `metamodel.spec.ts`, …), all unit tests (`npm test`) and the story tests (`npm run test:stories`) pass without changing an assertion on a URL, method, header or body.

## 3. Wrap-up

- [ ] 3.1 The CI type check (`vue-tsc --build --force` with `components.d.ts` and `auto-imports.d.ts` regenerated), `npm run lint` if configured, `npm run build`.
- [ ] 3.2 Doc sync: no US status, SCREENS.md or `data-model.puml` change; `docs/reviews/architecture-2026-11.md` status rows for API-4 and ARCH-8 (resolved, linking this change).
- [ ] 3.3 `python3 scripts/generate_traceability.py --check`, `python3 scripts/validate_links.py`, markdownlint on the changed Markdown, `openspec validate fe-typed-api-client --strict`.
