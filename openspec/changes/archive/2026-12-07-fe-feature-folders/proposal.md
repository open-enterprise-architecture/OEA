# Proposal

## Why

Finding ARCH-9 of the [architecture review 2026-11](../../../../docs/reviews/architecture-2026-11.md): the frontend has no consistent feature organization. `src/components/` holds 198 files, catalog and solution components at its root next to feature subfolders (`metamodel/`, `solutions/`, `roles/`, `visibility/`, …); all 31 pages sit in `src/pages/`; all API modules in `src/api/`; stores and helpers in further top-level folders (`navigation/`, `dashboard/`, `documentation/`, `metamodel/`, `session/`, …). `pages/CatalogPage.vue` (726 lines) holds the URL sync, paging, sorting, filters, join modes and column mapping of the catalog query next to the page logic.

Part 1 of issue #261 (`fe-typed-api-client`, #388) left four places where the frontend casts around the contract. They are fixed here, so #261 leaves no debt.

This is part 2 of issue #261 and closes it.

## Traceability

| Artifact | Reference |
|---|---|
| Issue | [#261](https://github.com/open-enterprise-architecture/OEA/issues/261) (part 2) |
| Review | [Architecture review 2026-11](../../../../docs/reviews/architecture-2026-11.md), finding ARCH-9 (Low) |
| ADRs | [ADR-011](../../../../adrs/ADR-011-frontend-framework.md) (frontend), [ADR-027](../../../../adrs/ADR-027-project-setup-monorepo.md) (directory conventions), [ADR-031](../../../../adrs/ADR-031-ui-prototyping-storybook.md) (screen stories), [ADR-013](../../../../adrs/ADR-013-api-style.md) (spec-first contract), [ADR-048](../../../../adrs/ADR-048-webauthn-library.md) (WebAuthn library) |
| Sprint | not assigned in `docs/sprint-plan.md`; review follow-up |
| Screens | none changed |

## What Changes

- **Feature folders (D1, D2):** `src/features/<feature>/` with `api/`, `components/`, `pages/` and `state/` (stores, composables and other modules) per feature; code without a feature domain and session-wide state in `src/shared/` (the HTTP client and problem handling, session, navigation tree, entity details state, generic components such as `EntityName` and `StaleVersionNotice`), which never imports a feature; the app shell in `src/app/`; `router/`, `i18n/`, `design-tokens/`, `screens/`, `test/` and the separately built `drawio-viewer/` stay. Files are moved with `git mv` per the file mapping of the design; only import paths change.
- **Catalog query state (D3):** `features/catalog/state/useCatalogQuery.ts` takes the URL sync (view, sort, page, join modes, filters, filter mode, deleted), the cursors and the reload of the rows from `CatalogPage.vue`, with its own unit tests.
- **Contract mismatches of part 1 (D4):** the casts marked "contract mismatch" are removed: the `202` that no implemented role or IdP-mapping operation answers is removed from the contract, the override-role response gets a required `version` with a separate request schema, the WebAuthn bodies are typed with the library's JSON types, and `locale` parameters take the contract's locale type.

No behavior change of the app.

## Capabilities

### New Capabilities

none

### Modified Capabilities

none: no requirement changes (`skip_specs`).

## Impact

- `frontend/src/` (moves and imports), `frontend/src/features/catalog/state/useCatalogQuery.ts` with spec, `CatalogPage.vue`; `frontend/.storybook/preview.ts`, `frontend/package.json` (`generate:api` output path), `frontend/.gitignore` and the root `.gitignore`.
- `api/openapi.yaml` (D4): the `202` of `createAuthorizationRole`, `createRoleAssignment`, `createIdpGroupMapping` and `updateIdpGroupMapping`; the new request schema `PropertyVisibilityOverrideUpdate`.
- Backend: the parameter type of `VisibilityController.updatePropertyVisibilityOverride` (generated `PropertyVisibilityOverrideUpdate`); no behavior change.
- `docs/development.md`: a frontend folder section and the path of the generated types; an amendment note on the frontend rows of the directory conventions of ADR-027.
- Database: none. Manual: none (its API reference is generated from the contract at build time).
