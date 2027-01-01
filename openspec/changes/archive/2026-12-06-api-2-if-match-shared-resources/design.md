# Design

## Context

The contract has two `If-Match` parameters: `IfMatchHeader` (optional, the 14 metamodel operations since 2026-11-04) and `IfMatchRequiredHeader` (required, every resource added since then: diagrams, dashboards, documentation, organization and lineage model, layers, viewpoints, entity restore, parent and deletion, the diagram settings). Of the implemented `PUT`, `PATCH` and `DELETE` operations, 32 have neither: 30 on shared resources and the 2 own resources under `/me/`. None of the tables behind the 30 has a version column.

The required operations share one behaviour today, implemented three times (`DashboardController`, `DiagramController`, `EntityHistoryController` with the pattern `"(\d{1,9})"`; `MetamodelController` with `"([1-9][0-9]{0,9})"`, which also treats `*` as a missing header). D3 makes it one.

Entities are not part of this change: single-entity writes already require `If-Match` (restore, parent, deletion), and the diagram save carries the entity versions in its body (`expectedVersion`, 409 `entity-version-conflict`).

## Goals / Non-Goals

**Goals:** no lost update on any shared mutable resource; one rule, enforced by a contract check; one behaviour of `If-Match` everywhere.

**Non-Goals:** merging concurrent changes; locking `/me/*`; real-time collaboration (ADR-047); versions for the batch write of entities (`POST /entities/batch`, see Owner Answers).

## Decisions

### D1 – The rule ([ADR-052](../../../../adrs/ADR-052-optimistic-locking-shared-resources.md))

- Every implemented `PUT`, `PATCH` and `DELETE` whose path does not start with `/me/` has `IfMatchRequiredHeader` and the responses 412 and 428.
- A `POST` that changes a resource that carries a version (an action such as a go-live, or the addition of a part stored inside the resource) has `IfMatchRequiredHeader` for that resource. A `POST` that creates an independent resource with its own version has none. The `POST` operations of D2 are the complete list for this change.
- Every representation of a versioned resource carries `version` (integer, minimum 1) in the body; a response that represents exactly one versioned resource also carries the `ETag` `"<version>"`. Two resources are represented as arrays and carry the version only as `ETag` (D2).
- Every change of a versioned resource raises its version by one, also a change made as a side effect of another operation (for example a metamodel decision that changes delta values, or a go-live that changes the plateaus that follow).
- `IfMatchHeader` is removed from the contract.
- `check_openapi_conventions.py` fails on an implemented `PUT`, `PATCH` or `DELETE` outside `/me/` without `IfMatchRequiredHeader`, on any operation with `IfMatchRequiredHeader` but without 412 and 428, and on any use of `IfMatchHeader`. Its test covers a passing and a failing operation of each method, a `/me/` path and a planned operation. The `POST` operations of D2 are not detected mechanically; the review of a contract change checks them.

### D2 – Version carriers (V60)

New columns are `version integer not null default 1 check (version >= 1)`. Existing rows get version 1; a creation returns version 1.

| Resource | Carrier | Operations | Version in |
|---|---|---|---|
| Plateau | `plateaus.version` | `updatePlateau`, `goLivePlateau` (`POST`) | `Plateau` |
| Solution delta | `entity_deltas.version` (its values in `entity_delta_property_values` count as part of it) | `updateSolutionDelta`, `deleteSolutionDelta`, `resolveSolutionDeltaConflicts` (`POST`) | `SolutionDelta` |
| Catalog configuration | `catalogs.version`: columns, joins, saved filters and saved views are arrays in the JSONB `catalogs.config`, not rows | `updateCatalogColumns`, `updateCatalogJoin`, `removeCatalogJoin`, `removeCatalogFilter`, `updateCatalogView`, `removeCatalogView`, `addCatalogJoin`, `addCatalogFilter`, `addCatalogView` (the three `POST`) | `Catalog` |
| Tree folder | `tree_nodes.version`: name, parent and position | `renameTreeNode`, `deleteTreeNode`, `moveTreeNode` | `TreeNode` |
| Tree entry | `tree_node_items.version`: folder and position | `removeTreeNodeItem`, `moveTreeNodeItem` | `TreeNodeItem` |
| Property visibility (modes and roles of all properties) | `visibility_settings.property_visibility_version` (singleton row; the modes are columns of `property_definitions`, the roles rows of `property_visibility_roles`) | `updatePropertyVisibility` | `ETag` only (array) |
| Override roles | `visibility_settings.override_roles_version` (the roles are the flag `authorization_roles.overrides_property_visibility`) | `updatePropertyVisibilityOverride` | `PropertyVisibilityOverride` |
| Person metatype | `visibility_settings.person_metatype_version` | `setPersonMetatype` | `PersonMetatype` |
| History visibility | `visibility_settings.history_visibility_version` (the settings are rows of `history_visibility_settings` per role and metatype) | `updateHistoryVisibility` | `HistoryVisibility` |
| Person link mapping | `person_link_mapping.version` (singleton row) | `updatePersonLinkMapping` | `PersonLinkMapping` |
| OIDC provider | `auth_providers.version` | `updateAuthProvider` | `AuthProvider` |
| IdP group mapping | `idp_group_mappings.version`; a change stored for approval (202) raises it too | `updateIdpGroupMapping`, `deleteIdpGroupMapping` | `IdpGroupMapping` |
| Identity of a person | `person_identities.version`; a login (`last_login_at`) does not raise it | `deletePersonIdentity` | `PersonIdentity` |
| Person and service account | `persons.version`: name, description, status, entity link, and the roles of a service account set through `updateServiceAccount` | `setPersonEntityLink`, `changePersonStatus` (`POST`), `updateServiceAccount`, `deleteServiceAccount` | `Person`, `PersonEntityLinkResult`, `ServiceAccount` |
| Password policy | `system_settings.password_policy_version` (singleton row) | `updatePasswordPolicy` | `PasswordPolicy` |
| Second-factor policy | `system_settings.second_factor_policy_version` | `updateSecondFactorPolicy` | `SecondFactorPolicy` |
| Instance re-import policy | the existing `metamodel_configurations.version` of the instance configuration, which holds `reimport_organization_mappings`; a change of the policy counts as a change of the configuration, as the policy of a metatype counts for the metatype | `updateReimportPolicy` | `ReimportPolicy` |
| Labels of a language | new table `metamodel_label_versions (locale text primary key check (locale in ('de','en','fr','it')), version …)` with one row per locale; the labels are rows of `i18n_entries`. Raised by `updateMetamodelLabels` and by a package import for each locale it writes | `updateMetamodelLabels` | `ETag` only (array) |

That is the 30 `PUT`, `PATCH` and `DELETE` operations and 6 `POST` operations. In the version-carrying schemas, `version` is `readOnly` where the schema is also a request body (`PasswordPolicy`, `SecondFactorPolicy`, `PersonMetatype`, `PersonLinkMapping`, `PropertyVisibilityOverride`, `ReimportPolicy`).

Decisions on the cut:

- **One version per catalog, not per join, filter or view.** They live in one JSON document, and a view marked as default unsets the default of the others, so a per-element version would miss changes. A second tab editing another view of the same catalog gets 412; intended. The three adding `POST` operations therefore need the catalog's `If-Match`.
- **A folder's version does not cover its entries and subfolders.** `createTreeNode` and `addTreeNodeItem` create independent rows and need no `If-Match`. The renumbering of siblings by a move does not raise their versions; only the moved folder or entry is raised.
- **The person version covers the fields of the person row.** Credentials (`setInitialPassword`, `resetPersonPassword`, `resetPersonSecondFactors`, `rotateServiceAccountCredentials`), identities (`createPersonIdentity`) and role assignments (`createRoleAssignment`, `revokeRoleAssignment`) are rows of their own and do not raise it. `changePersonStatus` changes the person row and needs `If-Match`.
- **Visibility settings get one version each**, held in the singleton row `visibility_settings`, so that saving the override roles does not invalidate the open property visibility. `updatePropertyVisibility` does not raise the versions of the property definitions: the metamodel representation of a definition does not include its visibility.
- **Password and second-factor policy get separate versions** in `system_settings`, so that the two forms do not invalidate each other.
- **No `If-Match`** on `POST` operations whose target has no version: `createSolutionDelta`, `goLiveSolution`, `resolveSolutionOpenIssues` (solutions have no version and no implemented operation changes their own fields; see Owner Answers), and the creations.

### D3 – Behaviour of If-Match

One parser in the API layer replaces the three controller copies; one exception handling replaces the per-feature `STALE_VERSION` and `PRECONDITION_REQUIRED` cases where they differ in content:

- **Accepted value:** exactly one strong `ETag` `"<n>"` with `n` from 1 to 2 147 483 647, without leading zero. The header length is bounded by the server's header limit.
- **Missing or empty header:** 428 `urn:oea:problem:precondition-required`, title "If-Match required". Because the header is required in the contract, the request binding raises it: after authentication (401) and the permission check of the contract (403), before the validation of the body (400), the existence check (404) and conditional authorization. A 428 reveals nothing about the resource.
- **Any other value** – a different version, `*`, a weak `ETag` `W/"3"`, a list `"3", "4"`, an unquoted `3`, `"03"`, `"0"`, `"2147483648"`: 412 `urn:oea:problem:stale-version`, title "Changed meanwhile", with the extension `currentVersion`. `*` is not accepted, as on the required operations today; the metamodel loses its exception for `*`.
- **Order with a header present:** the service checks existence (404) and conditional authorization (403, for example `catalog:manage` on a shared catalog) before the version, so that `currentVersion` never reaches a caller without access; the version (412) comes before domain checks (409, 422), as `MetamodelVersions.check` does today.
- **Atomicity:** the check and the write run in one transaction under a lock of the row (or of the metamodel lock where it exists), so two writes with the same version cannot both succeed.
- A rejected write changes nothing and is not audited. A successful write is audited as before; the audit events do not change.

### D4 – Metamodel

The 14 operations with `IfMatchHeader` get `IfMatchRequiredHeader` and 428 (owner decision 2026-12-06): `updateMetamodelConfiguration`, `deleteMetamodelConfiguration`, `updateMetatype`, `deleteMetatype`, `createPropertyMapping`, `deletePropertyMapping`, `updateMetatypeReimportPolicy`, `updateMetatypeParallelChanges`, `updatePropertyCategory`, `deletePropertyCategory`, `updatePropertyDefinition`, `deletePropertyDefinition`, `createEnumValue`, `deleteEnumValue`. Their versions exist (V18, V20). The frontend sends `If-Match` on them already; the parameter `version: number | undefined` of the functions in `api/metamodel.ts` becomes `number`. The tests of "Write without If-Match" change to 428.

### D5 – Exceptions

`/me/preferences` and `/me/second-factors/{credentialId}` stay without `If-Match`: only their owner writes them. The contract check skips paths under `/me/`. Catalogs are not exempt, personal ones included (owner decision 2026-12-06).

### D6 – Frontend

Every API function that calls an operation of D2 or D4 takes the version (`number`, not optional) and sends it as `If-Match`, built as in `write()` of `api/metamodel.ts`; it returns the new version from the body, or from the `ETag` for the two array resources.

| API module | Functions | Screens (components) |
|---|---|---|
| `api/plateaus.ts` | `updatePlateau`, `goLivePlateau` | SCR-065 (`PlateausPage`, `PlateauDialog`), SCR-066 (`PlateauGoLiveDialog`) |
| `api/solutions.ts` | `updateSolutionDelta`, `deleteSolutionDelta`, `resolveDeltaConflicts` | SCR-061 (`SolutionDeltas`, `SolutionDeltaDialog`, `SolutionModifyDialog`), SCR-063 (`DeltaMergeDialog`) |
| `api/catalogs.ts` | `updateCatalogColumns`, `addCatalogJoin`, `updateCatalogJoin`, `removeCatalogJoin`, `addCatalogFilter`, `removeCatalogFilter`, `addCatalogView`, `updateCatalogView`, `removeCatalogView` | SCR-020 (`CatalogPage`, `CatalogColumnsDialog`, `CatalogJoinsDialog`, `CatalogFilterBar`, `CatalogViews`) |
| `api/navigation.ts` | `renameFolder`, `deleteFolder`, `moveTreeNode`, `moveTreeNodeItem`, `removeTreeItem` | SCR-055 (`NavigationTree`, `NavigationFolder`, `MoveToDialog`, `navigation/store.ts`) |
| `api/visibility.ts` | `updatePropertyVisibility`, `updatePersonMetatype`, `updateOverrideRoles` | SCR-032 (`PropertyVisibilityPage`, `PropertyVisibilityDialog`), SCR-040 (`OverrideRolesPage`) |
| `api/organization.ts` | `updatePersonLinkMapping` | SCR-032 (`PersonLinkMappingSection`) |
| `api/history.ts` | `updateHistoryVisibility` | SCR-032 (`HistoryVisibilitySection`) |
| `api/service-accounts.ts` | `updateServiceAccount`, `deleteServiceAccount` | SCR-041 (`ServiceAccountsPage`, `ServiceAccountDialog`) |
| `api/metamodel.ts` | `updateGlobalReimportSetting`, `updateMetamodelLabels`, and the 14 of D4 | SCR-030 (`SettingsSection`, `TranslationsSection`; the dialogs of D4 keep their `CollisionWarning`) |

The OIDC providers, IdP group mappings, persons (identities, entity link, status) and the password and second-factor policies have no screen; they are written through the API only, and the manual covers them (task 4.1).

On 412, a screen shows the notice "Changed by someone else meanwhile" (the existing text `metamodel.collision.title`) with "Reload", keeps what the user entered until they reload, and changes nothing on the server. The notice is one shared component, `components/StaleVersionNotice.vue`, modelled on the stale dialog with "Reload" of SCR-038 (`SystemSettingsPage`) and SCR-069 (`EntityDocumentationPage`); its texts move to a common i18n key in `en.json` and `de.json`. The existing screens keep their own handling (`CollisionWarning` of the metamodel with overwrite and discard, the dashboard's automatic reload); converting them is not part of this change. A tree move rejected with 412 reloads the tree and shows the notice instead of `navigation.moveRejected`. On 428, a screen shows the generic error: it means a client defect.

### D7 – Security

No permission changes. The order of D3 keeps 403 before 412, so a version is never revealed to someone without access; 428 carries no version. Versions are integers, not secrets. Input limits are those of D3.

## Risks / Trade-offs

- **Breaking for API clients:** writes without `If-Match` now fail with 428. Mitigation: the manual shows the version round trip; the 412 and 428 problem details name `If-Match`.
- **More 412s in the UI:** a second tab editing another view of the same catalog, or a status change of a person while another administrator links its entity, gets 412 instead of overwriting. Intended.
- **Role assignments of a service account** made through `createRoleAssignment` do not raise its version; an open "Edit roles" dialog can overwrite them. Accepted: the service-account screen sets roles only through `updateServiceAccount`.
- **Array representations** (property visibility, labels) carry the version only in the `ETag`; clients must read the header there.

## Migration Plan

V60 adds the columns of D2 with default 1 and the table `metamodel_label_versions` with the four locales at version 1, with `GRANT SELECT, UPDATE` to `oea_app` like the other singleton tables. No data changes. Rollback: drop the columns and the table and revert the contract.

## Owner Answers

Answered by the repository owner on 2026-12-06:

1. The go-live of a solution (`goLiveSolution`) and the resolution of its open issues are not refused when someone changed the solution or its deltas since the preview: solutions have no version, and the go-live checks the deltas' conflicts as today.
2. The batch write of entities by external systems (`POST /entities/batch`, upsert) stays without versions: the source system is authoritative (ADR-026).
