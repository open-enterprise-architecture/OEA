# Design

## Context

`openapi-generator` runs with `useTags: true`, `interfaceOnly: true` and `skipDefaultInterface: false` (`backend/pom.xml`): it writes one interface `<Tag>Api` per tag into `io.oea.api.generated`, and every method has a default that answers 501. A controller implements one or more interfaces; a planned operation is a method the controller does not override. `OperationCoverageCheck` refuses to start when an overridden method is marked `planned` or a default method is not. `PlannedOperationsController` implements the interfaces that have no implemented operation (`AnalyticsApi`, `AuditApi`, `EventsApi`), so their operations are routed, authorized and answered with 501.

The tag `Admin` holds 44 operations (29 implemented, 15 planned; implemented means no `x-oea-status: planned`). `AdminController` implements the 29 with 12 collaborators. Its helper classes live in `io.oea.api.admin` and are used only by the package operations or the service-account operations: `MetamodelPackages` (package mapping, used by `importStarterPackage`, `importMetamodelPackage` and `StarterPackageCheck`), `StarterPackageCheck` (a bean that validates the shipped starter packages at startup) and `ServiceAccountViews` (service-account mapping). `HandlerEnforcedConditionsTests` uses its probe constants `PROBE_ACCOUNT_MANAGER` and `PROBE_SERVICE_ACCOUNT`. Every operation of the contract carries exactly one tag today, and every declared tag is used.

The manual generates one reference page per tag from the implemented operations at build time (`manual/scripts/generate-api-reference.mjs`, not committed), in the order of the tag list.

## Goals / Non-Goals

**Goals:** domain tags instead of `Admin`; one controller per tag with implemented operations; a check that keeps every operation in exactly one declared tag.

**Non-Goals:** no change of paths, operationIds, schemas, authorization, status markers or behavior; no implementation of planned operations; no split of other tags or controllers (#260).

## Decisions

### D1 Domain tags

The tag list replaces `Admin` at its position by these tags; the shape palette joins `Viewpoints`:

| Tag | Operations | Implemented | Description in the tag list |
|---|---|---|---|
| `Visibility` | `get`/`updatePropertyVisibility`, `get`/`updatePropertyVisibilityOverride`, `getPersonMetatype`, `setPersonMetatype`, `get`/`updatePersonLinkMapping`, `get`/`updateHistoryVisibility` | 10 | Who sees and writes property values and the change history: property visibility, override roles, person metatype and link mapping, history visibility (US-098, SCR-032, SCR-040) |
| `Authentication` | `listAuthProviders`, `createAuthProvider`, `getAuthProvider`, `updateAuthProvider`, `deleteAuthProvider` (planned), `testAuthProvider` (planned), `getSystemAdminAccount`, `deactivateSystemAdminAccount`, `get`/`updatePasswordPolicy`, `get`/`updateSecondFactorPolicy` | 10 | Identity providers, the local system administrator account and the password and second-factor policies (US-013, US-027, US-031, SCR-037) |
| `Service Accounts` | `listServiceAccounts`, `createServiceAccount`, `getServiceAccount`, `updateServiceAccount`, `deleteServiceAccount`, `rotateServiceAccountCredentials` | 6 | Service accounts for external systems and their credentials (US-142, SCR-041) |
| `Metamodel Packages` | `listStarterPackages`, `importStarterPackage`, `importMetamodelPackage`, `exportMetamodelPackage` (planned) | 3 | Starter packages and the import and export of metamodel packages (US-033, SCR-030) |
| `Enterprise Continuum` | `listTRMEntries`, `createTRMEntry`, `updateTRMEntry`, `deleteTRMEntry`, `getContinuumConfig`, `updateContinuumConfig`, `importContinuumPackage`, `getConformanceResult` | 0 | Technical reference model, continuum configuration and conformance (planned) |
| `System Settings` | `getSystemSettings`, `updateSystemSettings` | 0 | Instance-wide system settings (planned, SCR-038) |
| `Viewpoints` (existing) | `getShapePalette`, `updateShapePalette` | 0 | unchanged |

Rationale: the tags follow the business domain and the service class behind the operations, not the screen; the policies under `/admin/settings/` belong to authentication although they share the path prefix with the planned system settings. The paths stay unchanged, so no client is affected.

Alternative considered: one tag per screen (SCR-031 to SCR-038). Rejected, because screens combine domains (SCR-030 shows the metamodel and the starter packages) and a screen change would move operations between controllers again.

### D2 One controller per tag, in domain packages

| Controller | Package | Implements | Takes over |
|---|---|---|---|
| `VisibilityController` | `io.oea.api.visibility` | `VisibilityApi` | `PropertyVisibility`, `VisibilityOverride`, `PersonMetatypes`, `PersonLinkMappings`, `HistoryVisibility` |
| `AuthenticationController` | `io.oea.api.authentication` | `AuthenticationApi` | `AuthProviders`, `LocalAdminAccount`, `PasswordPolicies`, `SecondFactorPolicies` |
| `ServiceAccountController` | `io.oea.api.serviceaccount` | `ServiceAccountsApi` | `ServiceAccounts`, `ServiceAccountViews`, the probe constants and both `@ConditionsEnforcedByHandler` annotations |
| `MetamodelPackageController` | `io.oea.api.metamodel` | `MetamodelPackagesApi` | `PackageImporter`, `StarterPackages`, `MetamodelPackages`, `StarterPackageCheck` |
| `PlannedOperationsController` | `io.oea.api.planned` | adds `EnterpriseContinuumApi`, `SystemSettingsApi` | – |

The method bodies move unchanged, including their mapping helpers, the `@ContractViolationResponse` annotations, the `If-Match` handling of ADR-052 and the audit calls. Every helper class is used by one controller only, so it moves with it and stays package-private; `StarterPackageCheck` moves with `MetamodelPackages` into the existing package `io.oea.api.metamodel` (next to `MetamodelController` and `ViewpointController`). The shared private helpers of `AdminController` are split, following the existing controllers: each controller has its own private `principal()`, and its own private `versioned(...)` whose type switch lists only the versioned bodies of that controller (`MetamodelPackageController` needs none); `time(...)` goes to `AuthenticationController`. Each controller gets a class Javadoc naming its changes and stories. `io.oea.api.admin` is deleted. The three new packages `io.oea.api.visibility`, `io.oea.api.authentication` and `io.oea.api.serviceaccount` get a `package-info.java` like `io.oea.api.diagram`.

Interface names: `openapi-generator` drops spaces and dashes and capitalizes the words of a tag, as the existing `EntitiesWriteApi` (`Entities – Write`) and `ViewsNavigationApi` (`Views – Navigation`) show; the new interfaces are therefore `VisibilityApi`, `AuthenticationApi`, `ServiceAccountsApi`, `MetamodelPackagesApi`, `EnterpriseContinuumApi` and `SystemSettingsApi`, and `AdminApi` is no longer generated.

`ViewpointController` gains nothing to implement: it already implements `ViewpointsApi`, so the two shape-palette methods are routed with the generated 501 default and stay `planned`. `OperationCoverageCheck` requires a handler for every operation, so `EnterpriseContinuumApi` and `SystemSettingsApi` must be implemented by a controller; `PlannedOperationsController` is that controller, as for the other interfaces without an implemented operation, and its Javadoc lists them.

Rationale: the precedent `Entities` / `Entities – Write` with `EntityHistoryController` / `EntityBatchController`; `OperationCoverageCheck` already verifies at startup that the overridden methods and the status markers agree, so a lost or wrongly moved method stops the instance.

### D3 Convention check for tags

`check_openapi_conventions.py` gets a rule: every operation has exactly one tag; the tag is declared in the top-level `tags`; every declared tag is carried by at least one operation. Violations name the operation or the tag. No allowlist: the contract follows the rule after D1.

Rationale: with `useTags`, an operation with two tags is generated into two interfaces and needs two implementations, and an undeclared tag sorts the reference page at the end without description.

### D4 Manual

The reference pages, their slugs (`slugify`: `Service Accounts` → `service-accounts`) and the sidebar entries (`.vitepress/api-reference.json`) are generated at build time and not committed, so no committed page changes. The self-check of `generate-api-reference.mjs`, run by the build, verifies that the reference contains exactly the implemented operations; `check_manual.py` skips `api/reference/` and needs no change; the generator tests use their own fixtures without the tag `Admin`. A grep confirms that no hand-written page links `api/reference/admin` (none today).

## Security

No security effect: `ContractAuthorizationRules` reads `x-oea-authorization` per operationId and is independent of tags and controllers; `HandlerEnforcedConditionsTests` and the authorization matrix tests run unchanged against the new controllers and prove that every moved operation is still authorized and its handler-enforced conditions still deny the holders of the base permission only.

## API Changes (delta to `api/openapi.yaml`)

- `tags: [Admin]` → the tag of D1 on 44 operations.
- Tag list: `Admin` removed; `Visibility`, `Authentication`, `Service Accounts`, `Metamodel Packages`, `Enterprise Continuum`, `System Settings` added at its position, with the descriptions of D1.

## Data Model

No impact on `docs/data-model.puml` or `business-objects/`.

## Risks / Trade-offs

- A method moved to the wrong controller would compile but stay a 501 default → `OperationCoverageCheck` refuses to start, and the full test suite covers every implemented operation.
- Manual links or bookmarks to the reference page *Admin* break → no hand-written page links it; the reference is regenerated per build.
