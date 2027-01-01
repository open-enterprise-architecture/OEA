# Tasks: US-184 Delete a catalog

## 1. Contract

- [x] 1.1 `api/openapi.yaml`: `deleteCatalog` with `deleteDashboard` (at most 100), `CatalogInUseProblem`, `CatalogUpdate.scope`. Redocly lint, conventions, authorization check and its test

## 2. Backend

- [x] 2.1 Schema: right to delete catalogs, index on the catalog of table widgets; `docs/data-model.puml`
- [x] 2.2 Deletion (D1, D5). Tests: shared and personal; missing in list, explorer, tree and portal, entities stay; 403, 404 foreign and unknown, 412, 428; name free again; audit
- [x] 2.3 Dashboards (D2, D3). Tests: named with owner and `canDelete`; deleted together; one missing 409; unaffected and unknown stay; missing right 403; personal ones of others as a number, also when named; administrator; 100 and 101 dashboards, 100 and 101 IDs; widget removed; widget added meanwhile
- [x] 2.4 Scope (D4). Tests: shared and visible, 403 without the permission, 422 back to personal; hints for sharing and deletion

## 3. Frontend

- [x] 3.1 API functions, `CatalogDeleteDialog`, "Share with everyone", scope in the properties panel, texts in both languages, also of the audit event. Tests: every answer with its text, singular and plural, offer only if possible, reload after 412, rights, open page after the deletion
- [x] 3.2 Stories of SCR-020: delete, dashboards named, not possible

## 4. Documentation

- [x] 4.1 US-184 (`done`), REQ-239 (`realized`), REQ-054, UC-06, Catalog, `docs/audit-event-catalog.md`, `docs/screens/SCREENS.md`, `docs/sprint-plan.md`, traceability
- [x] 4.2 Manual en/de: catalogs, dashboards

## 5. Verification

- [x] 5.1 All gates of AGENTS.md "Before Pushing", backend `verify`, unit, story and browser tests, `openspec validate us-184-delete-catalog --strict`
