# Proposal

## Why

The architecture review 2026-11 found classes that hold several responsibilities and grow with every feature:

- `app/catalog/Catalogs.java` (now 1166 lines) writes catalogs, their columns, joins, saved filters and saved views (ARCH-5);
- `app/solution/SolutionDeltas.java` (706 lines) captures deltas and reads them (ARCH-5);
- `api/ApiExceptionHandler.java` (1081 lines, 81 handlers) maps about 70 feature exceptions without a common base one by one, so every new feature extends the central handler (ARCH-6);
- `app/login/PasskeyRegistration.java` reads `persons` through JPA (`PersonRepository`) and writes it through JDBC (`PersonStore`) (ARCH-7).

This is issue #260. The change is a refactoring: no behavior, contract or data change.

## Traceability

| Artifact | Reference |
|---|---|
| Issue | [#260](https://github.com/open-enterprise-architecture/OEA/issues/260) |
| Review | [Architecture review 2026-11](../../../../docs/reviews/architecture-2026-11.md), findings ARCH-5 (Medium), ARCH-6 and ARCH-7 (Low) |
| ADRs | [ADR-028](../../../../adrs/ADR-028-backend-layered-architecture.md) (layers), [ADR-051](../../../../adrs/ADR-051-backend-module-cut.md) (SQL in the stores of `core`) |
| Sprint | not assigned in `docs/sprint-plan.md`; review follow-up |
| Screens | none |

## What Changes

- **Catalogs (D1):** `Catalogs` keeps creating, listing and reading catalogs and the public types; the column configuration, joins, saved filters and saved views move to `CatalogColumnSettings`, `CatalogJoins`, `CatalogFilters` and `CatalogViews`; the helpers they share (the mapping of a stored catalog, the writable catalog, the column and filter checks) move to the package-private `CatalogSupport`.
- **Solution deltas (D2):** `SolutionDeltas` keeps the capture (create, update, delete) and the delta types; `SolutionDeltaReads` takes over list, get, the paging types and the read helpers that the capture, the diff, the entity details and the go-live use.
- **Base exceptions (D3):** `app.shared` gets `InvalidInputException` (400 or 422, `validation-failed`, `invalidFields`, optional `errors`) and `ConflictException` (409 with its own problem type); the 25 feature exceptions whose mapping is exactly one of these extend it, and `ApiExceptionHandler` maps them with two handlers (81 → 58). Exceptions with other members, statuses, headers or reason-dependent mappings keep their handler. No not-found base: `NoSuchElementException` already is the one not-found mapping.
- **Passkey registration (D4):** `PasskeyRegistration` reads the person through `PersonStore` only.

Not part of this change: `CatalogQueryStore` and `MetamodelController`, also named in ARCH-5, are not split (D5).

## Capabilities

### New Capabilities

none

### Modified Capabilities

none: no requirement changes (`skip_specs`).

## Impact

- `backend/src/main/java/io/oea/app/catalog`, `app/solution`, `app/shared`, `app/login`, `app/solution` callers (`SolutionDiff`, `SolutionEntityDetails`, `SolutionGoLive`), `core/access/PersonStore.java`, the feature exceptions of the packages D3 lists, `api/ApiExceptionHandler.java`, `api/catalog/CatalogController.java`, `api/solution/SolutionController.java`.
- Contract, database, frontend and manual: none.
- Security: none. Authorization stays in the services and controllers it is in; the problem responses stay byte for byte the same.
