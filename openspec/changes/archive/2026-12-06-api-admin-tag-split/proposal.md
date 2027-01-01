# Proposal

## Why

The backend is generated spec-first from `api/openapi.yaml`: one Java interface per OpenAPI tag, and only one Spring controller can implement an interface. The tag `Admin` is cut by screens (SCR-031 to SCR-038) and holds 44 operations of unrelated domains: property and history visibility, authentication providers and policies, service accounts, metamodel packages, the Enterprise Continuum, system settings and the shape palette of viewpoints. `AdminController` (432 lines, 12 collaborators) therefore implements every implemented one of them and grows with each further administration screen.

PR #270 (`us-098-entity-history`) put the history visibility into `AdminController` for that reason; the solution architect and the security engineer agreed to split the tag in a change of its own (owner decision 2026-11-14). This is issue #271.

## Traceability

| Artifact | Reference |
|---|---|
| Issue | [#271](https://github.com/open-enterprise-architecture/OEA/issues/271) |
| Requirements | [REQ-158](../../../../requirements/req/REQ-158-deny-by-default-authorization.md) (every operation of the contract authorized, planned ones included), [REQ-196](../../../../requirements/req/REQ-196-user-manual.md) AC3 (API reference from the contract) |
| ADRs | [ADR-013](../../../../adrs/ADR-013-api-style.md) (spec-first contract), [ADR-027](../../../../adrs/ADR-027-project-setup-monorepo.md) (generated interfaces), [ADR-045](../../../../adrs/ADR-045-user-manual.md) rule 4 (API reference) |
| Sprint | not assigned in `docs/sprint-plan.md`; follow-up of PR #270 |
| Screens | none changed |

## What Changes

- **Contract:** the tag `Admin` is replaced by domain tags. Every one of the 44 operations keeps its path, method, operationId, parameters, schemas, responses, `x-oea-authorization` and `x-oea-status`; only its tag changes (design D1):
  - `Visibility` (10): property visibility, override roles, person metatype, person link mapping, history visibility;
  - `Authentication` (12): auth providers, the system administrator account, the password and the second-factor policy;
  - `Service Accounts` (6);
  - `Metamodel Packages` (4): starter packages, package import and export;
  - `Enterprise Continuum` (8, all planned): TRM, continuum configuration and import, conformance;
  - `System Settings` (2, all planned);
  - the two planned shape-palette operations move to the existing tag `Viewpoints`.
- **Convention check:** `check_openapi_conventions.py` requires exactly one tag per operation, declared in the tag list, and no declared tag without an operation (D3).
- **Backend:** `AdminController` is split into one controller per tag with implemented operations, in domain packages; the planned-only tags are implemented by `PlannedOperationsController` (D2). No behavior changes: same responses, authorization, audit and handler-enforced conditions.
- **Manual:** the generated API reference has one page per tag, so the page *Admin* is replaced by *Visibility*, *Authentication*, *Service Accounts* and *Metamodel Packages* (D4). No hand-written page links the reference page *Admin*.

Not part of this change: the planned operations stay planned; `Catalogs`, `SolutionDeltas` and `ApiExceptionHandler` are split in #260.

## Capabilities

### New Capabilities

none

### Modified Capabilities

- `platform/api-contract`: a new requirement "One domain tag per operation".

## Impact

- `api/openapi.yaml`: tags of 44 operations, the tag list.
- `scripts/check_openapi_conventions.py` and its test.
- `backend/src/main/java/io/oea/api/admin/` removed; new controllers in the new packages `io.oea.api.visibility`, `io.oea.api.authentication` and `io.oea.api.serviceaccount` and in the existing `io.oea.api.metamodel` (with `MetamodelPackages` and `StarterPackageCheck`); `PlannedOperationsController` implements two more interfaces; `HandlerEnforcedConditionsTests` references the moved probe constants.
- Clients: none. Generated TypeScript types (`openapi-typescript`) do not depend on tags; paths and operationIds are unchanged.
- Security: none. Authorization is enforced per operation from `x-oea-authorization`, not per tag or controller (security engineer on #271).
