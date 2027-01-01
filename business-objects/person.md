---
identifier: person
name_de: Person (Konto)
name_en: Person (Account)
version: 0.14.0
status: draft
maturity: initial
owner_role: Business Engineer
aliases:
  - Mitarbeiter:in
  - User
  - Benutzer (im Kontext der Tool-Authentifizierung)
  - Principal
  - Service Account (personType = service-account)
related_capabilities: []
references:
  - concept: concept/20-entities/08-organization-roles-persons.md
  - adr: adrs/ADR-032-authorization-model.md
  - adr: adrs/ADR-033-audit-trail-hardening.md
---

# Business Object: Person (Account)

## Definition

A person is the account through which a human (or, as service account, an external system) is known to and acts in OEA; it is the principal to which authorization roles are assigned. The human as part of the modeled enterprise is represented separately by a Person entity in the EA repository, to which the account can be linked.

## Description

In the EA repository, a person is typically **referenced, not mastered**: master data (name, email, employment status) comes from HR systems or an identity provider (e.g. Entra ID, Authentik) and is only referenced or held at a reduced level of detail (see `detailLevel`). This protects against GDPR conflicts caused by duplicate storage of personnel data.

**Account and Person entity** ([ADR-032](../adrs/ADR-032-authorization-model.md) §2):

- The **account** (this business object, table `persons`) authenticates and receives [authorization roles](./authorization-role.md) through [role assignments](./role-assignment.md) and [IdP group mappings](./idp-group-mapping.md).
- The **Person entity** (EA content, an element of the configured *person metatype*, §8.3) fills [business roles](./role.md) through RoleAssignment connections; this grants no access.
- The **account link** (`entityId`) connects both. It is needed for connection-scoped property visibility (REQ-127: traversal starts at "the user's Person entity"). Security administration configures which metatype is the person metatype (`visibility_settings.person_metatype_id`, `visibility:configure`); the link counts only while its element is active and of that metatype or one of its subtypes. Because it affects access, it is set only by principals with `person:manage`, never for the own account (SoD-1), and audited (`person.account-linked`).

**Identity binding**: a human account is bound to the immutable pair (`issuer`, `subject`) of an identity provider (REQ-166); logins are matched only on this pair, never on e-mail (REQ-004). A person may have several bindings (one per configured provider). Local authentication uses [local credentials](./local-credential.md) instead.

**Service accounts** (`personType = service-account`) represent external systems (ADR-026). They authenticate only with [machine credentials](./machine-credential.md), hold only roles flagged `assignableToServiceAccounts`, have no sessions, no identity binding and no account link.

**Protected identity mapping and anonymization** ([ADR-033](../adrs/ADR-033-audit-trail-hardening.md) §3, REQ-189): [audit events](./audit-event.md) reference a person only by actor type and surrogate key (`persons.id`); names and e-mail addresses exist only in this business object (and in the system admin account) and are resolved at read time for principals holding `audit:read`, and for the events of metamodel changes for principals holding `metamodel:write` (US-034). Anonymizing a person sets `detailLevel = anonymized`, replaces `name` by a pseudonym and removes `email`, `employeeId` and `externalReference`. Audit records are never modified; they keep the key, which then points to a pseudonymous account. Anonymization also removes the person's identity bindings (`person_identities`) and the link to the EA person entity (`entityId`) (ADR-037 §6).

## Attributes

| Attribute | Type | Optional | Default | Constraints | Description |
|---|---|---|---|---|---|
| personType | enum | required | human | `[human, service-account]`; immutable | Kind of principal |
| name | string | required | | anonymized: replaced by the pseudonym `anonymized-<id>` | Display name |
| description | string | optional | | at most 1000 characters; service accounts only | Purpose of a service account, e.g. the external system it serves |
| employeeId | string | optional | | null for service accounts; removed on anonymization | Internal employee number, if available |
| email | string | conditional | | valid email address; unique; required unless `detailLevel = anonymized`, then empty | Contact address; **not** a login identity (REQ-166) |
| status | enum | required | invited | `[invited, active, inactive, offboarded]`; service accounts never `invited` | Lifecycle status (replaces `active: boolean`) |
| statusChangedAt | datetime | required | | | Time of the last status change |
| statusChangedBy | principal | optional | | person or system admin account; empty = system transition | Actor of the last status change |
| startDate | date | optional | | | Start of affiliation |
| endDate | date | optional | | | End of affiliation |
| externalReference | composite | optional | | fields `system`, `id`; removed on anonymization | Reference to the HR master system (§8.7); not used for login |
| identities | composite (list) | optional | | human only; see Identity Binding | Bindings to identity providers |
| entityId | reference | optional | | target: an element of the configured person metatype or a subtype; unique; human only | Account link to EA content (ADR-032 DM-7) |
| mappedEntityId | reference | optional | | target: an active element of the person metatype or a subtype; unique; only without a manual `entityId`; derived, never written by an administrator | The account link through the account mapping (change `us-075-lane-assignments`): the element whose value of the mapping property equals the account attribute (`email` or `idp-subject`); the effective link is `entityId`, else `mappedEntityId` |
| entityLinkedAt / entityLinkedBy | datetime / principal | conditional | | set with `entityId`; principal ≠ this account | Who set the account link and when; planned, until then recorded only in the audit trail (`person.account-linked`) |
| detailLevel | enum | required | reference-only | `[full, reference-only, anonymized]`; service accounts always `reference-only` | Controls how much personal data is held |
| uiLanguage | string | optional | – | BCP 47 `[de, en, fr, it]`; no value means the language of the browser; set by the person (`PUT /me/preferences`); ignored for service accounts | UI language (US-140) |
| spellCheckEnabled | boolean | required | true | set by the person (`PUT /me/preferences/spell-checking`); does not raise `version`; ignored for service accounts | The spell checking of the chapter editor is on (REQ-080 AC7) |
| spellCheckStyleHints | boolean | required | true | as `spellCheckEnabled` | Style matches of LanguageTool are underlined (REQ-080 AC4) |
| spellCheckLanguage | string | optional | – | `[en-US, en-GB, de-DE, de-AT, de-CH, fr, it]`; no value means the check follows the UI language; as `spellCheckEnabled` | Language override of the spell checking (REQ-080 AC2) |
| uiTheme | enum | required | system | `[light, dark, system]` | Preferred UI color scheme (REQ-135) |
| createdAt | datetime | required | | | Creation (invitation) time |
| version | integer | required | 1 | >= 1; raised by one by every change of the person row (name, description, status, entity link, roles of a service account set through its update), also by the recomputation of `mappedEntityId` (ADR-052) | Version of the person and of the service account for optimistic locking: the `If-Match` of `setPersonEntityLink`, `changePersonStatus`, `updateServiceAccount` and `deleteServiceAccount` |

### Identity Binding (table `person_identities`)

| Attribute | Type | Optional | Default | Constraints | Description |
|---|---|---|---|---|---|
| authProvider | reference | required | | target: configured OIDC provider | Provider |
| issuer | string | required | | exact `iss` of the provider | Issuer |
| subject | string | required | | immutable subject claim (`sub`; Entra ID: `oid` with the tenant in the issuer) | Subject |
| linkMethod | enum | required | | `[admin-entered, email-match]` | How the binding was created |
| linkedAt | datetime | required | | | Creation |
| confirmedAt / confirmedBy | datetime / principal | conditional | | required before first use if `linkMethod = email-match` (only with `email_verified = true`, REQ-166 AC4) | Administrator confirmation |
| lastLoginAt | datetime | optional | | | Last login via this binding |
| version | integer | required | 1 | >= 1; raised by one by every change (ADR-052); a login does not raise it | Version of the identity binding for optimistic locking: the `If-Match` of its deletion |

Uniqueness: (`issuer`, `subject`) across all persons.

## Relationships

| Relationship | Target Object | Cardinality | Optional | Description |
|---|---|---|---|---|
| holdsRoles | [role-assignment](./role-assignment.md) | 1:n | yes | Local authorization role assignments (never hard-deleted) |
| ownsCredentials | [local-credential](./local-credential.md) | 1:n | yes | Local authentication material (human only) |
| ownsMachineCredentials | [machine-credential](./machine-credential.md) | 1:n | yes | Client secrets (service account only) |
| hasSessions | [session](./session.md) | 1:n | yes | Login sessions (human only) |
| linkedEntity | Person entity (EA content) | 1:1 | yes | Account link (`entityId`) |
| linkedAdminAccount | [system-admin-account](./system-admin-account.md) | 1:1 | yes | Local system admin account linked to this person (SoD-1) |
| fillsRoles | [role](./role.md) | n:m | yes | Business roles, resolved through the linked Person entity and its RoleAssignment connections (§8.3); no authorization effect |
| memberOf | organization-unit | n:m | yes | Organizational units (EA content, via the Person entity) |

**Notes**: `fillsRoles` refers to business roles only (ADR-032 DM-4). Effective permissions come exclusively from `holdsRoles` and IdP-derived session roles.

## Lifecycle

```text
invited → active ⇄ inactive
   │         │        │
   └─────────┴────────┴──► offboarded
```

**States**:

- `invited`: account created (pre-provisioned), not yet logged in; role assignments may be prepared but are not effective; login allowed (REQ-004)
- `active`: can log in; role assignments are effective
- `inactive`: temporarily without access (e.g. parental leave); login rejected (REQ-004); assignments retained; all sessions revoked (REQ-164)
- `offboarded`: left the organization or mandate; login rejected; all sessions revoked and all local assignments revoked (UC-23 A2); history and audit retained

**Transitions**:

- `invited → active`: first successful login (REQ-007); system transition
- `active → inactive`, `inactive → active`: principal with `person:manage` or HR master system
- `* → offboarded`: principal with `person:manage` or HR master system; rejected if it removes the last path to `system-admin` (SoD-7)
- `offboarded → invited`: reactivation, only if the setting `allowReactivationOfOffboarded` is enabled (default off, owner decision Q19); principal with `person:manage`; the person returns without role assignments and without local factors, and existing identity bindings must be confirmed again
- Service accounts: created as `active`; `active → inactive` with `service-account:manage`, final (owner decision 2026-11-14): a deactivated service account is never reactivated, its secret and roles are revoked

## Business Rules

| Rule ID | Statement | Trigger | Compliance Reference |
|---|---|---|---|
| BR-01 | The concept constraint `person-minimum-role` applies to the Person **entity** in the EA model (business roles); an account without authorization role assignment can log in with restricted access (REQ-003) | onUpdate (EA content) | concept §8.3 |
| BR-02 | Personal data with `detailLevel: full` may only be held if there is no HR master system connection | onCreate, onUpdate | GDPR Art. 5 (data minimization) |
| BR-03 | Session creation requires a matching identity binding (`issuer`, `subject`) or a local credential, and status `invited` or `active`; e-mail is never used to match a login | onLogin | REQ-004, REQ-166 |
| BR-04 | Leaving status `active` revokes all sessions and refresh tokens within 60 s; `offboarded` additionally revokes all local role assignments | onUpdate | REQ-164, UC-23 A2 |
| BR-05 | The account link `entityId` is set only by a principal with `person:manage`, never for its own account (or the account linked to its system admin account), and is audited | onUpdate | ADR-032 SoD-1, DM-7 |
| BR-10 | An account in status `invited` or `active` without a manual link is linked to the one active person element, not linked manually to another account, whose value of the mapping property equals the account attribute (`email` ignoring case, or a subject of one of its identity bindings), if no other taking-part account has that value; several matches give no link and a conflict. The link is recomputed with every change of its inputs, never touches person elements or their connections, and never gives the acting account a new link (SoD-1: 403 and `authz.denied`) | onCreate, onUpdate, onDelete, onRestore, onLogin excluded | REQ-127, ADR-032 SoD-1, owner decisions 2026-11-27 |
| BR-06 | Service accounts have no identity binding, no local credentials, no sessions, no account link and are never targets of IdP group mappings | onCreate, onUpdate | ADR-032 SoD-4, REQ-176 |
| BR-07 | Reactivation of an `offboarded` person is rejected unless the setting `allowReactivationOfOffboarded` is enabled; a reactivated person starts in `invited` without role assignments and without local credentials | onUpdate | owner decision Q19, REQ-004 |
| BR-08 | Anonymization sets `detailLevel = anonymized`, replaces `name` by the pseudonym `anonymized-<id>` and removes `email`, `employeeId` and `externalReference`; audit records are not changed and keep referencing the person key. `email` may be empty only for anonymized persons | onAnonymize | REQ-189, ADR-033 §3, GDPR Art. 17(3)(b) |
| BR-09 | Names and e-mail addresses of persons are never copied into audit records; they are resolved from this object only for principals holding `audit:read` | onAuditWrite, onAuditRead | ADR-033 §3, REQ-189 AC3 |

## Examples

**Example 1**: Human account with OIDC binding and account link

```yaml
personType: human
name: Kurt Lead Enterprise Architect
email: kurt@example-sme.com
status: active
detailLevel: reference-only
identities:
  - issuer: "https://login.microsoftonline.com/<tenant-id>/v2.0"
    subject: "6f1a…"          # Entra ID oid
    linkMethod: admin-entered
entityId: 3311                # Person entity "Kurt" in the EA model
# authorization roles: see role-assignment (enterprise-architect, metamodel-admin)
```

**Example 2**: Service account

```yaml
personType: service-account
name: ci-scanner
email: ci-scanner@example-sme.com
status: active
detailLevel: reference-only
```

## Delimitation from Similar Objects

- **NOT** the Person entity (EA content): the entity describes the human in the modeled enterprise and fills business roles; the account is the OEA principal.
- **NOT** [role](./role.md) / [authorization-role](./authorization-role.md): roles describe responsibility or permissions, independent of who holds them.
- **NOT** [system-admin-account](./system-admin-account.md): the bootstrap account is not a person, but may be linked to one.
- **NOT** organization-unit.

## Usage in Use Cases

- [UC-01: Login](../requirements/use-cases/UC-01-login.md)
- [UC-02: System Admin Bootstrapping](../requirements/use-cases/UC-02-system-admin-bootstrapping.md)
- [UC-03: Set Up Authentication Method](../requirements/use-cases/UC-03-set-up-authentication-method.md)
- [UC-23: Manage Roles and Role Assignments](../requirements/use-cases/UC-23-manage-roles-and-role-assignments.md)

## Concept Reference

- [§8.3 Person](../concept/20-entities/08-organization-roles-persons.md)
- [§8.7 Mastership with HR Systems](../concept/20-entities/08-organization-roles-persons.md)
- [§21.8 Authentication/Authorization](../concept/70-platform/21-api-architecture.md)

## Notes

The personal data of a person can be exported as one file (REQ-189, [US-185](../requirements/user-stories/US-185-export-personal-data.md), change `us-185-export-personal-data`): the account with everything that refers to it, or a person who exists only as an element of the EA model. A new reference to `persons` in the schema needs a decision whether it belongs to the export; a test enforces it.

The transitions `active ⇄ inactive` and `invited`/`active`/`inactive` → `offboarded` are realized by `changePersonStatus` (change `us-148-person-lifecycle`). `offboarded → invited` is rejected while `allowReactivationOfOffboarded` cannot be enabled, and status changes of service accounts are rejected there: a service account is deactivated only by `deactivateServiceAccount` (change `us-142-service-accounts`), and for good. Names of service accounts are unique ignoring case.

First modeled in the context of UC-01 Login. Version 0.3.0 implements ADR-032 DM-4/DM-7 and the security review follow-ups SEC-06/SEC-07: the boolean `active` could not express `inactive` vs. `offboarded` and REQ-004 checks the lifecycle status; e-mail-based matching allowed account takeover, hence the separate identity binding with a unique (`issuer`, `subject`) constraint. The binding is a separate table instead of reusing `external_ref_system/external_ref_id`, because those reference the HR master system and a person may log in through more than one provider. `personType` was already in the data model and is now documented here.

Version 0.5.0 implements ADR-033 DM-A10: audit records no longer contain actor names or e-mail addresses, so anonymization can be done in this object alone without touching append-only audit records. `email` therefore became nullable for anonymized persons (DB CHECK in `docs/data-model.puml`).

Open questions:

- Retention period and trigger of anonymization for offboarded accounts (security review SEC-28, PR-33); whether identity bindings (`issuer`, `subject`) and the account link are removed on anonymization as well.

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-06-24 | Business Engineer | Initial draft in the context of UC-01 Login |
| 0.2.0 | 2026-06-28 | Business Engineer | Added `uiTheme` attribute (REQ-135: dark mode preference per person, persisted server-side) |
| 0.3.0 | 2026-10-13 | Business Engineer | ADR-032 / security review: `active` → lifecycle `status`; identity binding (`issuer`, `subject`, unique); account link `entityId` to the Person entity (DM-7); `personType` documented; `fillsRoles` limited to business roles, authorization via `role-assignment` (DM-4); BR-01 reworded, BR-03 to BR-06 added |
| 0.4.0 | 2026-10-13 | Lukas Mathis | Reactivation of offboarded persons configurable (`allowReactivationOfOffboarded`, default off; owner decision Q19) |
| 0.5.0 | 2026-10-13 | Business Engineer | ADR-033 DM-A10 / REQ-189: protected identity mapping documented; anonymization (pseudonymous name, `email`/`employeeId`/`externalReference` removed, audit keeps the key); `email` conditional; BR-08, BR-09 added |
| 0.6.0 | 2026-11-04 | Business Engineer | `uiLanguage` optional without default; no value means the browser language (change `us-140-dynamic-labels`, design D6) |
| 0.7.0 | 2026-11-05 | Business Engineer | Names resolved also for metamodel administrators reading the metamodel changes (change `us-034-metamodel-changes`) |
| 0.8.0 | 2026-11-11 | Business Engineer | `entityId` references an element of the configured person metatype instead of a fixed metatype `person`; `entityLinkedAt/By` planned (change `us-127-connection-scoped-visibility`) |
| 0.9.0 | 2026-11-14 | Business Engineer | `description` for service accounts; unique names of service accounts; deactivation of a service account is final (change `us-142-service-accounts`) |
| 0.10.0 | 2026-11-27 | Change us-075-lane-assignments | `mappedEntityId`: the account link through the configurable account mapping (a string property of the person metatype and the account attribute `email` or `idp-subject`); a manual link takes precedence; BR-10 (owner decisions 2026-11-27) |
| 0.11.0 | 2026-12-06 | Change api-2-if-match-shared-resources | Attribute `version` of the person and of the identity binding (ADR-052): the person covers name, description, status, entity link and the roles of a service account set through its update; credentials, bindings and role assignments are rows of their own |
| 0.12.0 | 2026-12-10 | Change us-082-spell-checking | Spell checking preferences `spellCheckEnabled`, `spellCheckStyleHints` and `spellCheckLanguage` (REQ-080) |
| 0.13.0 | 2026-12-17 | Change us-150-four-eyes-approval | A person receives in-app notifications (`notifications`, US-150): approval requests, decisions and privileged changes; read with `GET /me/notifications`, kept 90 days |
| 0.14.0 | 2027-01-01 | Change us-185-export-personal-data | Export of the personal data (REQ-189 AC1); no attribute changed |
