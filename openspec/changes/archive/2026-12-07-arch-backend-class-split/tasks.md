# Tasks

## 1. Service splits

- [x] 1.1 `Catalogs` split per D1 into `Catalogs`, `CatalogColumnSettings`, `CatalogJoins`, `CatalogFilters`, `CatalogViews` and the package-private `CatalogSupport`; `CatalogController` uses the new classes. No method body changes beyond the qualified helper calls; every moved public method keeps its `@Transactional`, `CatalogSupport` has none.

  Verification: the catalog integration tests and Cucumber features (columns, joins, filters, views, If-Match, permission and 404 cases) pass without changing an assertion; `Catalogs.java` keeps only the public methods of D1; no bean of the package injects `Catalogs` or a writer from `CatalogSupport`.
- [x] 1.2 `SolutionDeltas` split per D2 into capture and `SolutionDeltaReads` (with `PageQuery`, `Counts`, `Page`); `SolutionController` (list and its paging helpers), `SolutionDiff`, `SolutionEntityDetails` and `SolutionGoLive` use `SolutionDeltaReads`; `SolutionDeltaReads` does not inject `SolutionDeltas`.

  Verification: `SolutionDeltasTests`, the diff, entity-details, go-live and conflict tests (`SolutionConflictsTests` included) and the Cucumber features pass without changing an assertion, including the 404 of an unknown solution or delta and the 422 of a cursor of another query.
- [x] 1.3 `PersonStore.contact(...)` and `PasskeyRegistration` per D4.

  Verification: a store test: an existing person gives its name and email, an unknown id gives empty; `PasskeyTests` additionally asserts that the registration options carry the e-mail as `user.name` and the name as `user.displayName`; the passkey tests and `passkeys.feature` pass otherwise unchanged; `PasskeyRegistration` no longer references `PersonRepository` or `Person`.

## 2. Base exceptions

- [x] 2.1 `InvalidInputException` and `ConflictException` in `app.shared` and their two handlers (D3).

  Verification: a parameterized handler test with test subclasses of the bases: `Kind.REQUEST` gives 400 and `Kind.CONTENT` 422, both `validation-failed` with the subclass title, detail = message and `invalidFields` (empty and non-empty) and without an `errors` member when `errors()` is `null`, with `errors` (`field`, `code`, `message`) when supplied, also when the list is empty; a conflict gives 409 with its problem type, title and detail and no `invalidFields`; each with `application/problem+json`.
- [x] 2.2 The 10 exceptions of the `InvalidInputException` table and the 15 of the `ConflictException` list in D3 extend their base and lose their own handler; the 56 kept handlers stay unchanged. The PR carries both lists as in D3.

  Verification: for each of the 25 converted exceptions a test asserts status, problem type, title and (for the validation ones) `invalidFields`; the PR names the existing test per exception, and a test is added where none asserts the body. The full `./mvnw verify` passes without changing an assertion (`ApiExceptionHandlerTests`, `ContractViolationStatusTests`, every feature test that asserts a problem body); `LayerRules` and `CycleRules` pass; `ApiExceptionHandler` has 58 handlers and no longer imports `app.hierarchy`.

## 3. Wrap-up

- [x] 3.1 `docs/reviews/architecture-2026-11.md`: a status update row for ARCH-5 (resolved for `Catalogs` and `SolutionDeltas`; `CatalogQueryStore` and `MetamodelController` kept, with the reason of D5), ARCH-6 and ARCH-7 (resolved), linking this change.
- [x] 3.2 Doc sync: no US status, SCREENS.md or `data-model.puml` change (none affected).
- [x] 3.3 `python3 scripts/generate_traceability.py --check`, `python3 scripts/validate_links.py`, markdownlint on the changed Markdown, `openspec validate arch-backend-class-split --strict` and `openspec validate --specs --strict`.
