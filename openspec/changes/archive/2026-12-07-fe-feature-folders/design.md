# Design

## Context

- `frontend/src/` today: `api/` (31 modules, the client of part 1), `components/` (198 files, 12 feature subfolders plus many files at the root), `pages/` (31 pages with specs and one story), and the top-level folders `dashboard/`, `documentation/`, `drawio/`, `drawio-viewer/`, `entity-details/`, `markdown/`, `metamodel/`, `navigation/`, `rendering/`, `session/`, `setup/`, plus `router/`, `i18n/`, `design-tokens/`, `screens/` (35 screen stories, ADR-031) and `test/` (fakes and helpers). 342 files outside the kept folders and `drawio-viewer/` are mapped below.
- Imports are relative (no path alias). Unit specs sit next to their files (`src/**/*.spec.ts`); screen stories, `test/` fakes and `.storybook/preview.ts` import pages, components, stores and API modules.
- Cross-cutting state: `session/store.ts` (imported by 36 pages, components and modules, by `router/` and by most specs and stories) calls `clearTree` of `navigation/store.ts` on logout; `navigation/store.ts` is the navigation tree of the session, read by the sidebar and by `PlaceInNavigation` on the catalog, diagram and solution pages; `entity-details/store.ts` opens the details modal from every feature through `EntityName`.
- `CatalogPage.vue` (726 lines) parses and writes the route query (`viewOf`, `showView`, `switchMode`, `changeFilters`, `applySaved`, `applyView`, `leaveView`, `switchDeleted`), keeps `PageCursors` and loads the rows (`loadRows` with a route-query watcher). `reloadCatalog` re-reads the catalog configuration after a 412, not the rows.
- `src/api/generated/schema.d.ts` is not tracked; `npm run generate:api` writes it, and both `.gitignore` files and `docs/development.md` name the path.

## Goals / Non-Goals

**Goals:** one folder per feature with the same inner structure; shared code in one place that depends on no feature; the catalog query state in a tested composable; no contract casts left from part 1.

**Non-Goals:** no change of behavior, texts, routes, component names or screen stories' content; no path alias; no splitting of other large pages; no rule against imports between features (see D1).

## Decisions

### D1 Folder structure

```text
src/
  main.ts  style.css     entry points (index.html, .storybook/preview.ts); stay
  app/                   the app shell: App.vue, AppHeader, AppSidebar, SidebarPanels
  features/<feature>/
    api/                 the API modules of the feature
    components/          its .vue components and their specs (subfolders allowed)
    pages/               its routed pages, their specs and stories
    state/               its stores, composables and other .ts modules (subfolders allowed)
  shared/
    api/                 client, csrf, problem, ifMatch, cursors, generated/, and the APIs of shared state
    components/          components without a feature domain
    state/               cross-cutting state and helpers
  router/  i18n/  design-tokens/  screens/  test/  drawio-viewer/   (unchanged)
```

Rules (corrected by the check of the cut; the first draft put every file used by two features into `shared/`, which would have pulled `DiagramCanvas`, the metamodel API and the diagram model into `shared/`):

1. A file belongs to the one feature whose domain it implements, also when other features import it. Features may import from each other's `api/`, `components/` and `state/` (e.g. the portal reads the catalog and dashboard APIs, the entity details modal embeds `LineageView`, a documentation block embeds `DiagramCanvas`). Cycles between features exist today (entity and diagram, documentation and solution, metamodel and access) and are not part of this change.
2. `shared/` holds what has no feature domain or is state of the whole session: the HTTP client and problem handling, the session (store and API), the navigation tree of the session (store and API, because the session store clears it on logout and the shell and three features read it), the entity details state and the entity read API (the details modal is opened from every feature through `EntityName`), the label API used by `i18n/`, the Markdown renderer (documentation and dashboard), and the components `EntityName`, `PlaceInNavigation`, `PropertyValueText` and `StaleVersionNotice`.
3. **`shared/` never imports from `features/` or `app/`.** The mapping below satisfies this for all 342 files (checked against the current import graph, including `import type`, `vi.mock` and dynamic `import()`); a unit test keeps it (task 3.2).
4. `app/` is the composition root of the shell: `App.vue` embeds `EntityDetailsModal` (entity) and `SidebarPanels` embeds `NavigationTree` and `SolutionBrowser` (navigation), so the shell cannot be in `shared/`. Only `main.ts`, screen stories and specs import `app/` (`ServiceAccountsPage.spec.ts` mounts `AppHeader`; allowed for specs).
5. `components/` holds `.vue` files and the specs that mount them; every other `.ts` module of a feature (models, helpers, messages, stores) is in `state/`. A spec moves with the file it tests.
6. File names stay, except the three `store.ts` files that land in `shared/state/` and take the name of their former folder: `session.ts`, `navigation.ts`, `entityDetails.ts`. `metamodel/store.ts` keeps its name in `features/metamodel/state/`.
7. `PropertyInput` is not shared (the first draft listed it): it imports the tag helpers of `components/diagram/dataObjects.ts`, which import the diagram view API and the canvas model. It goes to `features/entity/components/` (editing property values of an entity) and is imported by the solution and diagram features.

### D2 Features

`access` (roles, property and history visibility, override roles, service accounts), `catalog`, `dashboard`, `diagram` (diagrams, diagram view, canvas model), `documentation` (entity and solution documentation, conflicts, Markdown blocks, PlantUML and Mermaid, Draw.io bridge and connection test, rendering settings API and capabilities), `entity` (details modal, property input, history, deletion, deleted entities), `identity` (login, setup, profile, password, second factors, passkeys), `lineage`, `metamodel` (metamodel, organization and lineage model), `navigation` (tree, solution browser), `portal`, `solution` (solutions, deltas, diff, plateaus), `system` (start page with health and starter configuration, system settings).

Corrections to the first draft: Draw.io, PlantUML, Mermaid and the rendering API are used only by documentation blocks and the system settings page, never by the diagram editor, so they belong to `documentation`; `api/entityDeletion.ts` belongs to `entity` although only the diagram uses it today; the start page belongs to `system`.

`drawio-viewer/` stays at `src/drawio-viewer/`: it is a separate bundle (`vite.viewer.config.ts` names `src/drawio-viewer/viewer.ts` as the library entry, an IIFE loaded by `public/drawio-viewer/index.html` in a sandboxed frame) that must not pull app code. The backend (`SecurityConfiguration.VIEWER_PATH`), the CSP and `scripts/csp-smoke.mjs` refer to the URL `/drawio-viewer/`, which does not depend on the source folder; only the import of `protocol.ts` in `DrawioBlock.vue` changes its relative path.

Globs and tools after the move (checked):

- `vite.config.ts` unit project: `src/**/*.spec.ts` and `setupFiles: src/test/setup.ts` find all specs, including `test/sharedResources.spec.ts`.
- `.storybook/main.ts`: `../src/**/*.stories.ts` finds the screen stories, `features/system/pages/StartPage.stories.ts` and `drawio-viewer/viewer.stories.ts`.
- `.storybook/preview.ts` imports `EntityDetailsModal` and the entity details store: its two import paths change (`../src/features/entity/components/EntityDetailsModal.vue`, `../src/shared/state/entityDetails`).
- `tsconfig.app.json` includes `src/**`; `bundled-icons.ts` scans `src/` recursively; `scripts/check_screens.py` and `render-screens.mjs` read only `screens/` and the Storybook build.
- The generated contract types move to `src/shared/api/generated/schema.d.ts`: the path in `package.json` (`generate:api`), `frontend/.gitignore`, the root `.gitignore` and the table in `docs/development.md` change. The file is not tracked, so it is regenerated, not moved.

### D3 `useCatalogQuery`

`features/catalog/state/useCatalogQuery.ts` exports `useCatalogQuery({ catalogId, catalog, canRestore, fetchFn })` (`catalogId: () => string`, `catalog: Ref<Catalog | undefined>` for the join defaults, `canRestore: Ref<boolean>` for `deleted=1`), using `useRoute`/`useRouter` itself. It moves from the page:

- the patterns `UUID`, `SORT`, `MODE`, `PAGE`, `VIEW_ID`, the `View` type, `VIEW_PARAMETERS`, `viewOf` and the computed `view`;
- `showView`, `defaultMode`, `switchMode`, and the URL part of `changeFilters`, `applyView`, `leaveView`, `switchDeleted` (each writes the URL exactly as today);
- `PageCursors`, `latestQuery`, `querying`, `result`, `loadRows` with the cursor fallback, the page-beyond-the-end and 400 recoveries, the route-query watcher (only while the page's path is shown and the catalog is loaded), `hasViewState()` (any of `VIEW_PARAMETERS` in the URL, for the default view) and `reset()` (forget the cursors, clear `result` and `failure`, used by `loadCatalog`);
- the load errors as `failure` (the rate-limit or timeout text) and `missing` (404), which the page maps to its `state`.

It stays in the page: `loadCatalog`, `reloadCatalog` (re-reads the configuration after a 412), `applySaved` (needs the translated filter columns and sets the partly-applied hint; it calls `changeFilters` of the composable with the kept filters), `filterHint` and `notice` (the page clears them before calling `changeFilters`, `applyView` and `switchDeleted`), the restore flow and its `names` map (filled by a watch on `result`), column and value translation, placement, `columnsSaved`, `joinsChanged` and the dialogs. The route query keeps exactly its current parameters and formats, so bookmarked catalog URLs keep working.

### D4 Contract mismatches of part 1

Each finding was checked against the backend:

| Cast | Finding (verified) | Fix |
|---|---|---|
| `createAuthorizationRole` reads the 2xx union `AuthorizationRole \| ApprovalRequest` as a role | `AccessControlController.createAuthorizationRole` answers only 201; no backend code answers 202 or knows `ApprovalRequest` or `privilegedAssignmentApproval`. The same 202 is declared on the implemented `createRoleAssignment`, `createIdpGroupMapping` and `updateIdpGroupMapping` | remove the `202` response from these four implemented operations in `api/openapi.yaml`; their descriptions state that four-eyes approval (US-150) will add it. The planned `updateAuthorizationRole` and the planned approval operations keep `ApprovalRequest`. The generated Java interfaces do not change (they return the 201 types) |
| `version` of the override-role read and update optional | `VisibilityController` always sets `version` (an `int` of `VisibilityOverride.Config`) and the `ETag`. `PropertyVisibilityOverride` is both the request and the response body, so `required: [version]` would make the generated request model reject a PUT without `version` (`useBeanValidation`) | a request schema `PropertyVisibilityOverrideUpdate` (`roles` with the current limits: `maxItems: 20`, `uniqueItems`, `RoleId` items, default `[]`) for `updatePropertyVisibilityOverride`, as `HistoryVisibilityUpdate` does; `PropertyVisibilityOverride` becomes response-only with `required: [roles, version]` and without `readOnly`. `VisibilityController.updatePropertyVisibilityOverride` takes the generated `PropertyVisibilityOverrideUpdate` (signature only) |
| WebAuthn payloads cast with `as never` in `session.ts` | `@simplewebauthn/browser` (ADR-048) already returns the serialized `RegistrationResponseJSON` and `AuthenticationResponseJSON` (Base64URL); the contract's `WebAuthnJson` is an open object (`additionalProperties: true`), which an `interface` type is not assignable to | no serializer: `confirmPasskeyRegistration` takes `RegistrationResponseJSON`, `loginWithPasskeyAssertion` takes `AuthenticationResponseJSON`, the locals in `passkey.ts` are typed so, and one function `webAuthnJson(value)` returns `{ ...value }` typed as `WebAuthnJson` (the body sent is unchanged). The `options as never` casts in `passkey.ts` (contract JSON to the library's option types) are not part of the four and stay |
| `locale` typed as `string` in signatures, cast `as ContractLocale` | the contract types every locale as `de`, `en`, `fr`, `it` (`DocumentLocale`, `LocaleParam`, `DocumentLocaleQuery`); `i18n/index.ts` already has `Language` with the same four values and `currentLanguage(): Language`, which all documentation and label callers use | `ContractLocale` is `components['schemas']['DocumentLocale']`; `client.typecheck.ts` asserts that `Language` and `ContractLocale` are mutually assignable; the `locale` parameters of `labels.ts`, `metamodel.ts`, `entityDocumentation.ts`, `solutionDocumentation.ts` and of `loadLabels`/`startLabels` in `i18n/labels.ts` take `ContractLocale`; a caller that holds a `string` types its source as `Language` (or uses `effectiveLanguage`). No new narrowing function |

None of the four is a backend gap.

## File mapping

Every tracked file under `frontend/src/` outside `router/`, `i18n/`, `design-tokens/`, `screens/`, `test/` and `drawio-viewer/` moves with `git mv` from the path in the right column (relative to `frontend/src/`) into the folder in the left column. The file name stays unless an arrow gives the new one. `main.ts` and `style.css` stay. Generated by resolving every relative import of `src/` and `.storybook/`; the empty source folders are removed.

| Target folder | Files (current path) |
|---|---|
| `app/` | `App.vue`, `components/AppHeader.deleted.spec.ts`, `components/AppHeader.spec.ts`, `components/AppHeader.vue`, `components/AppSidebar.spec.ts`, `components/AppSidebar.vue`, `components/SidebarPanels.vue` |
| `shared/api/` | `api/client.spec.ts`, `api/client.ts`, `api/client.typecheck.ts`, `api/csrf.ts`, `api/cursors.ts`, `api/entityDetails.ts`, `api/ifMatch.ts`, `api/labels.ts`, `api/navigation.ts`, `api/problem.ts`, `api/session.ts` |
| `shared/components/` | `components/EntityName.spec.ts`, `components/EntityName.vue`, `components/PlaceInNavigation.vue`, `components/PropertyValueText.vue`, `components/StaleVersionNotice.spec.ts`, `components/StaleVersionNotice.vue` |
| `shared/state/` | `entity-details/store.ts` → `entityDetails.ts`, `markdown/markdown.spec.ts`, `markdown/markdown.ts`, `navigation/store.ts` → `navigation.ts`, `session/store.ts` → `session.ts` |
| `features/access/api/` | `api/roles.ts`, `api/service-accounts.ts`, `api/visibility.ts` |
| `features/access/components/` | `components/roles/RoleCreateDialog.vue`, `components/service-accounts/ServiceAccountDialog.vue`, `components/visibility/HistoryVisibilitySection.spec.ts`, `components/visibility/HistoryVisibilitySection.vue`, `components/visibility/PersonLinkMappingSection.spec.ts`, `components/visibility/PersonLinkMappingSection.vue`, `components/visibility/PropertyVisibilityDialog.vue` |
| `features/access/pages/` | `pages/AuthorizationRolesPage.spec.ts`, `pages/AuthorizationRolesPage.vue`, `pages/OverrideRolesPage.spec.ts`, `pages/OverrideRolesPage.vue`, `pages/PropertyVisibilityPage.spec.ts`, `pages/PropertyVisibilityPage.vue`, `pages/ServiceAccountsPage.spec.ts`, `pages/ServiceAccountsPage.vue` |
| `features/access/state/` | `components/service-accounts/messages.ts` |
| `features/catalog/api/` | `api/catalogs.spec.ts`, `api/catalogs.ts` |
| `features/catalog/components/` | `components/CatalogColumnsDialog.vue`, `components/CatalogFilterBar.vue`, `components/CatalogJoinsDialog.vue`, `components/CatalogTable.spec.ts`, `components/CatalogTable.vue`, `components/CatalogViews.vue`, `components/CreateCatalogForm.spec.ts`, `components/CreateCatalogForm.vue` |
| `features/catalog/pages/` | `pages/CatalogPage.deleted.spec.ts`, `pages/CatalogPage.spec.ts`, `pages/CatalogPage.vue`, `pages/CatalogsPage.spec.ts`, `pages/CatalogsPage.vue` |
| `features/dashboard/api/` | `api/dashboards.spec.ts`, `api/dashboards.ts` |
| `features/dashboard/components/` | `components/dashboard/ChartWidget.spec.ts`, `components/dashboard/ChartWidget.vue`, `components/dashboard/CreateDashboardForm.spec.ts`, `components/dashboard/CreateDashboardForm.vue`, `components/dashboard/DashboardGrid.spec.ts`, `components/dashboard/DashboardGrid.vue`, `components/dashboard/KpiWidget.spec.ts`, `components/dashboard/KpiWidget.vue`, `components/dashboard/TableWidget.spec.ts`, `components/dashboard/TableWidget.vue`, `components/dashboard/TextWidget.vue`, `components/dashboard/WidgetDialog.spec.ts`, `components/dashboard/WidgetDialog.vue` |
| `features/dashboard/pages/` | `pages/DashboardPage.spec.ts`, `pages/DashboardPage.vue`, `pages/DashboardsPage.spec.ts`, `pages/DashboardsPage.vue` |
| `features/dashboard/state/` | `dashboard/chart.spec.ts`, `dashboard/chart.ts`, `dashboard/chartRuntime.ts`, `dashboard/markdown.spec.ts`, `dashboard/markdown.ts`, `dashboard/useDarkMode.ts` |
| `features/diagram/api/` | `api/diagramView.ts`, `api/diagrams.spec.ts`, `api/diagrams.ts` |
| `features/diagram/components/` | `components/diagram/AddExistingDialog.vue`, `components/diagram/AssignmentDialog.vue`, `components/diagram/ChildrenQuestionDialog.vue`, `components/diagram/ConflictsPanel.vue`, `components/diagram/ConnectedElementDialog.vue`, `components/diagram/ConnectionEdges.vue`, `components/diagram/ConnectionOfferDialog.vue`, `components/diagram/ConnectionTypeDialog.vue`, `components/diagram/DeleteFromRepository.spec.ts`, `components/diagram/DeleteFromRepositoryDialog.vue`, `components/diagram/DiagramAssignments.spec.ts`, `components/diagram/DiagramBpmn.spec.ts`, `components/diagram/DiagramCanvas.spec.ts`, `components/diagram/DiagramCanvas.vue`, `components/diagram/DiagramConnections.spec.ts`, `components/diagram/DiagramDataObjects.spec.ts`, `components/diagram/DiagramDelete.vue`, `components/diagram/DiagramForm.vue`, `components/diagram/DiagramLanes.spec.ts`, `components/diagram/DiagramNConnections.spec.ts`, `components/diagram/DiagramNesting.spec.ts`, `components/diagram/DiagramViewpointChange.spec.ts`, `components/diagram/EntityDetailsPanel.spec.ts`, `components/diagram/EntityDetailsPanel.vue`, `components/diagram/EntityShape.vue`, `components/diagram/NConnectionPanel.spec.ts`, `components/diagram/NConnectionPanel.vue`, `components/diagram/NewParentDialog.vue`, `components/diagram/RemoveContainerDialog.vue`, `components/diagram/ViewpointChangeDialog.vue` |
| `features/diagram/pages/` | `pages/DiagramPage.spec.ts`, `pages/DiagramPage.vue`, `pages/DiagramsPage.spec.ts`, `pages/DiagramsPage.vue` |
| `features/diagram/state/` | `components/diagram/assignments.spec.ts`, `components/diagram/assignments.ts`, `components/diagram/bpmnSymbols.spec.ts`, `components/diagram/bpmnSymbols.ts`, `components/diagram/canvasModel.bpmn.spec.ts`, `components/diagram/canvasModel.lanes.spec.ts`, `components/diagram/canvasModel.nesting.spec.ts`, `components/diagram/canvasModel.spec.ts`, `components/diagram/canvasModel.ts`, `components/diagram/dataObjects.spec.ts`, `components/diagram/dataObjects.ts`, `components/diagram/edgeModel.spec.ts`, `components/diagram/edgeModel.ts`, `components/diagram/nConnections.spec.ts`, `components/diagram/nConnections.ts` |
| `features/documentation/api/` | `api/diagramRendering.ts`, `api/documentationAdapter.ts`, `api/entityDocumentation.ts`, `api/solutionDocumentation.ts` |
| `features/documentation/components/` | `components/documentation/AssignSubjectDialog.vue`, `components/documentation/ChapterEditor.drawio.spec.ts`, `components/documentation/ChapterEditor.spec.ts`, `components/documentation/ChapterEditor.vue`, `components/documentation/ChapterTree.spec.ts`, `components/documentation/ChapterTree.vue`, `components/documentation/DrawioBlock.spec.ts`, `components/documentation/DrawioBlock.vue`, `components/documentation/DrawioEditorModal.spec.ts`, `components/documentation/DrawioEditorModal.vue`, `components/documentation/InsertDiagramDialog.vue`, `components/documentation/MarkdownView.spec.ts`, `components/documentation/MarkdownView.vue`, `components/documentation/MermaidBlock.vue`, `components/documentation/OeaDiagramBlock.vue`, `components/documentation/PlantumlBlock.spec.ts`, `components/documentation/PlantumlBlock.vue`, `components/documentation/VersionsPanel.vue` |
| `features/documentation/pages/` | `pages/DocumentationConflictsPage.spec.ts`, `pages/DocumentationConflictsPage.vue`, `pages/EntityDocumentationPage.plateau.spec.ts`, `pages/EntityDocumentationPage.solution.spec.ts`, `pages/EntityDocumentationPage.spec.ts`, `pages/EntityDocumentationPage.vue` |
| `features/documentation/state/` | `documentation/editor.spec.ts`, `documentation/editor.ts`, `documentation/merge.spec.ts`, `documentation/merge.ts`, `markdown/mermaid.spec.ts`, `markdown/mermaid.ts`, `markdown/plantuml.spec.ts`, `markdown/plantuml.ts` |
| `features/documentation/state/drawio/` | `drawio/bridge.spec.ts`, `drawio/bridge.ts`, `drawio/connectionTest.spec.ts`, `drawio/connectionTest.ts` |
| `features/documentation/state/rendering/` | `rendering/capabilities.ts` |
| `features/entity/api/` | `api/deletedEntities.ts`, `api/entityDeletion.ts`, `api/history.ts` |
| `features/entity/components/` | `components/EntityDetailsModal.documentation.spec.ts`, `components/EntityDetailsModal.spec.ts`, `components/EntityDetailsModal.vue`, `components/PropertyInput.spec.ts`, `components/PropertyInput.vue`, `components/deleted/RestoreEntityDialog.vue`, `components/deleted/RestoreNotice.vue`, `components/history/PartialRestoreWizard.spec.ts`, `components/history/PartialRestoreWizard.vue`, `components/history/RestoreEntityModal.spec.ts`, `components/history/RestoreEntityModal.vue`, `components/history/VersionDiff.vue`, `components/history/VersionState.vue` |
| `features/entity/pages/` | `pages/DeletedEntitiesPage.spec.ts`, `pages/DeletedEntitiesPage.vue`, `pages/EntityHistoryPage.spec.ts`, `pages/EntityHistoryPage.vue` |
| `features/entity/state/` | `components/history/fields.ts` |
| `features/identity/api/` | `api/passkey.ts`, `api/setup.ts` |
| `features/identity/components/` | `components/QrCode.vue` |
| `features/identity/pages/` | `pages/ChangePasswordPage.spec.ts`, `pages/ChangePasswordPage.vue`, `pages/LoginPage.passkey.spec.ts`, `pages/LoginPage.spec.ts`, `pages/LoginPage.vue`, `pages/ProfilePage.spec.ts`, `pages/ProfilePage.vue`, `pages/SecondFactorPage.passkey.spec.ts`, `pages/SecondFactorPage.spec.ts`, `pages/SecondFactorPage.vue`, `pages/SetupPage.spec.ts`, `pages/SetupPage.vue` |
| `features/identity/state/` | `session/secondFactorOffer.ts`, `setup/validation.spec.ts`, `setup/validation.ts` |
| `features/lineage/api/` | `api/lineage.ts` |
| `features/lineage/components/` | `components/lineage/LineageGraph.vue`, `components/lineage/LineageView.vue` |
| `features/lineage/pages/` | `pages/LineagePage.spec.ts`, `pages/LineagePage.vue` |
| `features/lineage/state/` | `components/lineage/lineageLayout.spec.ts`, `components/lineage/lineageLayout.ts` |
| `features/metamodel/api/` | `api/lineageModel.ts`, `api/metamodel.spec.ts`, `api/metamodel.ts`, `api/organization.ts` |
| `features/metamodel/components/` | `components/metamodel/ArchitectureLayerDialog.vue`, `components/metamodel/ArchitectureLayersSection.spec.ts`, `components/metamodel/ArchitectureLayersSection.vue`, `components/metamodel/CategoriesSection.vue`, `components/metamodel/CategoryDialog.vue`, `components/metamodel/ChangesSection.spec.ts`, `components/metamodel/ChangesSection.vue`, `components/metamodel/CollisionWarning.vue`, `components/metamodel/DeleteDialog.spec.ts`, `components/metamodel/DeleteDialog.vue`, `components/metamodel/DiagramSettings.spec.ts`, `components/metamodel/DiagramSettingsSection.vue`, `components/metamodel/DocumentCollectionDialog.vue`, `components/metamodel/DocumentCollectionsSection.spec.ts`, `components/metamodel/DocumentCollectionsSection.vue`, `components/metamodel/LineageModelSection.spec.ts`, `components/metamodel/LineageModelSection.vue`, `components/metamodel/MappingDialog.spec.ts`, `components/metamodel/MappingDialog.vue`, `components/metamodel/MetatypeDetail.spec.ts`, `components/metamodel/MetatypeDetail.vue`, `components/metamodel/MetatypeDialog.spec.ts`, `components/metamodel/MetatypeDialog.vue`, `components/metamodel/MetatypesSection.vue`, `components/metamodel/OrganizationModelSection.spec.ts`, `components/metamodel/OrganizationModelSection.vue`, `components/metamodel/PropertiesSection.vue`, `components/metamodel/PropertyDialog.spec.ts`, `components/metamodel/PropertyDialog.vue`, `components/metamodel/SettingsSection.vue`, `components/metamodel/SolutionDecisions.spec.ts`, `components/metamodel/SolutionDecisions.vue`, `components/metamodel/StarterPackagesSection.spec.ts`, `components/metamodel/StarterPackagesSection.vue`, `components/metamodel/TranslationsSection.vue`, `components/metamodel/ViewpointDialog.vue`, `components/metamodel/ViewpointNotation.spec.ts`, `components/metamodel/ViewpointSummary.vue`, `components/metamodel/ViewpointsSection.spec.ts`, `components/metamodel/ViewpointsSection.vue`, `components/metamodel/VisibilitySummary.vue` |
| `features/metamodel/pages/` | `pages/MetamodelPage.spec.ts`, `pages/MetamodelPage.vue` |
| `features/metamodel/state/` | `components/metamodel/decisions.ts`, `components/metamodel/documentChapterId.ts`, `components/metamodel/messages.ts`, `metamodel/store.ts` |
| `features/navigation/components/` | `components/BrowserNodeRow.vue`, `components/NavigationFolder.vue`, `components/NavigationTree.moves.spec.ts`, `components/NavigationTree.spec.ts`, `components/NavigationTree.vue`, `components/SolutionBrowser.hierarchy.spec.ts`, `components/SolutionBrowser.spec.ts`, `components/SolutionBrowser.vue`, `components/browser/BrowserEntityRow.vue`, `components/browser/DeleteAidDialog.vue`, `components/browser/MoveToDialog.vue`, `components/browser/NewAidDialog.vue` |
| `features/navigation/state/` | `navigation/browserNodes.ts`, `navigation/hierarchyContext.ts`, `navigation/moves.spec.ts`, `navigation/moves.ts` |
| `features/portal/api/` | `api/portal.ts` |
| `features/portal/pages/` | `pages/PortalCatalogPage.spec.ts`, `pages/PortalCatalogPage.vue`, `pages/PortalDashboardPage.spec.ts`, `pages/PortalDashboardPage.vue`, `pages/PortalPage.spec.ts`, `pages/PortalPage.vue` |
| `features/solution/api/` | `api/plateaus.ts`, `api/solutions.ts` |
| `features/solution/components/` | `components/solutions/DeltaMergeDialog.spec.ts`, `components/solutions/DeltaMergeDialog.vue`, `components/solutions/OpenIssuesDialog.spec.ts`, `components/solutions/OpenIssuesDialog.vue`, `components/solutions/PlateauDialog.vue`, `components/solutions/PlateauGoLiveDialog.spec.ts`, `components/solutions/PlateauGoLiveDialog.vue`, `components/solutions/SolutionBaseline.vue`, `components/solutions/SolutionConflicts.vue`, `components/solutions/SolutionCreateDialog.vue`, `components/solutions/SolutionDeltaDialog.spec.ts`, `components/solutions/SolutionDeltaDialog.vue`, `components/solutions/SolutionDeltas.vue`, `components/solutions/SolutionDocumentation.spec.ts`, `components/solutions/SolutionDocumentation.vue`, `components/solutions/SolutionModifyDialog.spec.ts`, `components/solutions/SolutionModifyDialog.vue` |
| `features/solution/pages/` | `pages/PlateausPage.spec.ts`, `pages/PlateausPage.vue`, `pages/SolutionDiffPage.spec.ts`, `pages/SolutionDiffPage.vue`, `pages/SolutionPage.documentation.spec.ts`, `pages/SolutionPage.spec.ts`, `pages/SolutionPage.vue`, `pages/SolutionPlateaus.spec.ts`, `pages/SolutionsPage.spec.ts`, `pages/SolutionsPage.vue` |
| `features/system/api/` | `api/health.ts` |
| `features/system/components/` | `components/StarterConfigurationCard.spec.ts`, `components/StarterConfigurationCard.vue` |
| `features/system/pages/` | `pages/StartPage.spec.ts`, `pages/StartPage.stories.ts`, `pages/StartPage.vue`, `pages/SystemSettingsPage.spec.ts`, `pages/SystemSettingsPage.vue` |
| `test/` | `api/sharedResources.spec.ts` |

Not tracked: `api/generated/schema.d.ts` is regenerated at `shared/api/generated/schema.d.ts` (D2).

Import paths that change outside the moved files: `main.ts` (`./app/App.vue`), `router/index.ts` and `router/guards.ts`, `i18n/labels.ts` (`../shared/api/labels`), all `screens/*.stories.ts` and `test/*.ts` that import moved files, `drawio-viewer/` (none: `protocol.ts` imports nothing), and `.storybook/preview.ts`.

## Data Model

No impact.

## Risks / Trade-offs

- Moving 342 files breaks open branches → the change is done in one PR with `git mv`, so git keeps the history and rebases resolve renames. The moves come first (task group 1), before the D3 and D4 edits; if the orchestrating session commits them separately, `git diff -M` of that commit shows only renames and import lines.
- A wrong relative import compiles only if it points to another existing file → `vue-tsc`, the unit and story tests and the build catch missing modules; no file keeps a duplicate.
- Imports between features stay possible, so the folders show ownership but do not enforce layering beyond `shared/` → enough for ARCH-9 (organization by feature); a feature-level rule would need the cycles resolved first.
- Removing the declared `202` from four operations changes the contract that clients read → no client can receive it today; US-150 adds it back with the behavior.
