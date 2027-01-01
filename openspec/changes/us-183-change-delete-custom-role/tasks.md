# Tasks: US-183 Change and delete a custom authorization role

## 1. Contract

- [ ] 1.1 `api/openapi.yaml`: `updateAuthorizationRole` and `deleteAuthorizationRole` without `x-oea-status` and 501, with `If-Match`, `ETag`, 412, 428, 429 and the errors of D1; `AuthorizationRole.version`, `RoleUsage` in the 409 of the deletion instead of `AuthorizationRole.usage`; `ETag` on `getAuthorizationRole`. Redocly lint, authorization check and its test

## 2. Backend

- [ ] 2.1 Schema: `authorization_roles.version`; `RowVersions.Row.AUTHORIZATION_ROLE`; `docs/data-model.puml`
- [ ] 2.2 Change (D1, D2, D5). Tests: every field alone; no-op; holder loses and gains a permission; name 100/101/0, description 1000/1001, permissions 50/51; unknown permission, SoD-2, SoD-4 by mark and by a service account, mark removed while one holds the role, exempt role; 404 unknown and deleted; 412, 428; audit with old and new values and severity
- [ ] 2.3 Protected roles (D1). Tests: built-in 409 for both operations; own role through a group, an assignment and an assignment that begins later 403 with `authz.denied`; without `role:assign` 403
- [ ] 2.4 Deletion (D3, D4). Tests: each use alone with `usage`; assignment before, at and after its end; revoked assignment, deleted mapping, retired property and history visibility do not block; ID taken; not assignable, not mappable; history of the person; two concurrent transactions
- [ ] 2.5 Four-eyes approval (D2). Tests: 202 with the request, other values at once, holder without a second factor keeps the role, approval, withdrawal, expiry and switching off raise the version, 409 on change and deletion while pending, removal at once, notification with the approval off

## 3. Frontend

- [ ] 3.1 API functions, `RoleDialog` for new and edit, deletion with confirmation (D6), texts in `en.json` and `de.json`, also of the two audit events. Tests: request with version, 202 notice, every rejection with its text, uses in singular and plural, reload after 412, no action on built-in roles, limit of the name
- [ ] 3.2 Stories of SCR-039: edit, delete, role in use, with the accessibility test

## 4. Documentation

- [ ] 4.1 US-183 (`done`), US-143 AC3 (409), REQ-240 (`realized`), UC-23 A9, Authorization Role, `docs/audit-event-catalog.md`, `docs/screens/SCREENS.md`, `docs/sprint-plan.md`, traceability; the owner decisions of 2027-01-01 in US-184 and US-185
- [ ] 4.2 Manual en/de: roles and permissions, four-eyes approval

## 5. Verification

- [ ] 5.1 All gates of AGENTS.md "Before Pushing", backend `verify`, unit, story and browser tests, `openspec validate us-183-change-delete-custom-role --strict`
