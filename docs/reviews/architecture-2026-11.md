# Architecture Review: Module Structure and API First (2026-11)

| Field | Value |
|---|---|
| Review type | Read-only review of the implemented application after sprints S1–S11, requested by the repository owner on 2026-11-13 |
| Reviewer | Solution Architect (agent) |
| Date | 2026-11-13 |
| Branch / commit | `main` @ `1e8ebe46` |
| Scope | Module structure of `backend/src/main/java/io/oea/` and `frontend/src/`; `api/openapi.yaml` as the single contract; parity of the UI and the API; consistency of the API |
| Method | Static review; import graphs and cross-package references by search; comparison with [ADR-012](../../adrs/ADR-012-backend-stack.md), [ADR-013](../../adrs/ADR-013-api-style.md), [ADR-027](../../adrs/ADR-027-project-setup-monorepo.md) and [ADR-028](../../adrs/ADR-028-backend-layered-architecture.md). Every finding was checked in the code |
| Companion | [Security review: application audit (2026-11)](../../security-reviews/application-audit-2026-11.md) |

## Summary

**Module structure**: the layering `api → app → core` is clean and enforced by ArchUnit. The feature packages in `app` are cut sensibly, and writes to shared tables have a clear owner. The weak points:

- ArchUnit does not cover the cross-cutting packages (`config`, `audit`, `integration`) or cycles between features.
- There are three real dependency cycles.
- `app` runs most of its SQL directly, contrary to ADR-028.
- A few classes are too large.
- ADR-027 and ADR-028 no longer describe the actual structure.

**API first**: the API-first approach is consistent:

- Every controller implements only interfaces generated from `api/openapi.yaml`; there is no hand-written request mapping.
- Authorization is read from `x-oea-authorization` in the contract at runtime.
- The frontend uses only contract paths, and no path exists only in the UI.

The weak points:

- The global security schemes promise bearer and OAuth2 authentication, but only the session cookie is implemented.
- Optimistic locking is used inconsistently.
- Some contract details (limits, error format) are inconsistent.

## Measurements

| Measure | Value |
|---|---|
| Files in `app` | 141, of which 1 `public interface` (ADR-028 asks for stable interfaces with commands and queries) |
| `app` classes using `JdbcTemplate` directly | 55 (`core` has 6 store classes) |
| Cross-feature imports in `app` | `access → login` 3, `login → access` 7, `metamodel → access` 3, `access → metamodel` 1, `solution → catalog/entity/metamodel` 11, `security` from every feature (> 110) |
| Contract operations | 187, all with `x-oea-authorization`; 129 implemented, the other 58 are `x-oea-status: planned` and answer 501 (checked by `scripts/check_openapi_authorization.py`) |
| Frontend paths not in the contract | 0 |

## Findings: Module Structure

| ID | Severity | Location | Finding | Recommendation |
|---|---|---|---|---|
| ARCH-1 | High | `backend/src/test/java/io/oea/architecture/LayerRules.java:17` | `consideringOnlyDependenciesInLayers()` leaves out `config`, `audit` and `integration`, so the cycle `app ↔ config` goes undetected: `config/security/SecurityConfiguration.java:3-5` and `config/database/StatementTimeoutConfiguration.java:4` import `app`, while 24 `app` classes import `config.oidc`, `config.webauthn` and `config.secrets`. `api → config` (18 imports) is not regulated either | Rules for `config` and `audit`; move the adapters `OidcClient`, `WebAuthnVerifier` and `SecretCipher` from `config` into an infrastructure package |
| ARCH-2 | High | `app/access/PasswordPolicies.java:3` ↔ `app/login/LocalLogin.java:3`; `app/access/PersonEntityLinks.java:3` ↔ `app/metamodel/PropertyVisibility.java:3` | Feature cycles `access ↔ login` (through `PersonPasswordProperties` and `PasswordPolicies`) and `access ↔ metamodel` (metamodel uses the generic `access.InvalidAccessRequestException`) | ArchUnit rule `slices().matching("io.oea.app.(*)..").should().beFreeOfCycles()`; move the shared exception and the password properties to a neutral package |
| ARCH-3 | Medium | `adrs/ADR-027-project-setup-monorepo.md:64-67,94`, package tree of ADR-028 | The ADRs prescribe application-service interfaces, `command/` and `query/` subpackages, `api/v1/controller` with `dto`, and `integration/BatchWriteService`. The code has concrete service classes, DTOs generated from the contract, an `integration/` package with only `package-info.java`, and `EntityBatch` in `app/entity` | New ADR (or ADR-028 superseded) documenting the feature-package cut in use and the rules for access across features |
| ARCH-4 | Medium | `app/solution/SolutionLandscape.java:78-85`, `app/solution/SolutionDiff.java:237-243`, `app/solution/SolutionDeltas.java:540-605` | The solution module reads `entities`, `entity_property_values` and `metatypes` (owned by `core/entity`) with its own SQL. The value query is duplicated almost verbatim, with two value records (`SolutionDeltas.Value`, `SolutionDiff.Typed`). The same pattern exists in `access` and in `metamodel` (`MetamodelChanges.java:79-103` reads `audit.events`) | A read API in `core/entity` (e.g. values of several entities) shared by solution and diff; an ArchUnit rule that confines `JdbcTemplate` to `core`, or an explicit decision that allows it in `app` |
| ARCH-5 | Medium | `app/catalog/Catalogs.java` (1148 lines, 17 public methods), `core/catalog/CatalogQueryStore.java` (926), `app/solution/SolutionDeltas.java` (700), `api/metamodel/MetamodelController.java` (576, 22 operations) | Oversized classes; `Catalogs` covers catalogs, columns, joins, filters and views | Split `Catalogs` into columns, joins, saved filters and saved views (`CatalogColumns` exists as a pattern); split `SolutionDeltas` into capture and read |
| ARCH-6 | Low | `api/ApiExceptionHandler.java` (560 lines, 41 handlers, imports from 8 `app` packages) | 40 feature-specific runtime exceptions without a common base; every new feature extends the central handler | Common base exceptions (validation with invalid fields, conflict, not found); feature-specific mapping only where the problem type requires it |
| ARCH-7 | Low | `app/login/PasskeyRegistration.java:83,167` | Mixes JPA (`PersonRepository`) and JDBC (`UPDATE persons`) on the same table in one service | One access style per table |
| ARCH-8 | Low | `frontend/src/api/*.ts` | The 9 API modules each define their own JSON headers, `read()` helper and credentials; only `problem.ts` is shared | One shared HTTP client (see API-4) |
| ARCH-9 | Low | `frontend/src/pages/CatalogPage.vue` (612 lines); `frontend/src/components/Catalog*.vue` at the root while `metamodel/`, `solutions/`, `roles/` and `visibility/` are subfolders | Inconsistent feature organization; the catalog page holds URL sync, paging and column mapping | Organize by feature; extract the query state of the catalog page into a composable |

## Findings: API First

| ID | Severity | Location | Finding | Recommendation |
|---|---|---|---|---|
| API-1 | High | `api/openapi.yaml:82-85,135-160`; `config/security/OeaSessionFilter.java` | The contract declares `bearerAuth` and `oauth2ClientCredentials` as global alternatives, but the backend authenticates only the session cookie; `/oauth2/token` and service accounts are `planned`. A client without a browser cannot use the API today, and the contract contradicts the implementation | Mark the schemes as planned in the contract, or declare them per operation; prioritize service accounts and token authentication |
| API-2 | Medium | `updateSolutionDelta`, `deleteSolutionDelta`, `/catalogs/{id}/columns`, `/joins`, `/views`, `/tree-nodes/{nodeId}`, `/admin/property-visibility`, `/metamodel/settings/reimport-policy`, `/metamodel/labels/{locale}` | Of 37 implemented `PUT`, `PATCH` and `DELETE` operations, only the 12 of the metamodel use `If-Match`. Solution deltas are edited by several architects without protection against lost updates | A rule (`If-Match` required on shared mutable resources) with named exceptions (personal catalogs, `me/*`); add it to solution deltas, tree nodes and instance catalogs |
| API-3 | Medium | `api/openapi.yaml:9286,9348`; `api/admin/AdminController.java:225-227,239` | `importStarterPackage` and `importMetamodelPackage` answer 409 with `application/json` `ImportResult` instead of `application/problem+json`, the only deviation from the problem model among the implemented operations | A problem type for package conflicts with the conflict list as an extension member |
| API-4 | Medium | `frontend/src/api/solutions.ts:36-80` and the other modules | Types come from the generated `schema.d.ts`, but paths, methods and query parameters are hand-written strings; a renamed path or parameter is only noticed at runtime | A client typed against the contract paths (e.g. `openapi-fetch`) |
| API-5 | Low | `api/openapi.yaml:2465-2466,2479-2480` | The limits of `SolutionDeltaWrite` and `SolutionDeltaUpdate` (`name` 1–255, `description` ≤ 2000) are stated in prose only, while `SolutionCreate` uses `maxLength`. The backend enforces them (`EntityValidator.java:28-30`) | `minLength` and `maxLength` in the schemas; a lint rule for string limits |
| API-6 | Low | `frontend/src/pages/ChangePasswordPage.vue:29` | The client hard-codes 12–128 characters, while the minimum length is configurable (`PasswordPolicies.java:92,152`). The server checks, so this is a duplicated rule that will drift, not a bypass | Read the limits from the password policy, or check only that the repetition matches |
| API-7 | Low | `/metamodel/*` and `/admin/metamodel/{import,export,starter-packages}` | The metamodel lives under two path roots | One convention before 1.0 |
| API-8 | Low | `api/openapi.yaml` | 24 implemented operations have no `description`; 14 operations define the UUID path parameter `id` inline instead of `UuidIdParam`; page envelopes name their list `items`, `rows`, `entries` or `versions` | Lint rules for operation descriptions and shared parameters; `items` in new envelopes |

## What Is Done Well

- Controllers implement only the generated interfaces; `PlannedOperationsController` answers planned operations with 501, and CI checks that `planned` and 501 match.
- Authorization comes from the contract at runtime (`ContractAuthorizationRules`), so the UI and the API cannot diverge.
- Paging is uniform (`PageParam`, `PageSizeParam`, `CursorParam`, `PageMeta`).
- The API reference of the user manual is generated from the contract, and CI fails on a mismatch; `schema.d.ts` is regenerated before every build, test and type check.
- Client-side checks in the frontend mirror contract limits, and the server enforces all of them; no path exists only in the UI.
- No production code imports test fakes; `api` contains no SQL; transactions are declared in `app`; `EntityValidator` is reused by solution deltas.
- The ArchUnit rules have fixture tests that prove they detect violations.

## Follow-Up Actions

Agreed with the repository owner on 2026-11-13:

1. A hardening change before S12: ArchUnit extension and the three cycles resolved (ARCH-1, ARCH-2), the security schemes of the contract corrected (API-1, first part), and the forwarded client address (AA-01 of the security review).
2. GitHub issues for the remaining findings:
   - [#257](https://github.com/open-enterprise-architecture/OEA/issues/257): concurrency rule and `If-Match` (API-2)
   - [#258](https://github.com/open-enterprise-architecture/OEA/issues/258): the module ADR (ARCH-3)
   - [#259](https://github.com/open-enterprise-architecture/OEA/issues/259): shared entity read API (ARCH-4)
   - [#260](https://github.com/open-enterprise-architecture/OEA/issues/260): oversized classes and base exceptions (ARCH-5 to ARCH-7)
   - [#261](https://github.com/open-enterprise-architecture/OEA/issues/261): typed frontend client and feature folders (API-4, ARCH-8, ARCH-9)
   - [#262](https://github.com/open-enterprise-architecture/OEA/issues/262): contract clean-up (API-3, API-5 to API-8)
3. [#264](https://github.com/open-enterprise-architecture/OEA/issues/264): service accounts and token authentication (API-1, second part) as a candidate topic for the sprint planning.

The findings of the security review are tracked in [#256](https://github.com/open-enterprise-architecture/OEA/issues/256) (AA-02) and [#263](https://github.com/open-enterprise-architecture/OEA/issues/263) (open checks T-1 to T-4); AA-01 is part of the hardening change.

## Status Update 2026-11-14

| Finding | Status | Resolution |
|---|---|---|
| ARCH-1 | **Resolved** | Change `s11-review-hardening` ([#266](https://github.com/open-enterprise-architecture/OEA/pull/266), merge commit `2826f0cc`): the adapters for OIDC, WebAuthn and secret encryption and the startup guards moved to `io.oea.infrastructure`; `LayerRules` covers every package with the layers API, Config, Application, Audit, Infrastructure, Core and Integration and fails on a class outside them (ADR-028, amendment 2026-11-13) |
| ARCH-2 | **Resolved** | Same change: `InvalidAccessRequestException` moved to `app.shared`, `PersonPasswordProperties` to `app.access`; `CycleRules` forbids package cycles in the whole backend, with fixture tests |
| API-3 | **Resolved** 2026-11-16 | Change `s13-issue-fixes`: a package conflict answers 409 `application/problem+json` with the problem type `package-conflict` and the extension member `conflictList`; the starter package card reads it from there |
| API-5 | **Resolved** 2026-11-16 | Same change: `SolutionDeltaWrite` and `SolutionDeltaUpdate` declare `minLength`/`maxLength` for `name` and `maxLength` for `description`; the operations keep answering 422 naming the field. The lint rule for string limits stays with API-8 |
| API-6 | **Resolved** 2026-11-16 | Same change: `GET /me/password/rules` returns the length and the character classes of the current policy (allowed during a required password change), and SCR-004 checks against them before sending (owner decision 2026-11-15) |
| ARCH-3 | **Resolved** 2026-11-16 | [ADR-051](../../adrs/ADR-051-backend-module-cut.md) documents the feature-package cut in use, allows access between features through public classes without cycles, and supersedes the package parts of ADR-027 and ADR-028 ([#258](https://github.com/open-enterprise-architecture/OEA/issues/258)) |
| ARCH-4 | **Resolved** 2026-11-19 | Same ADR: SQL runs only in the stores of `core` (owner decision 2026-11-16). `DataAccessArchitectureTests` froze the 915 existing dependencies of `app` on JDBC; a new one failed the build. Moving them into `core` was tracked in [#259](https://github.com/open-enterprise-architecture/OEA/issues/259). Progress 2026-11-19: change `s17-sql-into-core-metamodel` moved the 20 classes of `app.metamodel` into stores of `core.metamodel` (860 → 510 frozen entries); Progress 2026-11-19: change `s17-sql-into-core-identity` moved the 29 classes of `app.access`, `app.login`, `app.security` and `app.recovery` into eleven stores of `core.access` (510 → 136 frozen entries). Resolution 2026-11-19: change `s17-sql-into-core-repository` moved the last nine classes (solution feature, `EntityBatch`, `MetatypeRules`, `EntityRestore`, `CatalogQueries`) into stores of `core` (136 → 0 frozen entries), resolved [#259](https://github.com/open-enterprise-architecture/OEA/issues/259) with one shared value read in `core.entity` and one value record, and turned the rule into a plain ArchUnit rule; the freeze store is deleted |
| API-1 | First part **resolved** | Same change: `bearerAuth`, `oauth2ClientCredentials` and `clientSecretBasic` carry `x-oea-status: planned`, `info.description` states that only `cookieAuth` is implemented; `scripts/check_openapi_authorization.py` and the startup check `SecuritySchemeCoverageCheck` fail when the markers and the accepted schemes disagree; a request with only a Bearer token gets 401. The second part (service accounts and token authentication) stays open in [#264](https://github.com/open-enterprise-architecture/OEA/issues/264) |
| API-7 | **Resolved** 2026-11-19 | Change `s17-contract-cleanup`: the four package operations moved from `/admin/metamodel/*` to `/metamodel/export`, `/metamodel/import`, `/metamodel/starter-packages` and `/metamodel/starter-packages/{packageId}/import`; `operationId`, tag, permissions and behavior stay, and there is no alias for the old paths. `/admin` keeps the instance administration |
| API-4 | **Resolved** 2026-12-07 | Change `fe-typed-api-client`: `frontend/src/api/client.ts` is one own client typed against the generated `paths` (path, method, path and query parameters, request and response body); all 26 request-sending modules of `frontend/src/api/` use it, and `client.typecheck.ts` proves that an unknown path, a wrong method or a misspelled parameter does not compile. `openapi-fetch` was not taken (D1 of the change): its `Request` object breaks the fakes of the tests, and the client is about 150 lines on `openapi-typescript`, which is already a dependency ([#261](https://github.com/open-enterprise-architecture/OEA/issues/261), part 1) |
| ARCH-8 | **Resolved** 2026-12-07 | Same change: headers, credentials, CSRF token, JSON handling, `If-Match` and the problem handling exist once in `client.ts` and `csrf.ts`; the local `read()`/`write()` helpers of the modules are removed |
| API-8 | **Resolved** 2026-11-19 | Same change: all 47 operations without a `description` (27 implemented, 20 planned) have one and the Redocly rule `operation-description` is an error (`redocly.yaml`); the 14 inline UUID parameters `id` use `UuidIdParam`; `scripts/check_openapi_conventions.py` (CI job `openapi-lint`) rejects an inline path parameter `id`, a request string property without `maxLength` and a page envelope without an `items` list. Existing gaps are allowlists that can only shrink: 3 planned `id` parameters, 4 envelopes (`rows`, `entries`, `versions`, `violations`) and 78 request string properties without `maxLength` (67 reachable from implemented operations). Adding the limits changes the error response of the operations, so aligning them is a follow-up |
| API-2 | **Resolved** 2026-12-06 | Change `api-2-if-match-shared-resources` ([#257](https://github.com/open-enterprise-architecture/OEA/issues/257), [ADR-052](../../adrs/ADR-052-optimistic-locking-shared-resources.md)): `If-Match` is required on every `PUT`, `PATCH` and `DELETE` outside `/me/*` and on the `POST` operations that change a versioned resource; 30 operations and 6 `POST` operations got versions (V60), the 14 metamodel operations with the optional header now require it (owner decision 2026-12-06, replacing that of 2026-11-04); one parser and one problem mapping; `scripts/check_openapi_conventions.py` enforces the rule on the contract; the screens show the notice `StaleVersionNotice` on 412 |
| ARCH-5 | **Resolved** 2026-12-07 for `Catalogs` and `SolutionDeltas`; `CatalogQueryStore` and `MetamodelController` kept | Change `arch-backend-class-split` ([#260](https://github.com/open-enterprise-architecture/OEA/issues/260)): `Catalogs` keeps creating, listing and reading catalogs; column settings, joins, saved filters and saved views are `CatalogColumnSettings`, `CatalogJoins`, `CatalogFilters` and `CatalogViews` with the shared helpers in `CatalogSupport`; `SolutionDeltas` keeps the capture and `SolutionDeltaReads` reads. `CatalogQueryStore` builds one dynamic query and has one responsibility; `MetamodelController` implements the one generated interface `MetamodelApi` and could be split only with its tag, which is a contract change |
| ARCH-6 | **Resolved** 2026-12-07 | Same change: `InvalidInputException` and `ConflictException` in `app.shared`; 25 feature exceptions extend them and `ApiExceptionHandler` maps them with two handlers (81 to 58); exceptions with other members, statuses, headers or reason-dependent mappings keep their handler |
| ARCH-9 | **Resolved** 2026-12-07 | Change `fe-feature-folders` ([#261](https://github.com/open-enterprise-architecture/OEA/issues/261), part 2): `frontend/src/features/<feature>/` with `api/`, `components/`, `pages/` and `state/` for 13 features, `shared/` (never imports a feature, checked by `featureBoundaries.spec.ts`) and `app/`; the query state of the catalog page is the composable `features/catalog/state/useCatalogQuery.ts` (`CatalogPage.vue` 726 to 522 lines). The casts of part 1 are removed from the contract: the unimplemented `202` of four operations, `PropertyVisibilityOverrideUpdate`, the WebAuthn JSON types and `DocumentLocale` |
| ARCH-7 | **Resolved** 2026-12-07 | Same change: `PasskeyRegistration` reads the person through `PersonStore.contact`, no longer through `PersonRepository` |
