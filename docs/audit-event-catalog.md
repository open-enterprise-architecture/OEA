# Audit Event Catalog

**Status:** living document – every change that writes a new event type adds it here
**Background:** [ADR-033](../adrs/ADR-033-audit-trail-hardening.md) §3 and §8, [REQ-175](../requirements/req/REQ-175-security-event-logging.md), business object [audit event](../business-objects/audit-event.md)

All audit records are rows of `audit.events` (with optional details in `audit.event_changes`) and links of one hash chain ([audit hash chain](audit-hash-chain.md)). Event type names are stable; a renamed event type is a new event type.

## Common Fields

| Field | Content |
|---|---|
| `event_type` | Stable name from this catalog |
| `event_category` | `change`, `security`, `access` or `system` |
| `severity` | `info`, `warning`, `high` or `critical` |
| `outcome` | `success`, `failure` or `denied` |
| `occurred_at` | Time of the event (database time, UTC) |
| `source` | `UI`, `API`, `Job`, `Import` or `CLI`; HTTP requests are recorded as `API` until clients are distinguished; `CLI` is a host-side command such as `admin recover` |
| `source_ip` | Remote address of the HTTP request; empty for jobs and commands |
| `request_id` | Correlation ID (`X-Request-Id`), also present in the application log |
| `actor_type` | `person`, `service-account`, `system-admin-account`, `system` or `unauthenticated` |
| `actor_person_id` / `actor_admin_id` | Pseudonymous key of the actor; never names or e-mail addresses |
| `agent_id` | Client ID of the service account that acted, taken only from its access token (ADR-033 §7, REQ-174); empty for every other actor |
| `target_type` / `target_id` | Affected object |
| `entity_id` / `entity_name` | Affected entity for `entity.*` events; the name is denormalized and empty for modeled persons |
| `agent_label` / `agent_run` | Informational values of the headers `X-Agent-Id` and `X-Agent-Run` (control characters removed, at most 100 characters); never used for decisions (ADR-033 §7) |
| `details` | Event-type-specific supplement (JSON); never secrets, tokens, passwords or hashes of them |

## Readers

The whole audit log is read with `audit:read`: in the client and in the web portal (SCR-074, `GET /audit/events`, `GET /audit/events/{id}/changes`, `GET /audit/actors`). The role `auditor` sees the changed properties of every event with old and new values, except those of properties that are restricted for it; restricted values are shown as "Restricted" unless a role of the reader may read the property, and the IP address only in the details of an event. Reading is recorded once per session as `audit.read`. The events of metamodel changes (`metamodel.*`, category `change`) are also read by metamodel administrators (`metamodel:write`) through `GET /metamodel/changes`, with the names of their actors ([US-034](../requirements/user-stories/US-034-audit-log-metamodel.md), ADR-032 amendment 2026-11-05).

## Flood Suppression

Repeated security events of the same type, actor, source address and operation are recorded individually up to 20 per minute; further events of that minute are counted and recorded as one **summary event** of the same type after the minute has ended ([REQ-175](../requirements/req/REQ-175-security-event-logging.md) AC5). It applies to `authz.denied` and to `system.bootstrap-rejected` with reason `throttled`. A summary event has the actor of the suppressed events, the source address but no request ID, no target ID, and the details `summary` (`true`), `suppressedCount`, `windowStart`, `windowEnd` and `operation`. The counters are kept in memory of the backend; on a regular shutdown, open windows are written as summaries.

## Event Types

### `system.bootstrapped`

Local bootstrapping completed (UC-02, [REQ-016](../requirements/req/REQ-016-audit-log-bootstrapping.md)).

| Field | Value |
|---|---|
| Category / severity / outcome | `security` / `high` / `success` |
| Actor | `system-admin-account` – the account just created |
| Target | `system-admin-account`, ID of the account |
| Details | `mode` (`local`), `instanceSlug` (no login name: ADR-033 §3) |

### `system.bootstrap-rejected`

A bootstrapping attempt was rejected (REQ-015, REQ-016, REQ-017).

| Field | Value |
|---|---|
| Category / severity / outcome | `security` / `warning` / `denied` |
| Actor | `unauthenticated` |
| Target | – |
| Details | `mode` (`local`), `reason` (`invalid-setup-token`, `already-bootstrapped`, `validation-failed` or `throttled`: the source address is throttled after too many wrong setup tokens, REQ-168), `fields` (names of invalid fields for `validation-failed`); `throttled` rejections are subject to the [flood suppression](#flood-suppression) with the operation `completeSetup` |

### `audit.checkpoint`

Checkpoint of the chain head; its `chain_seq` and `record_hash` are also written to the application log (ADR-033 §6).

| Field | Value |
|---|---|
| Category / severity / outcome | `system` / `info` / `success` |
| Actor | `system` |
| Source | `Job` |
| Target / details | – |

### `audit.read`

The audit log was read ([US-182](../requirements/user-stories/US-182-read-audit-log.md), [REQ-228](../requirements/req/REQ-228-audit-log-view.md), [REQ-175](../requirements/req/REQ-175-security-event-logging.md); change us-182-read-audit-log D4). Recorded **once per session** (service accounts: once per access token), by the first valid `listAuditEvents` or `getAuditEventChanges` request after the permission check and the validation of the parameters and before the read, so that the first page contains the event. A 404 or a time limit (503) after that keeps the event; a rejected request (400, 401, 403) records none, and `searchAuditActors` records none. The session mark (`sessions.audit_read_recorded_at`, `access_tokens.audit_read_recorded_at`) and the event are written in one transaction; when it fails the answer is 500 and the next read records again.

| Field | Value |
|---|---|
| Category / severity / outcome | `access` / `info` / `success` |
| Actor | the reader (person, service account or local administrator) |
| Target | `audit-log`, no target ID |
| Details | – |

### `auth.login`

Successful login of the local system admin account (US-013 AC2), of a person with a password (US-011) or of a person through an identity provider (US-001, [REQ-005](../requirements/req/REQ-005-audit-log-login.md), REQ-175).

| Field | Value |
|---|---|
| Category / severity / outcome | `security` / `info` / `success` |
| Actor | `system-admin-account` or `person` |
| Target | `session`, ID of the new session |
| Details | Local login of the system admin account: `method` (`password` or `password-totp`), `setupPhase` (`true` if the login needed no second factor, [ADR-042](../adrs/ADR-042-setup-phase-without-second-factor.md)). Password login of a person ([US-011](../requirements/user-stories/US-011-password-minimal.md)): `method` (`password`, `password-totp` after the TOTP step, [US-010](../requirements/user-stories/US-010-totp-login.md), `password-passkey` after the passkey step, or `passkey` for the passwordless login, [US-009](../requirements/user-stories/US-009-passkey-login.md)), `secondFactor`, `temporaryPassword` (`true` for an initial or reset password), `passwordExpired` (`true` if the self-chosen password exceeded the expiry of the password policy, [US-027](../requirements/user-stories/US-027-configure-password-policies.md)); the session must change the password first if either is `true`. OIDC login: `method` (`oidc`), `providerId`, `secondFactor` (from `amr`) |

### `auth.login-failed`

Rejected local login step ([REQ-168](../requirements/req/REQ-168-local-auth-throttling.md), REQ-175). Written independently of the request transaction; contains no login name, so unknown and existing names cannot be told apart.

| Field | Value |
|---|---|
| Category / severity / outcome | `security` / `warning` / `failure` |
| Actor | `unauthenticated` |
| Target | – |
| Details | Local login: `reason` (`invalid-credentials` for the password step, including throttled attempts; `wrong-second-factor` for the TOTP or passkey step). Passwordless passkey login ([US-009](../requirements/user-stories/US-009-passkey-login.md)): `method` (`passkey`), `reason` (`invalid-credentials` for every failure, including an unknown passkey and a throttled address). OIDC login: `mechanism` (`oidc`), `providerId` if known, `reason` (`state-invalid`, `cancelled`, `provider-error`, `provider-unavailable`, `token-invalid`, `token-revoked`, `validation-unavailable`, `identity-unknown`, `person-not-active`); `token-revoked` and `validation-unavailable` come from the online token validation ([US-001](../requirements/user-stories/US-001-oidc-login.md) AC4): the userinfo endpoint answered 401, or could not confirm the token; `token-invalid` also covers a userinfo answer with another `sub` |

### `auth.throttled`

A login name or a source address reached its throttling threshold (REQ-168), or an authenticated principal reached a rate limit (REQ-186); written once per lock or limit window, not for every throttled attempt.

| Field | Value |
|---|---|
| Category / severity / outcome | `security` / `warning` / `denied` |
| Actor | `unauthenticated` for the scopes `account` and `address`; the throttled principal for the scope `principal` |
| Target | – |
| Details | `scope` (`account`: 5 failures of one login name within 15 minutes; `address`: 100 failures of local logins and setup-token attempts from one source address within 10 minutes; `principal`: the principal reached a rate limit), for `principal` also `limit` (`requests`, `entity-batch`, `analysis-export`, `catalog-export` or `personal-data-export`) and `limitPerMinute` |

### `auth.logout`

A session was ended by its principal ([REQ-164](../requirements/req/REQ-164-session-termination-revocation.md) AC1).

| Field | Value |
|---|---|
| Category / severity / outcome | `security` / `info` / `success` |
| Actor | the principal of the session |
| Target | `session`, ID of the session |
| Details | – |

### `auth.idp-roles-derived`

Roles derived from IdP group mappings for a session, at login and whenever a re-evaluation changes the set ([US-147](../requirements/user-stories/US-147-map-idp-group-to-role.md), ADR-032 DM-10).

| Field | Value |
|---|---|
| Category / severity / outcome | `security` / `info` / `success` |
| Actor | `person` – the session's person |
| Target | `session`, ID of the session |
| Details | `trigger` (`login` or `refresh`), `roles` (role IDs), `mappings` (mapping IDs), `groupsClaim` (`present`, `missing`, `truncated` or the reason of a withdrawal) |

### `auth.idp-groups-unusable`

The group claims of an IdP session could not be used, so no IdP-derived role applies (fail closed, US-147 AC3, REQ-165).

| Field | Value |
|---|---|
| Category / severity / outcome | `security` / `warning` / `failure` |
| Actor | `person` – the session's person |
| Target | `session`, ID of the session |
| Details | `reason` (`missing` or `truncated` groups claim, `idp-unreachable`, `refresh-unavailable`) |

### `session.revoked`

A session was ended by the system ([REQ-164](../requirements/req/REQ-164-session-termination-revocation.md), REQ-165); logouts are `auth.logout`.

| Field | Value |
|---|---|
| Category / severity / outcome | `security` / `info` / `success` |
| Actor | `system` |
| Target | `session`, ID of the session |
| Details | `reason` (`idp-refresh-failed`: the IdP refresh token expired or was rejected; `person-status-change`, `password-reset` and `factor-reset`: ended by an administrator, who is then the actor) |

### `authz.denied`

A request was refused with 403 by an authorization decision ([REQ-175](../requirements/req/REQ-175-security-event-logging.md) AC1, ADR-032 §8): a permission declared by the contract is missing, a permission of a contract condition is missing, the setup phase requires a second factor, or a separation-of-duties rule applies. Subject to the [flood suppression](#flood-suppression). Not written for requests to operations without a contract declaration and for rejections of the CSRF/`Origin` check.

| Field | Value |
|---|---|
| Category / severity / outcome | `security` / `warning` / `denied` |
| Actor | the requesting principal |
| Target | `target_id`: the path variable `id` of the request, or its only path variable, if any; `target_type`: the affected object type where the decision knows it, e.g. `idp-group-mapping` |
| Details | `reason` (`missing-permission`, `condition`, `second-factor-required`, `self-administration`: SoD-1, US-147 AC5, `admin-reset-restricted`: a password or factor reset of an administrator by someone else than the system admin account, REQ-173 AC3, `sod-4`: a role not assignable to service accounts in a service account request, with the 422 of that request, ADR-032 SoD-4, `self-approval`: an approval or rejection of a four-eyes request by the requester, the assignee, a member of the mapped group or a holder of the role, or `approver-not-person`: the local system admin account deciding on a request of someone else, both with the target `approval-request` and the ID of the request, US-150), `operation` (operation ID of the contract); summary events additionally `summary`, `suppressedCount`, `windowStart`, `windowEnd` |

### `auth.factor-added`

A second factor was enrolled and confirmed by the system admin account ([REQ-171](../requirements/req/REQ-171-mfa-privileged-accounts.md)) or a person ([US-021](../requirements/user-stories/US-021-totp-enrollment.md), REQ-025 AC1).

| Field | Value |
|---|---|
| Category / severity / outcome | `security` / `high` / `success` |
| Actor | the account or person that enrolled the factor |
| Target | `credential`, ID of the local credential |
| Details | `type` (`totp` or `passkey`, [US-022](../requirements/user-stories/US-022-passkey-enrollment.md)), `label`; never the secret, a code or a public key |

### `auth.factor-enrollment-failed`

The confirmation of a TOTP enrollment failed ([US-024](../requirements/user-stories/US-024-audit-log-enrollment.md), REQ-025 AC2). Written in its own transaction.

| Field | Value |
|---|---|
| Category / severity / outcome | `security` / `warning` / `failure` |
| Actor | the account or person that confirmed |
| Target | `credential`, ID of the pending credential as sent |
| Details | `type` (`totp` or `passkey`), `reason` (`invalid-code`: wrong code, the enrollment stays pending; `verification-failed`: the passkey response failed the WebAuthn verification, the registration is used up; `enrollment-expired`: unknown, foreign or expired enrollment); never the secret, a code or a public key |

### `auth.factor-removed`

A principal removed one of its own second factors (change `us-021-person-totp`); the other sessions of the principal were revoked.

| Field | Value |
|---|---|
| Category / severity / outcome | `security` / `high` / `success` |
| Actor | the principal itself |
| Target | `credential`, ID of the removed credential |
| Details | `type`, `label`, `otherSessionsRevoked` (count) |

### `system.setup-phase-ended`

The first action that gives another identity access ended the setup phase ([ADR-042](../adrs/ADR-042-setup-phase-without-second-factor.md)).

| Field | Value |
|---|---|
| Category / severity / outcome | `security` / `high` / `success` |
| Actor | `system-admin-account` |
| Target | `system-settings`, `1` |
| Details | `triggeringAction` (`identity-binding`, `idp-group-mapping`, `role-assignment` or `service-account`) |

### `system-admin-account.deactivated`

The local system admin account was deactivated, or the deactivation was refused because it is the last usable path to `system-admin` ([US-019](../requirements/user-stories/US-019-disable-local-admin.md), ADR-032 SoD-7).

| Field | Value |
|---|---|
| Category / severity / outcome | `security` / `high` / `success`, or `security` / `warning` / `denied` |
| Actor | the administrator |
| Target | `system-admin-account`, ID of the account |
| Details | `sessionsRevoked` (count) on success; `reason` (`last-admin-path`) on denial |

### `system.admin-recovered`

The break-glass command `admin recover` restored the local system admin account after a complete lockout ([REQ-173](../requirements/req/REQ-173-account-recovery-temporary-passwords.md) AC4, UC-02 E4).

| Field | Value |
|---|---|
| Category / severity / outcome | `security` / `high` / `success` |
| Source | `CLI`, without source address and request ID |
| Actor | `system` (the operator is not an OEA principal) |
| Target | `system-admin-account`, ID of the account |
| Details | `reactivated`, `secondFactorReplaced`, `sessionsRevoked` (count); never the password or the TOTP secret |

### `role.created`

A custom authorization role was created ([US-151](../requirements/user-stories/US-151-define-custom-authorization-role.md), UC-23 A5; change us-128-override-role-list D4).

| Field | Value |
|---|---|
| Category / severity / outcome | `security` / `high` for a privileged role, otherwise `info` / `success` |
| Actor | the person with `role:assign` |
| Target | `authorization-role`, ID of the role |
| Details | `name`, `permissions` (the approved ones), `assignableToServiceAccounts`, `privileged`; `pendingPermissions` when administrative permissions wait for the approval of a second administrator (US-150) |

### `role.changed`

A custom authorization role was changed ([US-183](../requirements/user-stories/US-183-change-delete-custom-role.md), [REQ-240](../requirements/req/REQ-240-change-delete-custom-role.md), UC-23 A9; change us-183-change-delete-custom-role D5). A request that changes nothing writes no event.

| Field | Value |
|---|---|
| Category / severity / outcome | `security` / `high` if the role was or is privileged, otherwise `info` / `success` |
| Actor | the person with `role:assign` |
| Target | `authorization-role`, ID of the role |
| Details | `old`, `new`: each only with the changed ones of `name`, `permissions` (the approved ones) and `assignableToServiceAccounts`; `descriptionChanged`; `pendingPermissions` when added administrative permissions wait for the approval of a second administrator (US-150); `privileged` |

### `role.deleted`

A custom authorization role that nothing used was deleted ([US-183](../requirements/user-stories/US-183-change-delete-custom-role.md), REQ-240).

| Field | Value |
|---|---|
| Category / severity / outcome | `security` / `high` for a privileged role, otherwise `info` / `success` |
| Actor | the person with `role:assign` |
| Target | `authorization-role`, ID of the role |
| Details | `name`, `permissions` at the deletion |

### `role.assigned`

A role was assigned locally to a person ([US-144](../requirements/user-stories/US-144-assign-and-revoke-local-role.md), ADR-032 §7).

| Field | Value |
|---|---|
| Category / severity / outcome | `security` / `high` for a privileged role, otherwise `info` / `success` |
| Actor | the administrator |
| Target | `role-assignment`, ID of the assignment |
| Details | `personId`, `roleId`, `validFrom`, `validTo` if set, `reason` if set, `sodConflict`; for an assignment approved by a second administrator also `approvalRequestId` and `approvedBy` (the event is written at the approval, the actor is the approver, US-150) |

### `role.revoked`

A local assignment was revoked; all sessions of the person were revoked with it (REQ-164).

| Field | Value |
|---|---|
| Category / severity / outcome | `security` / `high` for a privileged role, otherwise `info` / `success` |
| Actor | the administrator |
| Target | `role-assignment`, ID of the assignment |
| Details | `personId`, `roleId`, `reason` if given, `sessionsRevoked` (count) |

### `role.assignment-expired`

A local assignment reached its `validTo`; written once by a job that runs every minute. The role stops applying at `validTo` regardless of when the event is written.

| Field | Value |
|---|---|
| Category / severity / outcome | `security` / `info` / `success` |
| Source | `Job` |
| Actor | `system` |
| Target | `role-assignment`, ID of the assignment |
| Details | `personId`, `roleId`, `validTo` |

### `auth-provider.changed`

An OIDC provider was created or changed through the admin API (REQ-175, [REQ-188](../requirements/req/REQ-188-secrets-key-management.md)).

| Field | Value |
|---|---|
| Category / severity / outcome | `security` / `high` / `success` |
| Actor | the administrator |
| Target | `auth-provider`, ID of the provider |
| Details | `action` (`created` or `updated`), `issuer`, `enabled`, `onlineTokenValidation`, `clientSecretChanged`; never the client secret |

### `person.created`

A person was created in status `invited` (pre-provisioning).

| Field | Value |
|---|---|
| Category / severity / outcome | `security` / `info` / `success` |
| Actor | the administrator |
| Target | `person`, ID of the person |
| Details | `status` (`invited`); no name or e-mail address (ADR-033 §3) |

### `person.activated`

The first successful login of an invited person changed its status to `active` ([REQ-007](../requirements/req/REQ-007-lifecycle-transition-invited-active.md)).

| Field | Value |
|---|---|
| Category / severity / outcome | `security` / `info` / `success` |
| Actor | `person` – the person itself |
| Target | `person`, ID of the person |
| Details | `trigger` (`first-login`) |

### `person.status-changed`

An administrator changed the status of a person ([US-148](../requirements/user-stories/US-148-revoke-access-on-offboarding.md), REQ-164 AC2). The ended sessions are recorded as `session.revoked` (reason `person-status-change`), the revoked assignments of an offboarding as `role.revoked` (reason `offboarding`).

| Field | Value |
|---|---|
| Category / severity / outcome | `security` / `high` (`info` for the return to `active`) / `success` |
| Actor | the administrator |
| Target | `person`, ID of the person |
| Details | `from`, `to`, `reason` if given, `sessionsRevoked`, `assignmentsRevoked` (counts) |

### `person.password-set`

An administrator set the initial password of a person ([US-023](../requirements/user-stories/US-023-initial-password-admin.md), REQ-024).

| Field | Value |
|---|---|
| Category / severity / outcome | `security` / `high` / `success` |
| Actor | the administrator |
| Target | `person`, ID of the person |
| Details | `origin` (`initial`), `expiresAt`, `generated` (`true` if OEA generated the password, [US-026](../requirements/user-stories/US-026-password-generator.md)); never the password |

### `person.account-linked`

An administrator linked a person account to the element that represents the person in the model, or removed the link ([REQ-127](../requirements/req/REQ-127-property-visibility-enforcement-connection-scoped.md), ADR-032 DM-7; change us-127-connection-scoped-visibility D3). The link anchors connection-scoped visibility. A refused link of the own account is recorded as `authz.denied` (reason `self-administration`).

| Field | Value |
|---|---|
| Category / severity / outcome | `security` / `warning` / `success` |
| Actor | the person with `person:manage` |
| Target | `person`, ID of the person |
| Details | `oldEntityId`, `newEntityId` (empty without a link), `source`: `manual` for the link of an administrator, `mapping` for the link derived from the account mapping (change us-075-lane-assignments D5) |

A link through the account mapping is written in the transaction of the change that causes it (a value of the mapping property, the deletion or restore of an element, an identity binding, the status of an account, the mapping or the person metatype); its actor is the person of that request, and `system` when no request is involved. Such a change is refused when it would link the own account of the actor (SoD-1): `authz.denied` with the reason `self-administration`, and nothing changes.

### `person.password-reset`

An administrator reset the local password of a person ([US-030](../requirements/user-stories/US-030-password-reset-by-admin.md), REQ-031): the old password was revoked and replaced by a generated temporary one. The ended sessions are recorded as `session.revoked` (reason `password-reset`). A refused reset of an administrator is recorded as `authz.denied` (reason `admin-reset-restricted`).

| Field | Value |
|---|---|
| Category / severity / outcome | `security` / `high` / `success` |
| Actor | the administrator |
| Target | `person`, ID of the person |
| Details | `expiresAt`, `sessionsRevoked` (count), `reason` if given; never the password |

### `person.second-factors-reset`

An administrator reset the second factors of a person who lost every device ([REQ-173](../requirements/req/REQ-173-account-recovery-temporary-passwords.md) AC5). The ended sessions are recorded as `session.revoked` (reason `factor-reset`). A refused reset of an administrator is recorded as `authz.denied` (reason `admin-reset-restricted`).

| Field | Value |
|---|---|
| Category / severity / outcome | `security` / `high` / `success` |
| Actor | the administrator |
| Target | `person`, ID of the person |
| Details | `credentialsRevoked`, `sessionsRevoked` (counts), `reason` if given |

### `person.data-exported`

The personal data of a person was exported as a file ([US-185](../requirements/user-stories/US-185-export-personal-data.md), [REQ-189](../requirements/req/REQ-189-data-subject-rights-persons.md) AC1 AC8); written before the file is sent. A rejected export writes no event; a value read through an override role is recorded as `property-override-access` with the channel `personal-data`.

| Field | Value |
|---|---|
| Category / severity / outcome | `access` / `info` / `success` |
| Actor | the exporting person |
| Target | `person`, ID of the person; `entity`, ID of the element, for a person without an account |
| Details | `own` (`true` for the export of the own data); never the content or a name |

### `settings.second-factor-policy-changed`

An administrator changed the enforcement of a second factor or the exempt roles ([US-031](../requirements/user-stories/US-031-configure-2fa-enforcement.md), [US-028](../requirements/user-stories/US-028-role-based-2fa-exemption.md), REQ-020, REQ-029).

| Field | Value |
|---|---|
| Category / severity / outcome | `security` / `high` / `success` |
| Actor | the administrator |
| Target | `settings`, `second-factor-policy` |
| Details | `old`, `new`: each with `enforced` and `exemptRoles` |

### `settings.password-policy-changed`

An administrator changed the password policy or the switch of password login of persons ([US-027](../requirements/user-stories/US-027-configure-password-policies.md), REQ-028).

| Field | Value |
|---|---|
| Category / severity / outcome | `security` / `high` / `success` |
| Actor | the administrator |
| Target | `settings`, `password-policy` |
| Details | `old`, `new`: each with `minLength`, `requireUppercase`, `requireLowercase`, `requireDigits`, `requireSpecialChars`, `expiryDays`, `historyCount`, `personPasswordLogin` |

### `settings.diagram-rendering-changed`

An administrator changed the PlantUML server URL, its allowed internal hosts, the Draw.io editor URL or the switch "Entity search in Draw.io labels" (changes us-078-plantuml-drawio and us-077-drawio-entity-search, REQ-178, REQ-078). A write that changes nothing and a rejected write are not audited; neither are the connection test of the PlantUML server and the rendering of PlantUML source.

| Field | Value |
|---|---|
| Category / severity / outcome | `security` / `high` / `success` |
| Actor | the administrator |
| Target | `diagram-rendering`, `1` |
| Details | `old`, `new`: each only with the changed fields of `plantumlServerUrl`, `allowedHosts`, `drawioEditorUrl` and `drawioEntitySearch` (boolean); the URLs are not secret, because user info is rejected |

### `settings.spell-checking-changed`

An administrator changed the LanguageTool server URL or its allowed internal hosts (change us-082-spell-checking, REQ-080 AC3 AC6, REQ-178). A write that changes nothing and a rejected write are not audited; neither are the connection test of the server, the check of a text (the text is never logged or stored) and the spell checking preferences of a person.

| Field | Value |
|---|---|
| Category / severity / outcome | `security` / `high` / `success` |
| Actor | the administrator |
| Target | `spell-checking`, `1` |
| Details | `old`, `new`: each only with the changed fields of `languageToolUrl` and `allowedHosts`; the URL is not secret, because user info is rejected |

### `settings.privileged-change-approval-changed`

An administrator switched four-eyes approval on or off or changed its timeout (change us-150-four-eyes-approval, [US-150](../requirements/user-stories/US-150-four-eyes-approval-privileged-assignment.md), REQ-194). A write that changes nothing and a rejected write are not audited.

| Field | Value |
|---|---|
| Category / severity / outcome | `security` / `high` / `success` |
| Actor | the administrator with `settings:manage` |
| Target | `settings`, `privileged-change-approval` |
| Details | `old`, `new`: each with `enabled` and `timeoutDays`; `cancelledCount`: the pending requests cancelled by switching off (0 otherwise) |

### `settings.portal-release-changed`

An administrator changed the release of the repository or of the notes of its diagrams for the web portal (change us-186-portal-release, [US-186](../requirements/user-stories/US-186-release-repository-for-portal.md), REQ-242). A write that changes nothing and a rejected write are not audited.

| Field | Value |
|---|---|
| Category / severity / outcome | `security` / `high` / `success` |
| Actor | the administrator with `settings:manage` |
| Target | `settings`, `portal-release` |
| Details | `old`, `new`: each with `repositoryReleased` and `notesReleased` |

### `approval.requested`

A privileged change waits for the approval of a second administrator: a role assignment, an IdP group mapping to a privileged role (new or widened) or the administrative permissions of a new role (US-150, REQ-194). The change itself writes no effect event until the approval.

| Field | Value |
|---|---|
| Category / severity / outcome | `security` / `high` / `success` |
| Actor | the requester (a person or the local system admin account) |
| Target | `approval-request`, ID of the request |
| Details | `kind` (`role-assignment`, `idp-group-mapping`, `role-permission`), `roleId`, `expiresAt`, `timeoutDays`; for an assignment `personId`, `assignmentId`, `validFrom`, `validTo`, `reason`, `sodConflict`; for a mapping `idpGroupMappingId`, `authProviderId`, `groupIdentifier`, `proposedRoleId`, `active`; for permissions `permissions` |

### `approval.approved`

A second administrator approved a request; the effect (`role.assigned`, `idp-mapping.created` or `idp-mapping.changed`, `role.permissions-approved`) is written in the same transaction with `approvalRequestId`.

| Field | Value |
|---|---|
| Category / severity / outcome | `security` / `high` / `success` |
| Actor | the approver (a person) |
| Target | `approval-request`, ID of the request |
| Details | the details of `approval.requested`, `requestedBy` (name), `reason` if given; for an assignment `sodConflict` as it is at the approval |

### `approval.rejected`

A request was rejected by an administrator, or withdrawn by its requester (US-150, REQ-194). The pending part of the change is removed: the assignment is rejected, the pending permissions are deleted, a new mapping is rejected and soft-deleted.

| Field | Value |
|---|---|
| Category / severity / outcome | `security` / `high` / `success` |
| Actor | the administrator or the requester |
| Target | `approval-request`, ID of the request |
| Details | the details of `approval.requested`, `requestedBy` (name), `withdrawn` (true if the requester rejected the own request), `reason` |

### `approval.expired`

A request was not decided before `expiresAt` (US-150, REQ-194). Written by the job that runs every minute, or by a decision that finds the request past its expiry; the decision itself is then refused with 409.

| Field | Value |
|---|---|
| Category / severity / outcome | `security` / `high` / `success` |
| Actor | `system` |
| Source | `Job` |
| Target | `approval-request`, ID of the request |
| Details | the details of `approval.requested`, `requestedAt`, `expiresAt` |

### `approval.cancelled`

A pending request was cancelled without a decision (US-150, REQ-194): by switching four-eyes approval off, or because its IdP group mapping was deactivated or deleted meanwhile.

| Field | Value |
|---|---|
| Category / severity / outcome | `security` / `high` / `success` |
| Actor | the administrator who caused it |
| Target | `approval-request`, ID of the request |
| Details | the details of `approval.requested`, `cause` (`setting-off`, `mapping-changed`, `mapping-deleted`) |

### `role.permissions-approved`

The administrative permissions of a new or changed role were approved by a second administrator (US-150, REQ-194); holders of the role gain them with the next permission evaluation.

| Field | Value |
|---|---|
| Category / severity / outcome | `security` / `high` / `success` |
| Actor | the approver |
| Target | `authorization-role`, ID of the role |
| Details | `roleId`, `permissions`, `approvalRequestId`, `approvedBy` |

### `auth.password-changed`

A person or the system admin account changed the own local password (REQ-173 AC2); the other sessions of the principal were revoked.

| Field | Value |
|---|---|
| Category / severity / outcome | `security` / `high` / `success` |
| Actor | the principal itself |
| Target | `credential`, ID of the new password credential |
| Details | `otherSessionsRevoked` (count); never a password |

### `person.identity-bound` / `person.identity-unbound`

A person was bound to, or unbound from, the pair of issuer and subject of a provider ([REQ-166](../requirements/req/REQ-166-oidc-hardening-identity-binding.md)).

| Field | Value |
|---|---|
| Category / severity / outcome | `security` / `high` / `success` |
| Actor | the administrator |
| Target | `person`, ID of the person |
| Details | `identityId`, `authProviderId`; `linkMethod` (`admin-entered`) for bindings |

### `idp-mapping.created` / `idp-mapping.changed` / `idp-mapping.deleted`

An IdP group mapping was created, changed or (softly) deleted ([REQ-167](../requirements/req/REQ-167-immutable-admin-claim-mapping.md), US-147).

| Field | Value |
|---|---|
| Category / severity / outcome | `security` / `high` / `success` |
| Actor | the administrator |
| Target | `idp-group-mapping`, ID of the mapping |
| Details | `authProviderId`, `groupIdentifier`, `roleId`, `active` (state after the change); for a change approved by a second administrator also `approvalRequestId` and `approvedBy` (written at the approval, US-150) |

### `service-account.created`

A service account was created with its first client secret ([US-142](../requirements/user-stories/US-142-create-service-account.md), REQ-155; change us-142-service-accounts). Its roles are recorded as `role.assigned`. Neither the secret nor its hash is part of the event.

| Field | Value |
|---|---|
| Category / severity / outcome | `security` / `high` / `success` |
| Actor | the administrator with `service-account:manage` |
| Target | `service-account`, client ID |
| Details | `personId`, `name`, `roles`, `secretExpiresAt` |

### `service-account.updated`

Name, description or roles of a service account were changed ([US-149](../requirements/user-stories/US-149-assign-roles-to-service-account.md)). Added and removed roles are also recorded as `role.assigned` and `role.revoked`.

| Field | Value |
|---|---|
| Category / severity / outcome | `security` / `info` / `success` |
| Actor | the administrator with `service-account:manage` |
| Target | `service-account`, client ID |
| Details | `personId`, `name` (`before`, `after`) if changed, `descriptionChanged`, `rolesAdded`, `rolesRemoved` |

### `service-account.secret-rotated`

The client secret of a service account was replaced; the previous secret is invalid from then on ([US-142](../requirements/user-stories/US-142-create-service-account.md) AC3, REQ-155). Neither secret nor hash is part of the event.

| Field | Value |
|---|---|
| Category / severity / outcome | `security` / `high` / `success` |
| Actor | the administrator with `service-account:manage` |
| Target | `service-account`, client ID |
| Details | `personId`, `secretExpiresAt` |

### `service-account.deactivated`

A service account was deactivated for good: its secret and its role assignments were revoked (REQ-155). The revoked roles are also recorded as `role.revoked`.

| Field | Value |
|---|---|
| Category / severity / outcome | `security` / `high` / `success` |
| Actor | the administrator with `service-account:manage` |
| Target | `service-account`, client ID |
| Details | `personId`, `rolesRevoked` |

### `token.issued`

An access token was issued to a service account at `POST /oauth2/token` ([ADR-050](../adrs/ADR-050-service-account-access-tokens.md), REQ-176; change s12-client-credentials-token). Neither the secret nor the token is part of the event.

| Field | Value |
|---|---|
| Category / severity / outcome | `security` / `info` / `success` |
| Actor | the service account (`agent_id` = its client ID) |
| Target | `access-token`, ID of the token record |
| Details | `clientId`, `tokenId`, `expiresAt` |

### `token.denied`

A token request failed the client authentication: unknown client, wrong or expired secret, or deactivated service account. The response is the same `401 invalid_client` for all of them; the reason is recorded here only. Subject to the [flood suppression](#flood-suppression).

| Field | Value |
|---|---|
| Category / severity / outcome | `security` / `warning` / `denied` |
| Actor | `unauthenticated` |
| Target | `access-token`, empty |
| Details | `claimedClientId` (the client ID as sent, at most 64 characters, otherwise empty), `unverified` (always `true`), `reason` (`unknown-client`, `wrong-secret`, `expired-secret`); summary events additionally `summary`, `suppressedCount`, `windowStart`, `windowEnd` |

### `token.revoked`

An access token was revoked because the secret of its service account was rotated or the account was deactivated (ADR-050 rule 4). One event per token.

| Field | Value |
|---|---|
| Category / severity / outcome | `security` / `info` / `success` |
| Actor | the administrator who rotated or deactivated |
| Target | `access-token`, ID of the token record |
| Details | `clientId`, `reason` (`rotation` or `deactivation`) |

### `metamodel.package-imported`

A metamodel package was imported ([US-033](../requirements/user-stories/US-033-import-metamodel.md), [REQ-033](../requirements/req/REQ-033-metamodel-import.md), ADR-002).

| Field | Value |
|---|---|
| Category / severity / outcome | `change` / `info` / `success` |
| Actor | the importing principal |
| Target | `metamodel-package`, package identifier |
| Details | `packageId`, `version`, `batchId`, `metatypesCreated`, `metatypesUpdated`, `labels` (package labels stored from `i18nBundles`, US-140), `entitiesWithRemovedValues`, `entitiesMarked`, `skippedPackageEntries` (IDs of package entries not stored because an organization entry has the same date, ADR-049); for a metamodel package also `viewpointsCreated` and `viewpointsUpdated` (the numbers of system-defined viewpoints of the package created and changed) and `viewpointsDeleted` (the IDs of the viewpoints of the package a re-import deleted because the package no longer carries them; [US-092](../requirements/user-stories/US-092-system-viewpoint-readonly.md), change us-091-viewpoint-notations D8); also `diagramsDeleted` (the number of diagrams that were not deleted before and were removed with the deleted viewpoints; change us-074-diagrams); also `architectureLayersCreated`, `architectureLayersUpdated` and `architectureLayersDeleted` (the numbers of architecture layers of the package created, renamed and deleted by a re-import) and `layerAssignmentsCleared` (the number of metatypes, of the package or of the organization, that had a layer the re-import deleted and lost it; change s17-architecture-layers). A layer written by an import has no event of its own |

### `metamodel.exported`

The metamodel of the instance was exported as a file ([US-078](../requirements/user-stories/US-078-export-metamodel-configuration.md), [REQ-058](../requirements/req/REQ-058-export-metamodel.md); change us-078-metamodel-export D6). The event is written in its own transaction after the file is built and before it is sent; when it cannot be written, the answer is `500` and no file is sent. A rejected request (`400`, `401`, `403`) writes no event.

| Field | Value |
|---|---|
| Category / severity / outcome | `access` / `info` / `success` |
| Actor | the exporting person with `metamodel:write` |
| Target | `metamodel`, `instance` |
| Details | `format` (`yaml` or `json`), `content` (`all` or `organization`) and the numbers `metatypes`, `propertyDefinitions`, `viewpoints` and `documentCollections` of the file |

### `continuum.package-imported`

A content package of the Enterprise Continuum was imported, shipped or uploaded ([US-112](../requirements/user-stories/US-112-activate-builtin-packages.md), [US-113](../requirements/user-stories/US-113-package-file-upload.md), [US-114](../requirements/user-stories/US-114-atomic-import-conflict-handling.md); change us-112-continuum-content-import D6). Previews are not audited. The entity events of the import carry the same batch ID.

| Field | Value |
|---|---|
| Category / severity / outcome | `change` / `info` / `success` |
| Actor | the person with `metamodel:write` |
| Target | `continuum-package`, package ID |
| Details | `batchId`, `packageId`, `version`, `source` (`shipped` or `upload`), `sha256` of the imported file and `counts` (per kind: `created`, `updated`, `unchanged`, `skipped`, `incomplete`, `noLongerInPackage`) |

### `continuum.package-rejected`

An import by an authorized person was rejected; the event is written independently of the rolled-back transaction (change us-112-continuum-content-import D6). A rejected preview and a 413 are not audited.

| Field | Value |
|---|---|
| Category / severity / outcome | `change` / `warning` / `failure` |
| Actor | the person with `metamodel:write` |
| Target | `continuum-package`, package ID when known |
| Details | `reason` (`invalid-package`, `update-not-allowed` or `conflict`), `packageId` when known and `errors`, the number of errors |

### `continuum.analysis-exported`

The conformance analysis was exported as CSV or PDF ([US-119](../requirements/user-stories/US-119-standards-drift-analysis.md) AC2, [US-120](../requirements/user-stories/US-120-technology-diversity-analysis.md); change us-120-technology-diversity D4, D7). The event is written after the file is built and before it is sent; when it cannot be written, the answer is `500` and no file is sent. A rejected request (`400`, `403`, `422`, `429`) writes no event. The export contains only what the person may read; no override role is used.

| Field | Value |
|---|---|
| Category / severity / outcome | `access` / `info` / `success` |
| Actor | the exporting person |
| Target | `continuum-analysis`, the plateau or solution ID, or `repository` |
| Details | `format` (`csv` or `pdf`), `section` (`coverage`, `drift` or `diversity`; only for `csv`), `scopeKind` (`repository`, `plateau` or `solution`), `scopeId` (not for `repository`), `locale`, `rows` (per section the number of rows written) and `truncated` (a CSV or a table of the PDF was cut) |

### `metamodel.metatype-imported`

A metatype was created or changed by a package import; one event per metatype with the batch ID of the import (US-033 AC1).

| Field | Value |
|---|---|
| Category / severity / outcome | `change` / `info` / `success` |
| Actor | the importing principal |
| Target | `metatype`, ID of the metatype |
| Details | `batchId`, `packageId`, `action` (`created` or `updated`) |

An own type that a metamodel file creates or changes ([US-033](../requirements/user-stories/US-033-import-metamodel.md), change us-033-metamodel-file-import D9) has this event too, with the batch ID of the file and without `packageId`.

### `metamodel.file-imported`

A metamodel file was imported ([US-033](../requirements/user-stories/US-033-import-metamodel.md), [REQ-033](../requirements/req/REQ-033-metamodel-import.md); change us-033-metamodel-file-import D9). One event per import, in the transaction of the import, with the batch ID that also marks the events `metamodel.package-imported` of its packages and `metamodel.metatype-imported` of its own types. The change history of the metamodel (US-034) lists it under the kind `package`.

| Field | Value |
|---|---|
| Category / severity / outcome | `change` / `info` / `success` |
| Actor | the importing person |
| Target | `metamodel`, `instance` |
| Details | `batchId`, `kind` (`export` or `package`), `sourceInstance` (also as `name`, for the change history) and `content` for an export, `counts` (per kind of entry the numbers `created` and `updated`), `entitiesWithRemovedValues`, `entitiesMarked`, `viewpointsDeleted`, `diagramsDeleted` |

### `metamodel.file-rejected`

The import of a metamodel file by an authorized person was rejected; nothing was stored. Written independently, after the rollback of the import. A preview, a file above the size limit (413) and a refusal for a missing permission write no event.

| Field | Value |
|---|---|
| Category / severity / outcome | `change` / `warning` / `failure` |
| Actor | the importing person |
| Target | `metamodel`, `instance` |
| Details | `reason` (`invalid-file`, `invalid-choice`, `invalid-entry` or `preview-outdated`) and `errors` (the number of errors found) |

### `metamodel.package-rejected`

A package import by an authorized principal was rejected; nothing was stored. Written independently of the rolled-back import.

| Field | Value |
|---|---|
| Category / severity / outcome | `change` / `warning` / `failure` |
| Actor | the importing principal |
| Target | `metamodel-package` |
| Details | `reason` (`invalid-package`, `unsupported-package-content`, `conflict`), `packageId` if valid |

### `metamodel.metatype-created` / `metamodel.metatype-updated` / `metamodel.metatype-deleted`

An organization metatype was created, changed or deleted ([US-032](../requirements/user-stories/US-032-create-entitytype.md) AC3, ADR-002). A changed base type removes and adds inherited properties with their effects on entities.

| Field | Value |
|---|---|
| Category / severity / outcome | `change` / `info` / `success` |
| Actor | the metamodel administrator, or for a metatype of an extension the architect (`solution-metamodel:write`) |
| Target | `metatype`, ID of the metatype |
| Details | `name`, `baseMetatypeId` and, in an extension, `configId` (created), `changedFields`, `entitiesWithRemovedValues` and `entitiesMarked` if the base type changed, and `solutionDecisions` if active solutions were asked (updated), `name` (deleted) |

### `metamodel.property-created` / `metamodel.property-updated` / `metamodel.property-deleted`

An organization property definition was created, changed, deleted or retired ([US-032](../requirements/user-stories/US-032-create-entitytype.md), ADR-022).

| Field | Value |
|---|---|
| Category / severity / outcome | `change` / `info` / `success` |
| Actor | the metamodel administrator |
| Target | `property-definition`, ID of the definition |
| Details | `name`, `dataType`, `sqlColumnName` (created), `changedFields` (updated), `name` and `retired` (deleted) |

### `metamodel.enum-value-created` / `metamodel.enum-value-deleted`

A value of an organization enum property was added or deleted; deleting removes the value from the entities that hold it, each getting a new version.

| Field | Value |
|---|---|
| Category / severity / outcome | `change` / `info` / `success` |
| Actor | the metamodel administrator |
| Target | `property-definition`, ID of the definition |
| Details | `valueId`, `value`; on delete also `entitiesWithRemovedValues`, `entitiesMarked` (entities now missing a mandatory value) and `solutionDecisions` if active solutions were asked |

### `metamodel.layer-created` / `metamodel.layer-updated` / `metamodel.layer-deleted`

An organization architecture layer was created, renamed or moved, or deleted ([US-057](../requirements/user-stories/US-057-configure-chart-widget.md) AC4, REQ-053 BR-04, ADR-017; change s17-architecture-layers). Rejected writes (invalid or taken name, the 21st layer, stale or missing version, an imported layer, a layer in use, missing permission, `import-only`) are not audited. The metamodel changes list them under the kind `layer`. The layer of a metatype is a field of `metamodel.metatype-updated` (`architectureLayerId` in `changedFields`) and of `metamodel.metatype-created`.

| Field | Value |
|---|---|
| Category / severity / outcome | `change` / `info` / `success` |
| Actor | the metamodel administrator |
| Target | `architecture-layer`, ID of the layer |
| Details | `name`; created also `sortOrder`; updated also `changedFields` (`name`, `sortOrder`) |

### `metamodel.document-collection-created` / `-updated` / `-deleted` / `-archived` / `-unarchived`

A document collection was created or imported from a template, changed, deleted, archived or unarchived ([US-070](../requirements/user-stories/US-070-configure-arc42-chapter-collection.md), [REQ-067](../requirements/req/REQ-067-arc42-chapter-collection.md), UC-09; change us-070-document-collections D5). A write that changes nothing and rejected writes (invalid or taken name, an unknown, connection or extension metatype, a duplicate chapter ID, the 51st collection, a collection with documentation on delete, an archived collection on change, stale or missing version, missing permission, `import-only`) are not audited. The metamodel changes list them under the kind `document-collection`. The documentation of an entity is audited by the events `documentation.*` below.

| Field | Value |
|---|---|
| Category / severity / outcome | `change` / `info` / `success` |
| Actor | the metamodel administrator |
| Target | `document-collection`, ID of the collection |
| Details | `name` (the base name); created also `chapterCount` and `metatypeIds`, and for an import of a template `cause` (`template-import`) and `templateId`; updated also `locale` (the locale of the write) and `changedFields` (`name`, `description`, `metatypeIds`, `chapters`); archived and unarchived also `documentedEntityCount` |

### `metamodel.organization-model-updated`

The organization model, which entity types play organizational unit, role and person and which connection types play belongs-to, performs-role and responsible, was changed, or a package import filled its unset parts ([US-075](../requirements/user-stories/US-075-assign-lane-orgunit-and-role.md), [US-076](../requirements/user-stories/US-076-assign-task-to-person.md), [REQ-077](../requirements/req/REQ-077-role-orgunit-person-process-assignment.md); change us-075-lane-assignments D2). A write that changes nothing, a rejected write (wrong kind of metatype, a connection part that does not reach its element part, stale or missing version, missing permission, `import-only`) and a re-import that fills nothing are not audited.

| Field | Value |
|---|---|
| Category / severity / outcome | `change` / `info` / `success` |
| Actor | the metamodel administrator, or the principal of the package import |
| Target | `organization-model`, ID `1` |
| Details | `parts`: per changed part (`orgUnit`, `role`, `person`, `belongsTo`, `performsRole`, `responsible`) the old and the new metatype ID (`old`, `new`; empty when unset), the new `version`; by a package import also `cause` (`package-import`) and `packageId` |

### `metamodel.lineage-model-updated`

The lineage model, which entity type plays the data object and which connection types play data flow, carries-data, data input and data output, was changed, or a package import filled its unset parts ([US-064](../requirements/user-stories/US-064-carries-data-connection.md), [US-065](../requirements/user-stories/US-065-lineage-query.md), [REQ-062](../requirements/req/REQ-062-lineage-graph-api.md); change us-065-lineage-model-and-query D3). A write that changes nothing, a rejected write (wrong kind of metatype, a connection part whose endpoint lists exclude the part it has to reach, stale or missing version, missing permission, `import-only`) and a re-import that fills nothing are not audited.

| Field | Value |
|---|---|
| Category / severity / outcome | `change` / `info` / `success` |
| Actor | the metamodel administrator, or the principal of the package import |
| Target | `lineage-model`, ID `1` |
| Details | `parts`: per changed part (`dataObject`, `dataFlow`, `carriesData`, `dataInput`, `dataOutput`) the old and the new metatype ID (`old`, `new`; empty when unset), the new `version`; by a package import also `cause` (`package-import`) and `packageId` |

### `metamodel.continuum-model-updated`

The continuum model, which entity types play the Architecture and Solution Building Block, the pattern and the reference architecture, which connection types play refines, implements, instance of, conforms to, composed of and related to, which entity type plays the TRM category and which connection types its standards and classification, which properties play the continuum level, the industry, the problem of a pattern, the SBB governance status, the architecture governance status, the evaluation criteria and the review date of a TRM category and which values mean the industry level, a prohibited SBB, a deprecated SBB and an approved architecture, was changed, or a package import filled its unset parts ([US-107](../requirements/user-stories/US-107-create-refine-abb.md), [US-108](../requirements/user-stories/US-108-manage-sbb-governance.md); change us-107-continuum-building-blocks D2, D3; change us-118-abb-coverage D5 adds the part `deprecatedStatus`, nineteen parts in all). A write that changes nothing and a rejected write write no event.

| Field | Value |
|---|---|
| Category / severity / outcome | `change` / `info` / `success` |
| Actor | the metamodel administrator, or the principal of the package import |
| Target | `continuum-model`, ID `1` |
| Details | `parts`: per changed part (`abb`, `sbb`, `refines`, `implements`, `instanceOf`, `conformsTo`, `continuumLevel`, `industryLevel`, `industry`, `governanceStatus`, `prohibitedStatus`, `pattern`, `referenceArchitecture`, `composedOf`, `relatedTo`, `problem`, `architectureGovernanceStatus`, `approvedStatus`, `deprecatedStatus`, `trmCategory`, `classifiedIn`, `preferredStandard`, `acceptedAlternative`, `deprecatedOption`, `evaluationCriteria`, `lastReviewed`) the old and the new ID of the metatype, property definition or enum value (`old`, `new`; empty when unset), the new `version`; by a package import also `cause` (`package-import`) and `packageId`. One event per import lists all parts it filled |

### `metamodel.category-created` / `metamodel.category-updated` / `metamodel.category-deleted`

An organization property category was created, changed or deleted.

| Field | Value |
|---|---|
| Category / severity / outcome | `change` / `info` / `success` |
| Actor | the metamodel administrator |
| Target | `property-category`, ID of the category |
| Details | `name` (created, updated) |

### `metamodel.mapping-created` / `metamodel.mapping-deleted`

An organization property was mapped to a metatype or removed from it ([US-032](../requirements/user-stories/US-032-create-entitytype.md), REQ-149). A new mandatory mapping marks the entities without a value; removing a mapping deletes the values of the property from the entities of the metatype and its subtypes. At a package re-import with the setting `remove`, one `metamodel.mapping-deleted` per removed mapping is written with the batch ID of the import.

| Field | Value |
|---|---|
| Category / severity / outcome | `change` / `info` / `success` |
| Actor | the metamodel administrator |
| Target | `metatype`, ID of the metatype |
| Details | `mappingId`, `propertyDefId`; `necessity`, `validFrom` and `entitiesMarked` (created; 0 for a future entry); `entitiesWithRemovedValues` and `solutionDecisions` (deleted by an administrator); `batchId` and `reason` = `reimport` (deleted by a re-import) |

`solutionDecisions` lists, for a change that removes values active solutions use, one `{solutionId, decision}` per affected solution without a plateau, and one `{plateauId, decision, solutionIds}` per plateau whose solutions were decided together: `apply` removed the values from their deltas, `keep` stored a snapshot until their go-live ([US-154](../requirements/user-stories/US-154-metamodel-change-in-solutions.md), [US-156](../requirements/user-stories/US-156-metamodel-change-per-plateau.md); changes us-153-open-issues and us-084-plateaus). A package import does not ask.

### `metamodel.mandatory-connection-created` / `metamodel.mandatory-connection-deleted`

A connection was made mandatory for the entities of a metatype, or is no longer mandatory ([US-189](../requirements/user-stories/US-189-mandatory-connections.md), [REQ-243](../requirements/req/REQ-243-mandatory-connections.md)). No entity changes. Rules that a metamodel file brings are part of `metamodel.file-imported`; the rules of a deleted metatype go with it and write no event of their own.

| Field | Value |
|---|---|
| Category / severity / outcome | `change` / `info` / `success` |
| Actor | the metamodel administrator |
| Target | `metatype`, ID of the metatype |
| Details | `ruleId`, `rule` (the connection in words, e.g. "Belongs To → Domain"), `connectionMetatypeId`, `direction`, `otherMetatypeId` (only when a type is named); `entitiesIncomplete` (created) |

### `metamodel.mapping-effective`

A mapping entry with a future valid-from date took effect ([US-137](../requirements/user-stories/US-137-change-property-mapping-effective-date.md), [REQ-148](../requirements/req/REQ-148-property-mapping-effective-date.md)); written once per entry by the scheduled check. The marks of the property on the metatype and its subtypes follow the necessity in effect.

| Field | Value |
|---|---|
| Category / severity / outcome | `change` / `info` / `success` |
| Actor | `system` (source `Job`) |
| Target | `metatype`, ID of the metatype that holds the entry |
| Details | `mappingId`, `propertyDefId`, `necessity`, `validFrom`, `entitiesMarked`, `marksCleared` |

### `metamodel.metatype-parallel-changes-changed`

The setting "Show parallel changes in the baseline" of a metatype was changed ([US-044](../requirements/user-stories/US-044-conflict-warning.md), owner decision 2026-11-13). Listed under the kind `metatype` of the metamodel changes.

| Field | Value |
|---|---|
| Category / severity / outcome | `change` / `info` / `success` |
| Actor | the metamodel administrator |
| Target | `metatype`, ID of the metatype |
| Details | `before`, `after` (`true`, `false`) |

### `metamodel.metatype-mention-before-go-live-changed`

The setting "Mentionable before go-live" of an element metatype was changed ([US-073](../requirements/user-stories/US-073-entity-mention-autocomplete.md), owner decision 2026-12-07). Listed under the kind `metatype` of the metamodel changes.

| Field | Value |
|---|---|
| Category / severity / outcome | `change` / `info` / `success` |
| Actor | the metamodel administrator |
| Target | `metatype`, ID of the metatype |
| Details | `before`, `after` (`true`, `false`) |

### `metamodel.reimport-policy-changed`

The global or a per-metatype setting for organization mappings at a package re-import was changed.

| Field | Value |
|---|---|
| Category / severity / outcome | `change` / `info` / `success` |
| Actor | the metamodel administrator |
| Target | `metamodel-configuration` (global) or `metatype`, ID |
| Details | `before`, `after` (`keep`, `remove`; per metatype also `inherit`) |

### `metamodel.labels-changed`

Organization labels of a locale were set or removed ([US-140](../requirements/user-stories/US-140-load-dynamic-labels.md), [REQ-152](../requirements/req/REQ-152-dynamic-labels-etag.md), ADR-025, ADR-049). One event per change of a locale.

| Field | Value |
|---|---|
| Category / severity / outcome | `change` / `info` / `success` |
| Actor | the metamodel administrator |
| Target | `metamodel-configuration`, ID of the instance configuration |
| Details | `locale`, `labelsSet`, `labelsRemoved` |

### `metamodel.configuration-created` / `metamodel.configuration-updated` / `metamodel.configuration-deleted`

A metamodel extension of a solution was created or deleted, or a configuration was renamed or its edit mode switched ([US-037](../requirements/user-stories/US-037-try-out-architecture-metamodel.md) AC1, [US-035](../requirements/user-stories/US-035-metamodel-lock-mode.md)).

| Field | Value |
|---|---|
| Category / severity / outcome | `change` / `info` / `success` |
| Actor | the person with `solution-metamodel:write` (extension) or `metamodel:write` (instance) |
| Target | `metamodel-configuration`, ID of the configuration |
| Details | `name`, `solutionId`, `editMode` (created), `changedFields` (updated), `name` (deleted) |

### `metamodel.edit-mode-changed`

The edit mode of a configuration was switched, for example the instance metamodel locked (`import-only`) or unlocked ([US-035](../requirements/user-stories/US-035-metamodel-lock-mode.md), [REQ-035](../requirements/req/REQ-035-metamodel-lock-mode.md), BR-06). Written in addition to `metamodel.configuration-updated`.

| Field | Value |
|---|---|
| Category / severity / outcome | `change` / `info` / `success` |
| Actor | the metamodel administrator (instance) or the person with `solution-metamodel:write` (extension) |
| Target | `metamodel-configuration`, ID of the configuration |
| Details | `configId`, `before`, `after` (`gui-and-import`, `import-only`) |

### `entity.created` / `entity.updated`

An entity was created or changed ([US-141](../requirements/user-stories/US-141-entity-batch-import.md), ADR-022, ADR-033 §3). A write that changes nothing is not audited; rejected items are not audited. The change of one entity by its ID (`PATCH /entities/{id}`, US-174; change us-174-edit-in-properties-panel) writes the same event with a batch of one entity, and `agentId` and `agentRun` of the request headers if given.

| Field | Value |
|---|---|
| Category / severity / outcome | `change` / `info` / `success` |
| Actor | the writing person |
| Target | `entity`, ID of the entity; `entity_id` and `entity_name`; `entity_name` is empty for an entity of the person metatype (a metatype named "person" or the configured person metatype) |
| Details | `batchId` (one per request), `metatypeId`, `externalId` if set, `version` (after the write) |
| Changes | one `audit.event_changes` row per changed system field (`name`, `description`, `is_logical`) and property with old and new value as text; on create the old values are empty. Values of properties whose visibility is not `public` are stored encrypted (`value_protection` `encrypted`, `key_id` of `audit.value_keys`; change us-126-role-restricted-enforcement). For an entity of the person metatype the change of the system field `name` is recorded without old and new value, and no event about such an entity holds its name, neither as `entity_name` nor in the changes or the details (change us-182-read-audit-log D7; the audit writer applies this to every event about an entity) |

### `entity.restored`

An entity was restored in full or in part to an earlier version ([US-101](../requirements/user-stories/US-101-entity-full-restore.md), [US-102](../requirements/user-stories/US-102-restore-audit-snapshot.md), [REQ-102](../requirements/req/REQ-102-restore-audit-snapshot.md); change us-101-entity-restore). Written in the transaction of the restore; a rejected restore (400, 403, 404, 412, 422, 428) is not audited.

| Field | Value |
|---|---|
| Category / severity / outcome | `change` / `info` / `success` |
| Actor | the restoring person (`entity:write` and `entity:restore`) |
| Target | `entity`, ID of the entity; `entity_id` and `entity_name` |
| Details | `batchId` (one per restore), `metatypeId`, `externalId` if set, `version` (the new version), `restoredFromVersion` (the target version), `reason` if given, `restoredFields` (the keys of the restored fields) for a partial restore (change us-104-partial-restore) |
| Changes | as for `entity.updated`: one `audit.event_changes` row per restored system field and property with old and new value; fields that were not restored are not listed |

### `catalog.created`

A catalog was created ([US-046](../requirements/user-stories/US-046-create-catalog.md), [REQ-043](../requirements/req/REQ-043-create-catalog.md)). Rejected creations (name collision, invalid input, missing permission) are not audited.

| Field | Value |
|---|---|
| Category / severity / outcome | `change` / `info` / `success` |
| Actor | the creating person |
| Target | `catalog`, ID of the catalog |
| Details | `name`, `primaryMetatypeId`, `scope` (`instance` or `personal`) |

### `catalog.updated`

The name, the description or the scope of a catalog was changed ([US-174](../requirements/user-stories/US-174-edit-in-properties-panel.md), [US-184](../requirements/user-stories/US-184-delete-catalog.md), [REQ-043](../requirements/req/REQ-043-create-catalog.md); change us-174-edit-in-properties-panel). A change with no difference and rejected changes (name collision, invalid input, stale version, missing permission) are not audited.

| Field | Value |
|---|---|
| Category / severity / outcome | `change` / `info` / `success` |
| Actor | the person with `catalog:manage`, or the creator of a personal catalog |
| Target | `catalog`, ID of the catalog |
| Details | `changed` (`name`, `description`, `scope`), `oldName` and `name` if the name changed, `scope` (`instance`) if a personal catalog was shared |

### `catalog.deleted`

A catalog was deleted for good ([US-184](../requirements/user-stories/US-184-delete-catalog.md), [REQ-239](../requirements/req/REQ-239-delete-catalog.md); change us-184-delete-catalog D5). Each dashboard deleted with it has its own `dashboard.deleted`. Rejected deletions are not audited.

| Field | Value |
|---|---|
| Category / severity / outcome | `change` / `info` / `success` |
| Actor | the person with `catalog:manage`, or the creator of a personal catalog |
| Target | `catalog`, ID of the catalog |
| Details | `name`, `scope`, `dashboards` (the number of dashboards deleted with it) |

### `catalog.columns-changed`

The columns of a catalog were configured ([US-047](../requirements/user-stories/US-047-configure-columns.md), [REQ-044](../requirements/req/REQ-044-configure-columns.md)). Rejected changes are not audited.

| Field | Value |
|---|---|
| Category / severity / outcome | `change` / `info` / `success` |
| Actor | the person with `catalog:manage`, or the creator of a personal catalog |
| Target | `catalog`, ID of the catalog |
| Details | `columns` (number of configured columns), `visibleColumns` |

### `catalog.join-added`, `catalog.join-changed`, `catalog.join-removed`

A join of a catalog was added, changed or removed ([US-048](../requirements/user-stories/US-048-add-join.md), [REQ-045](../requirements/req/REQ-045-configure-join-definition.md)). Rejected changes are not audited; switching the join mode at runtime is not a change.

| Field | Value |
|---|---|
| Category / severity / outcome | `change` / `info` / `success` |
| Actor | the person with `catalog:manage`, or the creator of a personal catalog |
| Target | `catalog`, ID of the catalog |
| Details | `joinId`, `name`; when added or changed also `connectionMetatypeId`, `joinDirection`, `targetMetatypeId` |

### `catalog.filter-added`, `catalog.filter-removed`

A saved filter of a catalog was added or removed ([US-052](../requirements/user-stories/US-052-saved-filter.md), [REQ-047](../requirements/req/REQ-047-set-and-save-filters.md)). Ad-hoc filters change nothing stored and are not audited; the values of the expressions are not recorded, as they may contain personal data.

| Field | Value |
|---|---|
| Category / severity / outcome | `change` / `info` / `success` |
| Actor | the person with `catalog:manage`, or the creator of a personal catalog |
| Target | `catalog`, ID of the catalog |
| Details | `filterId`, `name`; when added also `logicalOperator` and `expressions` (the number of expressions) |

### `catalog.view-added`, `catalog.view-changed`, `catalog.view-removed`

A saved view of a catalog was added, replaced or removed ([US-053](../requirements/user-stories/US-053-saved-view.md), [REQ-048](../requirements/req/REQ-048-saved-view.md)). Choosing a view at runtime is not a change; the values of its filters are not recorded.

| Field | Value |
|---|---|
| Category / severity / outcome | `change` / `info` / `success` |
| Actor | the person with `catalog:manage`, or the creator of a personal catalog |
| Target | `catalog`, ID of the catalog |
| Details | `viewId`, `name`; when added or changed also `isDefault`, `columns` and `filters` (the numbers of columns and filters) |

### `catalog.query-timeout`

A catalog or portal query took longer than its time limit `oea.catalog.query-timeout` and was cancelled ([REQ-186](../requirements/req/REQ-186-rate-limits-resource-quotas.md), [REQ-071](../requirements/req/REQ-071-catalog-query-latency.md); change s9-catalog-query-performance D4). The caller gets 503 `query-timeout`; the query changed nothing. The event is written in its own transaction, because the query's transaction is aborted.

| Field | Value |
|---|---|
| Category / severity / outcome | `security` / `warning` / `failure` |
| Actor | the querying person |
| Target | `catalog`, ID of the catalog |
| Details | `channel` (`catalog`, `portal` or `dashboard`), `limitMillis` (the applied limit); `export` (`true`) when the query was an export (`exportCatalog`, `exportPortalCatalog`, [US-181](../requirements/user-stories/US-181-export-catalog-csv.md)): `limitMillis` is then the limit that was exceeded, `oea.catalog.query-timeout` for one statement or 50000 for the whole export |

### `catalog.exported`

The result of a catalog was exported as a CSV file ([US-181](../requirements/user-stories/US-181-export-catalog-csv.md), [REQ-227](../requirements/req/REQ-227-catalog-csv-export.md); change us-181-catalog-csv-export D6). The event is written before the file is sent; if it cannot be written, no file is sent and the caller gets 500. A rejected export (400, 403, 404, 429, 503) writes no `catalog.exported`; a query above its time limit writes `catalog.query-timeout`. The event holds no filter values and no column values.

| Field | Value |
|---|---|
| Category / severity / outcome | `access` / `info` / `success` |
| Actor | the exporting person |
| Target | `catalog`, ID of the catalog |
| Details | `channel` (`catalog` or `portal`), `locale`, `rows` (the number of data rows in the file), `truncated` (`true` when the file was cut at 50,000 rows or 50 MB), `filters` (the number of filters), `includeDeleted`, and `view` (ID of the saved view, when one was used) |

### `dashboard.created`, `dashboard.updated`, `dashboard.deleted`

A dashboard was created, changed or deleted ([US-055](../requirements/user-stories/US-055-create-dashboard.md), [US-062](../requirements/user-stories/US-062-personal-dashboard.md), [REQ-051](../requirements/req/REQ-051-create-dashboard.md), [REQ-052](../requirements/req/REQ-052-configure-widget.md); change us-055-dashboards). Every change of the dashboard, of one of its widgets or of its layout is one `dashboard.updated`. Rejected requests (missing permission, a taken name, invalid input, a stale version) are not audited. The details carry IDs and field names only: no names, no Markdown content and no configuration of widgets.

| Field | Value |
|---|---|
| Category / severity / outcome | `change` / `info` / `success` |
| Actor | the creating person; for a change or deletion the person with `dashboard:manage` (shared dashboard) or the owner (personal dashboard) |
| Target | `dashboard`, ID of the dashboard |
| Details | `dashboardId`, `scope` (`instance` or `personal`, after the change). `dashboard.updated` also has `changed`, the list of changed fields (`name`, `description`, `scope` or `layout`), and for a widget change `widgets`, a list of `{widgetId, action}` with the action `added`, `changed` or `removed`. `dashboard.deleted` has `cause: catalog-deleted` when the dashboard was deleted together with a catalog it showed (US-184) |

### `visibility.changed`

The visibility of a property definition was changed by security administration ([REQ-124](../requirements/req/REQ-124-propertydefinition-visibilitymode.md), [REQ-161](../requirements/req/REQ-161-visibility-configuration-governance.md); change us-124-property-visibility D3). One event per changed property; an entry without a change writes none.

| Field | Value |
|---|---|
| Category / severity / outcome | `security` / `warning` / `success` |
| Actor | the person with `visibility:configure` |
| Target | `property-definition`, ID of the property definition |
| Details | `property` (name), `oldMode`, `newMode`, `oldReadRoles`, `newReadRoles`, `oldWriteRoles`, `newWriteRoles`, `oldScopingType`, `newScopingType` (empty without one), `selfBenefiting` (a read or write role the actor holds was added, ADR-032 SoD-6) |

### `visibility.override-changed`

Security administration changed the override role list ([REQ-128](../requirements/req/REQ-128-property-visibility-admin-override.md), [REQ-161](../requirements/req/REQ-161-visibility-configuration-governance.md); change us-128-override-role-list D1). Setting the same list again writes no event.

| Field | Value |
|---|---|
| Category / severity / outcome | `security` / `warning` / `success` |
| Actor | the person with `visibility:configure` |
| Target | `settings`, `override-roles` |
| Details | `oldRoles`, `newRoles` (role IDs, sorted), `selfBenefiting` (an added role is held by the actor, ADR-032 SoD-6) |

### `visibility.history-changed`

Security administration changed how changes to fields a role may not read appear in the history of entities of a metatype ([REQ-098](../requirements/req/REQ-098-version-history-timeline.md), [REQ-161](../requirements/req/REQ-161-visibility-configuration-governance.md); change us-098-entity-history D3). One event per entry whose mode changes; an entry set to the mode it already has writes none.

| Field | Value |
|---|---|
| Category / severity / outcome | `security` / `warning` / `success` |
| Actor | the person with `visibility:configure` |
| Target | `history-visibility`, `{roleId}:{metatypeId}` |
| Details | `roleId`, `metatypeId`, `metatype` (name), `oldMode`, `newMode` (`show-restricted` or `hide`), `selfBenefiting` (a role the actor holds was set to `show-restricted`, ADR-032 SoD-6) |

### `property-override-access`

A catalog or portal query, or a read of a version's state or diff (in the web portal `getPortalEntityVersion` and `comparePortalEntityVersions`, channel `portal-history`, change us-071-portal-entity-lineage-history D2), or a lineage query (`queryLineage`, in the web portal `queryPortalLineage`, channel `portal-lineage`), or of the details of an entity shown in a diagram (`getDiagramEntityDetails`, change us-074-diagram-entity-details) or of the view of a diagram with its value "Collection" (`getDiagramView`, in the web portal `getPortalDiagramView` for the embedded diagrams, change us-071-portal-entity-documentation D2), of the details of an entity (`getEntityDetails`, in the web portal `getPortalEntityDetail`, change us-071-portal-entity-view D2) or of an existing entity in the state of a solution (`getSolutionEntityDetails`, change us-066-lineage-view D1, D5), returned values that the caller can read only through a role on the override role list ([REQ-128](../requirements/req/REQ-128-property-visibility-admin-override.md) AC2; change us-128-override-role-list D3, change us-099-version-diff D2). One event per query (page) or read; values readable through a read role or the connection scope do not count, and a page without such values writes none. Written in its own transaction, as the query is read-only.

| Field | Value |
|---|---|
| Category / severity / outcome | `security` / `warning` / `success` |
| Actor | the reader |
| Target | `catalog`, ID of the catalog; `entity`, ID of the entity for the channels `history` and `portal-history`; `diagram`, ID of the diagram for the channel `diagram`; `entity`, ID of the start entity for the channels `lineage` and `portal-lineage`; `entity`, ID of the entity for the channels `entity-details` and `portal-entity-details`; `solution`, ID of the solution for the channel `solution-entity-details`; `audit-event`, ID of the event for the channel `audit-log` |
| Details | `channel` (`catalog`, `portal`, `dashboard`, `history`, `portal-history`, `diagram`, `lineage`, `portal-lineage`, `entity-details`, `portal-entity-details`, `solution-entity-details` or `audit-log`, a read of the changes of an event, written once per read with page `0`), `page` (the number of the block of 1,000 rows of an export, which writes one event per block with such values, `export` = `true`; `0` for `history`, `portal-history`, `lineage`, `portal-lineage`, `diagram`, `entity-details`, `portal-entity-details` and `solution-entity-details`), `properties`: per property `propertyDefId`, `property` (name) and `entityIds` (the entities of rows, join results or connection endpoints whose value was returned through the override) |

### `visibility.person-metatype-changed`

Security administration set, changed or unset the person metatype, the entity type whose elements person accounts are linked to ([REQ-127](../requirements/req/REQ-127-property-visibility-enforcement-connection-scoped.md), [REQ-161](../requirements/req/REQ-161-visibility-configuration-governance.md); change us-127-connection-scoped-visibility D2). Setting the same metatype again writes no event.

| Field | Value |
|---|---|
| Category / severity / outcome | `security` / `warning` / `success` |
| Actor | the person with `visibility:configure` |
| Target | `settings`, `person-metatype` |
| Details | `oldMetatypeId`, `newMetatypeId` (empty without one), `newMetatypeName` |

### `visibility.person-link-mapping-changed`

Security administration set, changed or cleared the account mapping, the string property of the person metatype and the account attribute (`email` or `idp-subject`) through which an account is linked to a person element ([REQ-127](../requirements/req/REQ-127-property-visibility-enforcement-connection-scoped.md), ADR-032 SoD-1; change us-075-lane-assignments D5). A write that changes nothing writes no event. The mapping also ends, with the same event, when its property is deleted or retired (`cause`: `property-deleted` or `property-retired`) or no longer fits (`cause`: `mapping-invalid`, e.g. after the property was removed from the person metatype).

| Field | Value |
|---|---|
| Category / severity / outcome | `security` / `warning` / `success` |
| Actor | the person with `visibility:configure` |
| Target | `settings`, `person-link-mapping` |
| Details | `oldPropertyDefId`, `newPropertyDefId`, `oldAccountAttribute`, `newAccountAttribute` (empty without a mapping), `cause` where the mapping ended by itself |

### `tree-node.created`, `tree-node.renamed`, `tree-node.deleted`

A folder of the navigation tree was created, renamed or deleted ([US-054](../requirements/user-stories/US-054-catalog-navigation-tree.md), [REQ-094](../requirements/req/REQ-094-navigation-tree-folder-crud.md)). Deleting a folder removes its subfolders and entries, never a catalog.

| Field | Value |
|---|---|
| Category / severity / outcome | `change` / `info` / `success` |
| Actor | the person with `viewpoint:manage` and `entity:read` |
| Target | `tree-node`, ID of the folder |
| Details | `name`; when created also `parentId`; when renamed also `previousName`; when deleted also `folders` and `items` (the numbers of removed folders, the folder itself included, and entries) |

### `tree-node.item-added`, `tree-node.item-removed`

A catalog, an element entity, a solution, a diagram or a dashboard was placed in a folder of the navigation tree, or its entry removed ([US-054](../requirements/user-stories/US-054-catalog-navigation-tree.md), [US-095](../requirements/user-stories/US-095-navigation-tree-item-soft-reference.md), [REQ-050](../requirements/req/REQ-050-catalog-navigation-tree.md), [REQ-095](../requirements/req/REQ-095-navigation-tree-item-soft-reference.md); change us-095-navigation-tree-items, us-176-dashboards-in-explorer). The target itself does not change. A rejected placement, also of the personal dashboard of another person, is not audited and reveals nothing of the dashboard.

| Field | Value |
|---|---|
| Category / severity / outcome | `change` / `info` / `success` |
| Actor | the person with `viewpoint:manage` and `entity:read` |
| Target | `tree-node`, ID of the folder |
| Details | `itemId`, `itemType` (`catalog`, `entity`, `solution`, `diagram` or `dashboard`) and the target ID: `entityId` for an entity, `referenceId` (the ID of the catalog, solution, diagram or dashboard) otherwise |

### `tree-node.moved`, `tree-node.item-moved`

A folder of the navigation tree was moved with its subfolders and entries, or an entry was moved to another folder or another position ([US-096](../requirements/user-stories/US-096-navigation-tree-drag-drop.md), [REQ-096](../requirements/req/REQ-096-navigation-tree-drag-drop.md); change us-095-navigation-tree-items). A move to the same place, and a rejected move, are not audited.

| Field | Value |
|---|---|
| Category / severity / outcome | `change` / `info` / `success` |
| Actor | the person with `viewpoint:manage` and `entity:read` |
| Target | `tree-node`, ID of the moved folder (`tree-node.moved`) or of the folder that held the entry (`tree-node.item-moved`) |
| Details | `fromNodeId` (the old parent or folder), `toNodeId` (the new parent or folder) and `position` (the 0-based position among the new siblings); `tree-node.item-moved` also `itemId` and `itemType` |

Display labels of entries and names of entities are free text that may hold personal data; no `tree-node.*` event records them (ADR-024, change us-095-navigation-tree-items D7). Details carry IDs, the item type, folders and the position only.

### `viewpoint.created` / `viewpoint.updated` / `viewpoint.deleted`

A viewpoint was created, edited or deleted ([US-090](../requirements/user-stories/US-090-viewpoint-crud.md), [REQ-090](../requirements/req/REQ-090-create-edit-delete-viewpoint.md); change us-090-viewpoints). Rejected writes (validation error, stale or missing version, missing permission, the read-only rejection of a system-defined viewpoint) are not audited. System-defined viewpoints are created, changed and deleted only by a package import, which audits them in `metamodel.package-imported`. The import of a viewpoint file (change us-079-viewpoint-exchange) writes `viewpoint.imported` instead of `viewpoint.created` and `viewpoint.updated`.

| Field | Value |
|---|---|
| Category / severity / outcome | `change` / `info` / `success` |
| Actor | the person with `viewpoint:manage` |
| Target | `viewpoint`, ID of the viewpoint |
| Details | `name` and `notation` (`generic`, `archimate3`, `uml` or `bpmn2`); for `viewpoint.updated` also `fields`, the changed fields among `name`, `description`, `notation`, `metatypeIds`, `connectionTypeIds`, `mappings`, `sizes`, `askNewParent` (change us-074-diagram-nesting) and `defaultRouting` (change us-122-connection-routing). Mapping values (notation elements, sizes, visual hints) are not copied ([US-091](../requirements/user-stories/US-091-viewpoint-notation-mapping.md), [REQ-091](../requirements/req/REQ-091-viewpoint-notation-mapping.md); change us-091-viewpoint-notations D8) |

### `viewpoint.exported`

One viewpoint was exported as a file ([US-079](../requirements/user-stories/US-079-export-and-import-viewpoint.md), [REQ-059](../requirements/req/REQ-059-viewpoint-import-export.md); change us-079-viewpoint-exchange D5). The event is written in its own transaction after the file is built and before it is sent; when it cannot be written, the answer is `500` and no file is sent. A rejected request (`400`, `401`, `403`, `404`) writes no event.

| Field | Value |
|---|---|
| Category / severity / outcome | `access` / `info` / `success` |
| Actor | the exporting person with `viewpoint:manage` |
| Target | `viewpoint`, ID of the viewpoint |
| Details | `format` (`yaml` or `json`) and `name` |

### `viewpoint.imported`

A viewpoint file was imported ([US-079](../requirements/user-stories/US-079-export-and-import-viewpoint.md), [REQ-059](../requirements/req/REQ-059-viewpoint-import-export.md); change us-079-viewpoint-exchange D5). One event per import, in the transaction of the import, instead of `viewpoint.created` and `viewpoint.updated`. An overwrite that changes nothing writes no event; a preview writes none.

| Field | Value |
|---|---|
| Category / severity / outcome | `change` / `info` / `success` |
| Actor | the importing person with `viewpoint:manage` |
| Target | `viewpoint`, ID of the new or overwritten viewpoint |
| Details | `name`, `notation`, `action` (`created` or `overwritten`), `fields` (the changed fields of an overwrite), `fileName` (cut to 255 characters), `sourceInstance` and, for the file of a viewpoint of a package, `package` |

### `viewpoint.import-rejected`

The import of a viewpoint file by an authorized person was rejected; nothing was stored. Written independently, after the rollback of the import. A preview, a file above the size limit (413), a part that does not fit the contract and a refusal for a missing permission write no event.

| Field | Value |
|---|---|
| Category / severity / outcome | `change` / `warning` / `failure` |
| Actor | the importing person |
| Target | `viewpoint`, ID of the viewpoint in the file (`file` when the file could not be read) |
| Details | `reason` (`invalid-file`, `unknown-type`, `invalid-viewpoint`, `read-only-viewpoint`, `name-taken` or `preview-outdated`), `errors` (the numbers of the listed errors), `name` and `fileName` |

### `diagram.created` / `diagram.updated` / `diagram.deleted` / `diagram.restored`

A diagram was created, renamed or its description changed, deleted or restored ([US-074](../requirements/user-stories/US-074-create-process-diagram-and-place-bpmn-elements.md); change us-074-diagrams, business object [Diagram](../business-objects/diagram.md)). Rejected writes (validation error, taken name, stale or missing version, missing permission, a diagram that is not deleted) are not audited. A deletion is the marking as deleted; a diagram removed together with its viewpoint (a viewpoint deletion or a package re-import that drops it) is audited as `diagram.deleted` with the cause, once for every diagram, the deleted ones included.

| Field | Value |
|---|---|
| Category / severity / outcome | `change` / `info` / `success` |
| Actor | the person or service account with `entity:write` (`diagram.restored`: with `entity:restore`); for a diagram removed with its viewpoint the person with `viewpoint:manage` or `metamodel:write` |
| Target | `diagram`, ID of the diagram |
| Details | `name` and `viewpointId`; for `diagram.updated` also `fields`, the changed fields among `name` and `description` (empty when nothing changed); for `diagram.deleted` by a viewpoint deletion or a package re-import also `cause` `viewpoint-deleted` and, for a diagram that was deleted before, `wasDeleted` `true` |

### `diagram.viewpoint-changed`

The viewpoint of a diagram was changed ([US-074](../requirements/user-stories/US-074-create-process-diagram-and-place-bpmn-elements.md), [UC-10](../requirements/use-cases/UC-10-model-business-processes.md); change us-074-diagram-viewpoint-change, owner decision 2026-11-19). The change is saved at once and raises the version of the diagram; a request for the viewpoint the diagram already has changes nothing and is not audited, nor is a rejected one (unknown viewpoint, stale or missing version, missing permission, unknown or deleted diagram).

| Field | Value |
|---|---|
| Category / severity / outcome | `change` / `info` / `success` |
| Actor | the person or service account with `entity:write` |
| Target | `diagram`, ID of the diagram |
| Details | `name` of the diagram, `fromViewpointId`, `toViewpointId` and `conflicts`, the number of shown shapes and edges whose type the new viewpoint does not allow |

### `diagram.layout-saved`

The layout of a diagram was saved: all its shapes in drawing order and its edges, with the entities and connections created on the canvas ([US-074](../requirements/user-stories/US-074-create-process-diagram-and-place-bpmn-elements.md); change us-074-diagram-canvas, business object [Diagram](../business-objects/diagram.md), BR-DG-08). Every accepted save is audited and raises the version of the diagram, also when nothing differs. A rejected save (invalid shape or new entity, stale or missing version, missing permission, unknown or deleted diagram, too many shapes) is not audited and changes nothing. Each new entity of the save is audited as [`entity.created`](#entitycreated--entityupdated) with the same details as a batch create, each connection created with the layout (change us-074-diagram-connections) as `entity.created` with the endpoints in its details, like a connection of a batch, one batch ID for the connections of the save; each entity or connection changed with the layout (name, description, values; change us-074-diagram-entity-details) as [`entity.updated`](#entitycreated--entityupdated) with the same details and changes as a batch update (one batch ID for the entities of the save); an update without an effective change writes no event. A save rejected for a stale entity version (409 `entity-version-conflict`), an entity with an open issue (409 `entity-blocked`) or a missing mandatory value (422) is not audited and changes nothing; a denied restricted property is audited as `authz.denied`.

| Field | Value |
|---|---|
| Category / severity / outcome | `change` / `info` / `success` |
| Actor | the person or service account with `entity:write` |
| Target | `diagram`, ID of the diagram |
| Details | `name` of the diagram, the new `version`, and the numbers `added`, `changed` (entity, position, size or drawing order differ) and `removed` shapes, `entitiesCreated`, the numbers `edgesAdded`, `edgesChanged` (connection, shape or bend points differ) and `edgesRemoved` edges, `connectionsCreated`, and `parentsChanged`, the number of entities whose parent the save changed (change us-074-diagram-nesting; a new entity with a parent counts, a change to the current parent does not), and `connectionsRemoved`, the number of assignment connections and n-connections the save deleted softly (changes us-075-lane-assignments and us-066-lineage-view; each is audited as `entity.deleted`, and an assignment or n-connection created without an edge is counted in `connectionsCreated` and audited as `entity.created`). Shapes of a deleted entity and edges of a deleted connection are hidden and not counted; the nesting of shapes and the hierarchy lines are part of the layout and not counted separately |

Each parent the save changes (`parentChanges`, and the parent of a new entity) is audited as [`entity.parent-changed`](#entityparent-changed) with the agent of the save, in the same transaction; a new entity with a parent has `entity.created` and `entity.parent-changed`.

### `comment-thread.created` / `comment.added` / `comment.edited` / `comment.deleted` / `comment-thread.resolved` / `comment-thread.reopened`

A comment thread of a diagram was opened, resolved or reopened, or a comment was added, edited or deleted ([US-165](../requirements/user-stories/US-165-diagram-notes-and-threads.md); change us-165-diagram-notes-and-threads, business object [CommentThread](../business-objects/comment-thread.md), BR-CT-04). Opening a thread writes `comment-thread.created` and `comment.added` for its first comment; a reply that reopens a resolved thread writes `comment.added` and `comment-thread.reopened`. The events carry no comment text and no mentions. A rejected request (invalid text, anchor not found, mention not allowed, limit reached, another person's comment, unknown diagram) is not audited and changes nothing. Notes are changed by session operations and are audited with the operations of the diagram (see the history), not as events of their own.

| Field | Value |
|---|---|
| Category / severity / outcome | `change` / `info` / `success` |
| Actor | the person who acts (every person who may read the diagram; service accounts cannot comment) |
| Target | `diagram`, ID of the diagram |
| Details | `diagramId`, `threadId`; for the comment events also `commentId` |

### `diagram.checkpoint-created` / `diagram.checkpoint-renamed`

The current state of a diagram was named as a checkpoint, or a checkpoint was renamed ([US-166](../requirements/user-stories/US-166-diagram-checkpoints.md), [REQ-204](../requirements/req/REQ-204-diagram-checkpoints.md); change us-166-diagram-checkpoints, business object [Diagram](../business-objects/diagram.md), BR-DG-06). A rename to the name the checkpoint already has changes nothing and is not audited. A rejected request (invalid name, name in use, limit of 1000 checkpoints, stale version, unknown diagram or checkpoint, a reader, the local system admin account or a service account) is not audited and changes nothing. A checkpoint is never deleted.

| Field | Value |
|---|---|
| Category / severity / outcome | `change` / `info` / `success` |
| Actor | the person with `entity:write` |
| Target | `diagram`, ID of the diagram |
| Details | `diagramId`, `checkpointId`, for the creation `name` and `operationSeq` (the position of the state named), for the rename `oldName` and `newName` |

### `diagram.state-restored`

A state of a diagram was restored ([US-166](../requirements/user-stories/US-166-diagram-checkpoints.md), [REQ-204](../requirements/req/REQ-204-diagram-checkpoints.md); change us-166-diagram-checkpoints, BR-DG-15). Written in the transaction of the restore, which is applied as operations of the restoring person: each layout operation is audited as `diagram.operation-applied`, each entity or connection the restore deletes softly as `entity.deleted` and each one it restores as `entity.undeleted`, both with the reason `diagram-restore`. A rejected restore (stale version, outdated preview, 5,000 operations exceeded, refused operation, no permission, unknown state) is not audited and changes nothing.

| Field | Value |
|---|---|
| Category / severity / outcome | `change` / `info` / `success` |
| Actor | the person with `entity:write` (a person; the local system admin account and service accounts cannot restore) |
| Target | `diagram`, ID of the diagram |
| Details | `diagramId`, `checkpointId` and `checkpointName` or `versionId` (the state restored to), `restoredSeq` (its position), `operationCount`, `firstSeq` and `lastSeq` of the operations written, `skipped` (per item: `reason`, `entityId`, `attribute`) |

### `diagram.settings-updated`

The global setting "Ask for a new parent" of diagrams was changed ([US-074](../requirements/user-stories/US-074-create-process-diagram-and-place-bpmn-elements.md), [US-135](../requirements/user-stories/US-135-place-component-hierarchically.md); change us-074-diagram-nesting, business object [Viewpoint](../business-objects/viewpoint.md), BR-14). A write of the value the setting has, a stale or missing version and a missing permission are not audited and change nothing.

| Field | Value |
|---|---|
| Category / severity / outcome | `change` / `info` / `success` |
| Actor | the person with `viewpoint:manage` |
| Target | `diagram-settings`, ID `1` |
| Details | `setting` (`askNewParent`), `before` and `after` (the old and the new value) and the new `version` |

### `plateau.created` / `plateau.updated`

A plateau was created or edited ([US-084](../requirements/user-stories/US-084-create-plateau.md), [US-155](../requirements/user-stories/US-155-plateau-basis.md), [REQ-084](../requirements/req/REQ-084-create-plateau.md); change us-084-plateaus). The first baseline turns plateau mode on. Rejected writes (a broken rule, a realized plateau, a plateau in use, missing permission) are not audited.

| Field | Value |
|---|---|
| Category / severity / outcome | `change` / `info` / `success` |
| Actor | the person with `plateau:write` |
| Target | `plateau`, ID of the plateau |
| Details | `name`, `status` and `blueprintId` (created; absent without a blueprint, change us-109-patterns-reference-architectures); `name` and `fields`, the names of the changed fields among `name`, `description`, `validFrom`, `succeeds`, `basis` and `blueprint` (updated) |

### `plateau.went-live`

A plateau went live ([US-088](../requirements/user-stories/US-088-go-live-atomic-transition.md), [US-157](../requirements/user-stories/US-157-plateau-solutions-go-live.md), [REQ-088](../requirements/req/REQ-088-go-live-atomic-transition.md); change us-086-plateau-go-live): its active solutions went live, it became the baseline, and the old baseline was realized. Each solution writes its own `solution.went-live`, and each plateau that now succeeds the new baseline writes `plateau.updated` naming `succeeds`. A refused or failed go-live writes nothing.

| Field | Value |
|---|---|
| Category / severity / outcome | `change` / `info` / `success` |
| Actor | the person with `plateau:go-live` |
| Target | `plateau`, ID of the new baseline |
| Details | `name`, `realizedId` and `realizedName` (the old baseline), `solutionIds` (in the order of the go-live), and the sums `created`, `modified`, `retired`, `openIssues` and `documentsChanged` (the solution documents the go-live applied, change us-071-plateau-documentation) |

### `solution.created`

A solution was created in project mode or with plateau references ([US-038](../requirements/user-stories/US-038-create-solution.md), [REQ-038](../requirements/req/REQ-038-create-solution.md)). Rejected creations (taken or blank name, invalid input, missing permission) are not audited.

| Field | Value |
|---|---|
| Category / severity / outcome | `change` / `info` / `success` |
| Actor | the creating person (`solution:write`) |
| Target | `solution`, ID of the solution |
| Details | `name` (trimmed) |

### `solution.delta-added`

An entity delta was captured in a solution: a new entity (`new`), changes of an entity of the baseline (`modified`) or an entity of the baseline to retire (`retiring`) ([US-040](../requirements/user-stories/US-040-delta-new-entity.md), [US-041](../requirements/user-stories/US-041-delta-modified.md), [US-042](../requirements/user-stories/US-042-delta-retiring.md), [REQ-040](../requirements/req/REQ-040-capture-entity-deltas.md)). The event records the attributes of the delta as changes (`audit.event_changes`) with the value in the solution before (the value of the entity for `modified`, none for `new`) and after it; values of properties that are not `public` are stored encrypted like those of an entity write. The event has no entity target, so it is not part of the history of the entity, which stays unchanged until the go-live (`solution.went-live`). Rejected captures (validation error, completed solution, missing permission) are not audited.

| Field | Value |
|---|---|
| Category / severity / outcome | `change` / `info` / `success` |
| Actor | the capturing person (`solution:write`) |
| Target | `solution`, ID of the solution |
| Details | `solutionId`, `deltaId`, `deltaType`, and `entityId` (`modified`, `retiring`) or `metatypeId` and `name` (`new`); for `modified` also `fields`, the changed attributes (`name`, `description` and property names), without their values; the values are the changes of the event |

### `solution.delta-updated`

The changes of a delta `modified` were replaced, or the content of a delta `new` was edited ([US-177](../requirements/user-stories/US-177-change-proposed-entity.md); name, description and values change, the metatype does not) ([US-041](../requirements/user-stories/US-041-delta-modified.md), [REQ-040](../requirements/req/REQ-040-capture-entity-deltas.md)). The event records exactly the attributes this save changed, each with the value that applied in the solution before it and the one that applies after it; an attribute sent unchanged, hidden or not writable by the editor is not recorded, and one taken out of the delta is recorded from its delta value to the value of the entity. `fields` names the same attributes. Values of properties that are not `public` are stored encrypted. Rejected edits are not audited, and neither is an edit of a delta `new` that changes nothing. For a delta `new` the changes name the attributes from their old to their new value (`name`, `description`, a property); a restricted value is stored encrypted and appears in no detail, log or stream hint.

| Field | Value |
|---|---|
| Category / severity / outcome | `change` / `info` / `success` |
| Actor | the editing person (`solution:write`) |
| Target | `solution`, ID of the solution |
| Details | `solutionId`, `deltaId`, `deltaType` (`modified` or `new`), `entityId` (absent for `new`) and `fields` |

### `solution.delta-removed`

An entity delta was removed from a solution, with its property values ([REQ-040](../requirements/req/REQ-040-capture-entity-deltas.md)). Rejected removals are not audited.

| Field | Value |
|---|---|
| Category / severity / outcome | `change` / `info` / `success` |
| Actor | the removing person (`solution:write`) |
| Target | `solution`, ID of the solution |
| Details | the details of `solution.delta-added` for the removed delta; the changes of the event are the attributes of the delta from their value in the solution to the value without the delta (for `new` to none); a modification left without a change by the decision `apply` of a metamodel change is removed with `deltaId`, `deltaType`, `entityId` and `reason` = `metamodel-change` (US-154); for a delta `new`, `documentsInOtherSolutions` (the solution documents of other solutions that stay as orphaned documents, change us-071-plateau-documentation) |

### `solution.went-live`

A solution went live in project mode ([US-152](../requirements/user-stories/US-152-solution-go-live.md); change us-152-solution-go-live): its deltas `new` created entities, its deltas `modified` changed them, and its deltas `retiring` deleted them with their connections, in one transaction with the entity events. A rejected go-live (field conflicts, completed solution, missing permission) is not audited.

| Field | Value |
|---|---|
| Category / severity / outcome | `change` / `info` / `success` |
| Actor | the person who took the solution live (`solution:write`) |
| Target | `solution`, ID of the solution |
| Details | `name`, `created`, `modified`, `retired`, `retiredConnections`, `notInMetamodel`, `openIssues` (the metamodel violations taken live), `documentsChanged` (the solution documents that changed or created a repository document, change us-071-solution-documentation), `documentsBound` (the documents of other solutions that were bound to the entities the go-live created from deltas `new`, change us-071-plateau-documentation) |

The resolution of field conflicts before a go-live writes `solution.delta-updated` with `resolvedFields` (the keys of the resolved fields) and the changes of the resolution: for each resolved field from the value of the delta to the chosen value (to the value of the entity for `current`); a field whose value stays records no change.

### `solution.open-issues-resolved`

Open issues of a solution were resolved with a value, or by removing or discarding the value ([US-153](../requirements/user-stories/US-153-resolve-open-issues.md), [US-154](../requirements/user-stories/US-154-metamodel-change-in-solutions.md) AC4; change us-153-open-issues). The values are audited with `entity.updated` of each written entity. An issue whose violation no longer holds counts as resolved without an event. Rejected resolutions (invalid value, resolved issue, missing permission) are not audited.

| Field | Value |
|---|---|
| Category / severity / outcome | `change` / `info` / `success` |
| Actor | the resolving person (`solution:write`, or `entity:write` with the write roles of the values) |
| Target | `solution`, ID of the solution |
| Details | `solutionId`, `name`, `issueIds`, `entityIds` |

### `entity.deleted`

An entity was soft-deleted (ADR-019): directly with "Delete from repository" (`deleteEntity`, change s17-entity-delete; its children and connections follow as `entity.cascade-deleted`); by the go-live of a solution for a delta `retiring`, or as a connection of such an entity (change us-152-solution-go-live); as the automatically created composition connection of a previous parent, or as a structuring aid (change us-135-component-hierarchy). The entity leaves catalogs and baselines; its history stays.

| Field | Value |
|---|---|
| Category / severity / outcome | `change` / `info` / `success` |
| Actor | the person who took the solution live, changed the parent or deleted the structuring aid |
| Target | `entity`, ID of the entity; `entity_id` and `entity_name` |
| Details | `solutionId` (go-live) or `cause`: `parent-changed` (the connection of the previous parent) or `structuring-aid-deleted`, none for the direct deletion, which names `childCount` and `connectionCount` instead; `reason`: `diagram-restore` and `diagramId` when the deletion is part of the restore of a state of a diagram (change us-166-diagram-checkpoints), or `undo-of-creation` for the undo of a creation; `metatypeId`, `version` (the last version, unchanged) |

### `entity.cascade-deleted`

A child or a connection was deleted with the entity of a "Delete from repository" ([REQ-146](../requirements/req/REQ-146-diagram-delete-vs-entity-delete.md), ADR-019; change s17-entity-delete). Written in the transaction of the deletion, one per child on any level and one per connection; the entity itself is audited as `entity.deleted`. Rejected deletions (403, 404, 409, 412, 422, 428) are not audited.

| Field | Value |
|---|---|
| Category / severity / outcome | `change` / `info` / `success` |
| Actor | the deleting person (`entity:delete`) |
| Target | `entity`, ID of the child or connection; `entity_id` and `entity_name` (empty for modeled persons) |
| Details | `triggeredByEntityId` (the entity whose deletion took it along), `metatypeId`, `version` (unchanged) |

### `entity.undeleted`

A deleted entity was restored with its cascade, by `restoreDeletedEntity` or by a batch `upsert` of its external ID (ADR-019, #70; change s17-entity-delete). Distinct from `entity.restored`, the restore of a version. One event per restored entity and connection, in the transaction of the restore; a connection that stays deleted is not audited.

| Field | Value |
|---|---|
| Category / severity / outcome | `change` / `info` / `success` |
| Actor | the restoring person (`entity:restore`) |
| Target | `entity`, ID of the restored entity; `entity_id` and `entity_name` (empty for modeled persons) |
| Details | `batchId` for a batch upsert, `metatypeId`, `version` (unchanged, or the new version when the restore placed the entity at the top level), `triggeredByEntityId` for the rows restored with another entity, `reason`: `diagram-restore` and `diagramId` when the restoration is part of the restore of a state of a diagram (change us-166-diagram-checkpoints) |

### `entity.parent-changed`

The parent of an element entity was set, changed or cleared, or its structuring aid was deleted ([US-135](../requirements/user-stories/US-135-place-component-hierarchically.md), [US-136](../requirements/user-stories/US-136-structuring-aid-without-connection.md), [REQ-141](../requirements/req/REQ-141-component-hierarchy-explorer.md), [REQ-142](../requirements/req/REQ-142-implicit-parent-child-connection.md); change us-135-component-hierarchy). Setting the parent it already has changes nothing and is not audited; rejected changes are not audited. The connection created or deleted with it is audited by its own `entity.created` and `entity.deleted`.

| Field | Value |
|---|---|
| Category / severity / outcome | `change` / `info` / `success` |
| Actor | the person who changed the hierarchy |
| Target | `entity`, ID of the child; `entity_id` and `entity_name` (empty for modeled persons) |
| Details | `version` (after the change), `fromParentId` and `toParentId` where there was or is a parent, `cause` `undeleted` and `reason` (`Parent deleted` or `Hierarchy too deep`) when a restore placed the entity at the top level, `createdConnectionId`, `removedConnectionId` where there are such; IDs only, no names |
| Changes | one `audit.event_changes` row for the system field `parent_entity_id` with the old and the new parent ID as text |

### `documentation.document-started` / `documentation.chapter-created` / `documentation.chapter-updated` / `documentation.chapter-moved` / `documentation.chapter-deleted` / `documentation.chapter-restored`

The documentation of an entity in a document collection was started, or one of its chapters was created, saved, moved, deleted or restored to an earlier version ([US-071](../requirements/user-stories/US-071-answer-arc42-question.md), [US-129](../requirements/user-stories/US-129-create-document-item.md), [US-130](../requirements/user-stories/US-130-document-item-nesting.md), [REQ-069](../requirements/req/REQ-069-edit-arc42-documentation.md), UC-09; change us-071-entity-documentation D6). A change and its event are written in one transaction. A save that changes nothing, a move to the place the chapter has, and every rejected write (a taken alias, a limit, a read-only document, a stale or missing version, a missing permission) are not audited. Reads are not audited. The content of a chapter never reaches the audit trail.

| Field | Value |
|---|---|
| Category / severity / outcome | `change` / `info` / `success` |
| Actor | the person or service account that wrote (`entity:write`) |
| Target | `entity-document`, ID of the document; the common fields `entity_id` and `entity_name` stay reserved for `entity.*` events |
| Details | always `entityId` and `collectionId`; started also `chapterCount` and `locale`; created also `chapterId`, `title`, and `parentId` and `templateId` where there are some; updated also `chapterId`, `changedFields` (`title`, `alias`, `content`) and the new `version`; moved also `chapterId`, `oldParentId` and `newParentId` (absent at the root) and `oldPosition` and `newPosition`; deleted also `chapterId`, `title` and `deletedSubchapters` (the number of deleted subchapters); restored also `chapterId`, `restoredVersion` and the new `version` |

### `documentation.chapter-updated` (open version) / `documentation.chapter-version-closed`

A chapter is written together in real time ([US-178](../requirements/user-stories/US-178-write-document-together.md), [REQ-197](../requirements/req/REQ-197-presence-and-pointers.md), [REQ-203](../requirements/req/REQ-203-collaboration-security.md); change us-178-document-co-editing). A person who writes holds one open version per chapter. `documentation.chapter-updated` is written when the version **opens** (the first save of the person), not on every save that follows; `documentation.chapter-version-closed` when it closes.

| Field | Value |
|---|---|
| Category / severity / outcome | `change` / `info` / `success` |
| Actor | the person whose version it is (also when the sweep closes it) |
| Target | `entity-document` or `solution-document`, ID of the document |
| Details | opened: as `documentation.chapter-updated` (`entityId` and `collectionId`, or `solutionId`, `chapterId`, `changedFields`, `version`); closed: `chapterId`, `openedAt`, `closedAt`, `reason` (`idle`, `max`, `left`, `restore`, `write`, `go-live`, `read-only`), the final `version` and `changedFields`. No text of the chapter. |

### Documentation in a solution (`solutionId` on `documentation.*`, `documentation.document-discarded`, `documentation.conflict-resolved`, `documentation.document-reassigned`, `documentation.taken-live`)

The documentation of an entity within a solution ([US-071](../requirements/user-stories/US-071-answer-arc42-question.md), [US-158](../requirements/user-stories/US-158-document-within-a-solution.md), [REQ-206](../requirements/req/REQ-206-documentation-in-solutions.md), UC-09; change us-071-solution-documentation D3). Every accepted write of a solution document writes the events of the repository documentation above, with the target `solution-document` (ID of the solution document) and the details `solutionId` and, for a document of an entity, `entityId`, for a document of a delta `new` `deltaId`, always `collectionId`; `documentation.document-started` also has `copied` (whether a document was copied) and `sourceKind` (`repository`, `solution` or `templates`) and, for `solution`, `sourceSolutionId` and `sourceDocumentId` (change us-071-plateau-documentation). Rejected writes (a limit, a read-only document, a completed solution, a stale or missing version, a missing permission) and reads are not audited. The content of a chapter never reaches the audit trail.

| Event | When | Details besides the common ones |
|---|---|---|
| `documentation.document-discarded` | the solution document was discarded with its chapters, versions and removed chapters (`solution:write`) | `chapterCount` |
| `documentation.conflict-resolved` | a documentation conflict was resolved (`solution:write`) | `chapterId`, `kind` (`changed-in-both`, `deleted-in-repository`, `deleted-in-solution`), `resolution` (`merged`, `keep`, `drop`, `keep-deletion`, `withdraw-deletion`), `repositoryVersion` where one was merged against, in a solution of a plateau `origin` (`repository` or the ID of the earlier solution whose state was merged against) |
| `documentation.document-reassigned` | an orphaned solution document was assigned to another entity or delta `new` (`solution:write`; change us-071-plateau-documentation); target `solution-document` | `entityId` or `deltaId` (the new subject), `subjectName` (the name stored before), `collectionId` |
| `documentation.taken-live` | the go-live applied a solution document to the repository document, one event per document in the transaction of the go-live; target `entity-document`, ID of the repository document; the actor is the person who took the solution live | `solutionId`, `documentId` (the solution document), `entityId`, `collectionId`, `createdDocument`, `changedChapters`, `createdChapters`, `movedChapters`, `deletedChapters` |

| Field | Value |
|---|---|
| Category / severity / outcome | `change` / `info` / `success` |
| Actor | the person who wrote (`solution:write`), for `documentation.taken-live` the person who took the solution live |

## Planned Event Types

Named in ADR-033 §8 and written by later changes: `role.assigned`, `role.revoked`, `settings.changed`, `settings.audit-retention-changed`, `analytics.query.executed`, `analytics.query.rejected`, `audit.exported`, `audit.retention-purged`, `audit.integrity-verified`, `audit.integrity-violation`, further `entity.*`, further `metamodel.*` (connection metatypes, fork).
