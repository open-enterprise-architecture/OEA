# Tasks

## 1. Contract and convention check

- [x] 1.1 `api/openapi.yaml`: the tags of D1 on the 44 operations and the tag list of D1 (descriptions included); nothing else of an operation changes.

  Verification: the Redocly lint; a diff of the bundle before and after that ignores `tags` shows no difference; `check_openapi_authorization.py` with its test.
- [x] 1.2 `check_openapi_conventions.py` rule of D3 and its test in `test_check_openapi_conventions.py`, parameterized over the tag count: 1 tag passes; 0 tags and 2 tags fail and name the operation; an undeclared tag and a declared tag without operations fail and name the tag; the current contract passes.

## 2. Backend

- [x] 2.1 `VisibilityController`, `AuthenticationController`, `ServiceAccountController` and `MetamodelPackageController` in the packages of D2 with the method bodies, helpers and annotations of `AdminController` unchanged; `MetamodelPackages` and `StarterPackageCheck` in `io.oea.api.metamodel`, `ServiceAccountViews` in `io.oea.api.serviceaccount`; private `principal()` and `versioned(...)` per controller (D2); `PlannedOperationsController` implements `EnterpriseContinuumApi` and `SystemSettingsApi`; `io.oea.api.admin` deleted; `HandlerEnforcedConditionsTests` references `ServiceAccountController`.

  Verification: the instance starts (`OperationCoverageCheck` passes with the unchanged status markers, `StarterPackageCheck` accepts the shipped packages); no reference to `io.oea.api.admin` or `AdminApi` remains in `backend/src`; the full `./mvnw verify` passes without changing a test assertion, including `HandlerEnforcedConditionsTests`, the authorization matrix, the visibility, provider, policy, service-account and package tests and the Cucumber features; an authorized call of `getSystemSettings` (with `settings:manage`) and of `getShapePalette` (with `entity:read`) still answers 501, and without these permissions 403.

## 3. Wrap-up

- [x] 3.1 Manual: `npm test` and the VitePress build in both languages (the generator's self-check) and `check_manual.py`; the reference has the pages *Visibility*, *Authentication*, *Service Accounts* and *Metamodel Packages* and no page *Admin*; no hand-written page links `api/reference/admin`.
- [x] 3.2 Doc sync: no US status, SCREENS.md or `data-model.puml` change (none affected); the Javadoc of `PlannedOperationsController` lists its interfaces correctly.
- [x] 3.3 `python3 scripts/generate_traceability.py --check`, `python3 scripts/validate_links.py`, markdownlint, `openspec validate api-admin-tag-split --strict` and `openspec validate --specs --strict`.
