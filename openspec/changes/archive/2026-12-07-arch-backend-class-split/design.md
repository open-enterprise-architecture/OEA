# Design

## Context

Layers and cycles are enforced by `LayerRules` and `CycleRules` (ADR-028, ADR-051): `api` may use `app`, `app` uses `core`; SQL lives in the stores of `core`. `CycleRules` treats every package as a slice, so classes of one package may reference each other freely; `app.shared` already holds cross-feature types (`StaleVersionException`, `Versions`, `InvalidAccessRequestException`) and depends only on `core.shared`, so every `app` package and `api` may use it without a cycle.

- `Catalogs` has 17 public methods: `create`, `list`, `listShared`, `get`, `requireRestore` and `updateColumns`, `addJoin`/`updateJoin`/`removeJoin`, `addFilter`/`removeFilter`, `addView`/`updateView`/`removeView`. The configuration writes are called only by `CatalogController`; `CatalogQueries`, `Dashboards`, `PortalCatalogs` and `PortalController` use `get`, `listShared` and the public records. The private helpers are shared across the parts: the mapping `catalog(StoredCatalog)` (used by every method) needs `columns(...)`, `reachable(...)`, `expressions(...)`, `view(...)` and `checkState(...)` (a stored view's availability); `check(...)` (one filter expression) serves both `addFilter` and `checkState`; the column-list `validate(...)` and `columnsJson(...)` serve both `updateColumns` and the join validation; `expressionsJson(...)` serves filters and views.
- `SolutionDeltas` has `create`, `update`, `delete` (capture) and `list` (public and a package-private variant with a `PropertyAccess.Snapshot`), `get` (read). The private `read(...)` serves both sides: `create` and `update` return the delta read back, `delete` reads it before removing it. Bean users: `SolutionController` (create, update, delete, list), `SolutionDiff` (package-private `list`), `SolutionEntityDetails` and `SolutionGoLive` (`get`). `SolutionLandscape`, `SolutionConflicts`, `SolutionConflictsTests` and the controller use only the nested types. `GoLiveStore` does not use the class.
- `ApiExceptionHandler` has 81 handlers. 25 of them build exactly `problem(status, type, title, ex.getMessage())`, for validation with `invalidFields` (one also with `errors`), for 409 with nothing else.

## Goals / Non-Goals

**Goals:** the four splits of issue #260 without any observable change.

**Non-Goals:** no change of responses, problem types, titles, details, status codes, headers, audit events, transactions or SQL; no split of `CatalogQueryStore` or `MetamodelController` (D5).

## Decisions

### D1 Catalogs split by configuration part

| Class | Content |
|---|---|
| `Catalogs` | public `create`, `list`, `listShared`, `get`, `requireRestore`; keeps the public records and enums (`Catalog`, `Join`, `JoinInput`, `SavedFilter`, `SavedFilterInput`, `FilterExpression`, `SavedView`, `SavedViewInput`, `JoinModeOverride`, `ViewSort`, `Column`, `Endpoint`, `SystemField`, `Scope`, `JoinMode`, `NewCatalog`) and the permission and limit constants, so callers outside the package do not change |
| `CatalogColumnSettings` | public `updateColumns` |
| `CatalogJoins` | public `addJoin`, `updateJoin`, `removeJoin`; the join `validate(...)`, `auditJoin`, `indexOfJoin`, `joinJson` |
| `CatalogFilters` | public `addFilter`, `removeFilter` |
| `CatalogViews` | public `addView`, `updateView`, `removeView`; `writeViews`, `checkView`, `viewJson`, `indexOfView` |
| `CatalogSupport` (package-private `@Component`) | the helpers used by more than one class: `catalog(StoredCatalog)` with `columns(...)`, `view(...)`, `expressions(...)` and `reachable(...)`; `writable(...)`, `person(...)`, `array(...)`; the column-list validation (today the second `validate(...)`, renamed `validateColumns`) and `columnsJson(...)`; `check(...)`, `checkState(...)` and `expressionsJson(...)` |

The mapping lives in `CatalogSupport`, not in `Catalogs`, because every writer returns the mapped catalog and `checkState` is part of the mapping; this keeps all bean dependencies one-way (`Catalogs` and the four writers → `CatalogSupport`, never back). The four writers are `@Service` beans in `io.oea.app.catalog`; every moved public method keeps its `@Transactional` exactly. `CatalogSupport` has no `@Transactional`, so `writable(...)` (with its `findForUpdate` lock) and the mapping run in the caller's transaction as today. Each class injects only what its methods use (`CatalogStore`, `AuditWriter`, `Clock`, `CatalogColumns`, …); `CatalogSupport` takes `CatalogStore`, `CatalogQueryStore`, `PermissionResolver`, `AllowedConnections`, `CatalogColumns` and `Clock`. Method bodies stay as they are apart from the qualified helper calls. `CatalogController` injects the classes it calls. The name `CatalogColumns` is taken by the query columns, hence `CatalogColumnSettings`.

Alternative: move the records into their own files. Rejected for this change: 48 references outside the package would change without improving the split.

### D2 Solution deltas split into capture and read

| Class | Content |
|---|---|
| `SolutionDeltaReads` (`@Service`) | public `list(OeaPrincipal, UUID, PageQuery)` and `get(...)` with their `@Transactional(readOnly = true)`; package-private `list(PropertyAccess.Snapshot, UUID, PageQuery)` (for `SolutionDiff`) and `read(UUID solutionId, UUID deltaId, PropertyAccess.Snapshot)` (for the capture); private the paged `read(...)`, `values(...)`, `changes(...)`, `delta(DeltaRow)`, `status(...)` and `KEY_TYPES`; the records `PageQuery`, `Counts` and `Page` move here |
| `SolutionDeltas` | public `create`, `update`, `delete` with their checks (`requireOpen`, `status`, `rules`, `checkNew`, `checkRetiring`, `inBaseline`, `computeChanges`, `add`, `event`); keeps the types `Type`, `NewDelta`, `Modification`, `Typed`, `Value`, `Change`, `Reference`, `Delta` and the private `Computed` |

Dependencies: `SolutionDeltaReads` takes `DeltaStore`, `DeltaValueStore`, `SolutionStore`, `PropertyAccess`, `CatalogCursors`, `SolutionConflicts` and `SolutionDocumentStore`; `SolutionDeltas` drops `CatalogCursors` and `SolutionConflicts` and injects `SolutionDeltaReads`. The bean dependency is one-way: `SolutionDeltaReads` never injects or calls `SolutionDeltas`, it only uses its nested types, which is no cycle for `CycleRules` (same package) nor for Spring. The three-line `status(...)` lookup exists in both classes rather than making the capture depend on a read helper for its own check.

Callers: `SolutionController` keeps `SolutionDeltas` for create, update and delete and injects `SolutionDeltaReads` for the list; its helpers `pageQuery`, `pageMeta` and `counts` and `SolutionDiff` (`read`, the field `Page.deltas`) switch to `SolutionDeltaReads.PageQuery`, `.Page` and `.Counts`. `SolutionDiff` calls `SolutionDeltaReads.list(snapshot, …)`; `SolutionEntityDetails` and `SolutionGoLive` call `SolutionDeltaReads.get`. `SolutionLandscape`, `SolutionConflicts` and the tests reference only types that stay and do not change.

### D3 Base exceptions

Two abstract, unchecked bases in `io.oea.app.shared`; they depend on nothing but the JDK:

| Base | Response | Members |
|---|---|---|
| `InvalidInputException` | 400 (`Kind.REQUEST`) or 422 (`Kind.CONTENT`), type `validation-failed`, title from the subclass, detail = `getMessage()` | `kind()`, `title()`, `invalidFields()` (always written, may be empty), `errors()` (default `null` = omitted; a non-null list is written, each entry exactly as today `Map.of("field", …, "code", …, "message", …)`), with a nested `record Error(String field, String code, String message)` so that `app.shared` needs no `app.entity.Issue` |
| `ConflictException` | 409, type and title from the subclass, detail = `getMessage()` | `type()`, `title()` |

`ApiExceptionHandler` gets one handler per base. A feature exception extends a base exactly when its current handler builds that response and nothing else. Subclasses keep their constructors, messages and existing getters (`getFields()`, `getInvalidFields()`, `getField()`, `getErrors()` are used outside the handler, e.g. by `DiagramViews` and `DashboardData`) and implement the base members on top. All converted exceptions extend `RuntimeException` today, so no `catch` changes its meaning (`LocalAdminAccount` catches `LastAdminPathException`, `DiagramViews` catches `InvalidHierarchyException`, both by their own type).

There is no `NotFoundException`: no handler maps a feature exception to 404 with its message; not found is thrown as `NoSuchElementException` everywhere and already has one handler with a fixed detail, which is the common not-found mapping. `LineageException` and `ConnectionRejectedException` choose 404 by a reason and stay. A third base would have no subclass (decision of the solution architect, recorded here against the issue's proposal "conflict, not found").

Converted to `InvalidInputException` (10):

| Exception | Kind | Title | `invalidFields()` | `errors()` |
|---|---|---|---|---|
| `shared.InvalidAccessRequestException` | CONTENT | Invalid request | `getFields()` | – |
| `solution.InvalidSolutionException` | CONTENT | Invalid solution | `getFields()` | always, from `getErrors()` |
| `solution.InvalidPlateauException` | CONTENT | Invalid plateau | `getFields()` | – |
| `solution.InvalidSolutionQueryException` | REQUEST | Invalid query | `getFields()` | – |
| `access.InvalidServiceAccountException` | REQUEST | Invalid request | `List.of(getField())` | – |
| `history.InvalidHistoryQueryException` | REQUEST | Invalid query | `getFields()` | – |
| `history.InvalidRestoreSelectionException` | CONTENT | Invalid selection | `List.of("fields")` | – |
| `entity.InvalidDeletionException` | CONTENT | Invalid deletion | `getInvalidFields()` | – |
| `navigation.InvalidTreeException` | CONTENT | Invalid navigation tree change | `getInvalidFields()` | – |
| `hierarchy.InvalidHierarchyException` | CONTENT | Invalid hierarchy change | `getInvalidFields()` | – |

Converted to `ConflictException` (15), type / title: `access.AccessConflictException` (`conflict` / Conflict), `access.InvalidStatusTransitionException` (`invalid-status-transition` / Status change not allowed), `access.PasswordAlreadySetException` (`password-already-set` / Password already set), `access.PasswordPolicyUnsatisfiableException` (`password-policy-unsatisfiable` / Password policy cannot be satisfied), `access.SodConflictException` (`sod-conflict` / Separation of duties conflict), `access.LastAdminPathException` (`last-admin-path` / Last administration path), `access.LastSecondFactorException` (`last-second-factor` / Last second factor), `login.PasskeysUnavailableException` (`passkeys-unavailable` / Passkeys unavailable), `rendering.DiagramRendering.NotConfiguredException` (`rendering-not-configured` / Rendering not configured), `solution.PlateauInUseException` (`plateau-in-use` / Plateau in use), `solution.PlateauNotNextException` (`plateau-not-next` / Plateau not next), `solution.PlateauSolutionException` (`plateau-solution` / Plateau solution), `solution.SolutionCompletedException` (`solution-completed` / Solution completed), `entity.DeletedEntityException` (`entity-deleted` / Entity deleted), `entity.EntityNotDeletedException` (`entity-not-deleted` / Entity not deleted).

Kept with their own handler (56):

| Reason | Exceptions |
|---|---|
| Not a problem document (RFC 6749 body) or Spring/JDK exception | `OAuthRequestException`, `AccessTokens.InvalidClientException`, `MissingServletRequestParameterException`, `MissingRequestHeaderException`, `MethodArgumentNotValidException`, `HttpMessageNotReadableException`, `HandlerMethodValidationException`, `ConstraintViolationException`, `MethodArgumentTypeMismatchException`, `HttpRequestMethodNotSupportedException`, `NoSuchElementException` |
| Status 401, 403, 412, 428, 429, 502 or 503, partly with headers or denial audit | `AccessTokens.ThrottledException`, `InvalidCredentialsException`, `SecondFactorRequiredException`, `SetupPhase.SecondFactorRequiredForAccessException`, `ReauthenticationRequiredException`, `PasswordResets.AdminResetRestrictedException`, `PasswordChange.NoLocalPasswordException`, `PasswordChange.WrongCurrentPasswordException`, `SelfLinkException`, `SelfAdministrationException`, `PermissionDeniedException`, `PreconditionRequiredException`, `StaleEntityVersionException`, `StaleVersionException`, `DiagramRendering.RenderingFailedException`, `CatalogQueryTimeoutException` |
| Own problem type for 400/422, or a fixed detail instead of the message | `InvalidTotpCodeException`, `InvalidPasskeyException`, `PasswordPolicyViolationException`, `NothingToRestoreException`, `InvalidPackageException`, `BatchRejectedException`, `InvalidCatalogQueryException` and `InvalidDeletedEntityQueryException` (detail "The paging or sort parameters are invalid."), `MetamodelChanges.InvalidQueryException` and `MetamodelLabels.UnsupportedLocaleException` (fixed invalid-request body without `invalidFields`) |
| Further members | `MergeRequiredException`, `DocumentationLimitException`, `EntityDeletedException`, `ConnectionNotRestorableException`, `SolutionDecisionRequiredException`, `EntityBlockedException`, `EntityVersionConflictException`, `PackageConflictException`, `AtomicBatchFailedException` (`errors` as `ValidationError` without `invalidFields`) |
| Switches type, status or title by a reason or flag | `ConnectionRejectedException`, `InvalidCatalogException`, `InvalidDashboardException`, `DiagramChangeException`, `LineageException`, `EntityViewException`, `DiagramViewException`, `InvalidBrowserQueryException`, `MetamodelChangeException`, `EntityDocumentationException` |

The handler count drops from 81 to 58. `catalogProblem(...)` and `catalogQueryProblem(...)` stay for the kept handlers; the base handlers build their body with `problem(...)` like the deleted handlers (`ResponseEntity.badRequest()`, `.unprocessableContent()` or `.status(CONFLICT)`), so status, type, title, detail, the presence and order of `invalidFields` and `errors` and the content type `application/problem+json` stay identical.

Alternative: one base with status and type fields. Rejected: two bases make the intent visible at the throw site and keep 409 from carrying validation members.

### D4 One access style for `persons` in passkey registration

`PersonStore` gets `Optional<Contact> contact(long personId)` with `public record Contact(String name, String email)` (one `SELECT name, email FROM persons WHERE id = ?`); `PasskeyRegistration.start` uses `this.personStore.contact(personId).orElseThrow()` instead of `PersonRepository.findById(personId).orElseThrow()` (same `NoSuchElementException` for a missing row), and `PersonRepository` and `Person` are no longer referenced there. JDBC is the access style of the stores in `core` (ADR-051) and `PasskeyRegistration` already reads and writes the WebAuthn user handle through `PersonStore`. The existing `PersonStore.name(long)` is not reused because the options also need the e-mail.

### D5 Not split

`CatalogQueryStore` (968 lines) builds one dynamic query and has one responsibility; `MetamodelController` (842 lines) implements one generated interface (`MetamodelApi`) and could only be split with its tag, which is a contract change. Both stay; the review status in `docs/reviews/architecture-2026-11.md` records this.

## Data Model

No impact on `docs/data-model.puml` or `business-objects/`.

## Risks / Trade-offs

- A converted exception could change its body (e.g. lose `errors`, or gain an empty `invalidFields`) → the parameterized handler test of task 2.1 fixes the bodies of the two bases; task 2.2 requires a test per converted exception that asserts status, type, title and `invalidFields`.
- A moved method could lose its `@Transactional`, its lock or its authorization check → the full suite, the authorization matrix and `LayerRules`/`CycleRules` run unchanged; `CatalogSupport` carries no transaction annotation of its own.
- A Spring bean cycle between the split classes would fail the context start → the dependencies are one-way by D1 and D2.
