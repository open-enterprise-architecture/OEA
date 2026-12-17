---
identifier: system-settings
name_de: Instanz-Einstellungen
name_en: System Settings
version: 0.7.0
status: draft
maturity: initial
owner_role: Business Engineer
aliases:
  - Instance Settings
  - SystemSettings
related_capabilities: []
references:
  - concept: concept/70-platform/22-analyzability.md
  - adr: adrs/ADR-001-urn-schema.md
  - adr: adrs/ADR-032-authorization-model.md
  - adr: adrs/ADR-033-audit-trail-hardening.md
  - adr: adrs/ADR-034-secured-raw-analytics.md
---

# Business Object: System Settings

## Definition

The system settings are the single, instance-wide set of operator-controlled switches and limits of an OEA instance that can be changed at runtime by a principal holding `settings:manage`.

## Description

Each OEA instance has exactly one settings record (table `system_settings`, single row). Settings change behavior without a redeployment; deployment-time configuration (database URLs, credentials, keys, migration roles) is not part of this object.

Settings that need protection against the administrators who manage them are deliberately **not** here: the audit retention period is an append-only series in the audit schema with a database-enforced floor (see [audit event](./audit-event.md), `AuditRetentionSetting`; ADR-033 §4). `auditRetentionDays` was removed from the generic settings.

## Attributes

| Attribute | Type | Optional | Default | Constraints | Description |
|---|---|---|---|---|---|
| instanceSlug | string | required | | `^[a-z0-9][a-z0-9-]{1,61}[a-z0-9]$` (3–63 characters); immutable after bootstrapping | Instance part of external URNs `urn:oea:{instance-slug}:{id}` (ADR-001); set once during bootstrapping (UC-02) |
| setupPhaseEndedAt | datetime | optional | | set once, never reset | End of the setup phase ([ADR-042](../adrs/ADR-042-setup-phase-without-second-factor.md)); `null` while the system admin may log in with password only |
| setupPhaseEndedByAction | enum | optional | | `[identity-binding, idp-group-mapping, role-assignment, person-credential, service-account]` | Action that ended the setup phase |
| approvalTimeoutDays | integer | required | 7 | 1 to 30 | Timeout in days of a new approval request (US-150, V72); with `version` of the resource `/admin/settings/privileged-change-approval` (ADR-052) |
| privilegedAssignmentApproval | boolean | required | false | | Four-eyes approval for privileged role assignments, permissions and IdP group mappings (owner decisions Q15, Q18) |
| allowReactivationOfOffboarded | boolean | required | false | | Whether an `offboarded` person can be reactivated (owner decision Q19) |
| sessionRetentionDays | integer | required | 30 | > 0 | Days an ended session record is kept (owner decision Q20, REQ-189 AC4) |
| analytics.enabled | boolean | required | false | | Raw SQL analytics on/off; enabled by the operator after provisioning the `oea_analytics` credentials (ADR-034 §7) |
| analytics.statementTimeoutSeconds | integer | required | 30 | 1–120 | Maximum execution time of one analytics query |
| analytics.maxRows | integer | required | 10000 | 1–100000 | Row limit; result marked truncated above |
| analytics.maxResultBytes | integer | required | 10485760 | > 0 | Result size limit (10 MB of serialized JSON) |
| analytics.maxConcurrentPerPrincipal | integer | required | 2 | > 0 | Concurrent analytics queries per principal |
| analytics.queriesPerMinute | integer | required | 30 | > 0 | Analytics queries per principal and minute |
| analytics.poolSize | integer | required | 4 | > 0; must match the `CONNECTION LIMIT` of `oea_analytics` | Size of the separate analytics connection pool (global concurrency) |
| passwordPolicy.minLength | integer | required | 12 | 12–128; not below the operator floor | Minimum length of a new local password (REQ-028, REQ-169) |
| passwordPolicy.requireUppercase, requireLowercase, requireDigits, requireSpecialChars | boolean | required | false | `true` if the operator floor requires it | Character types a new local password must contain; special characters are the printable ASCII characters that are neither letters nor digits |
| passwordPolicy.expiryDays | integer | required | 0 | 0–3650; `0` = no expiry; not above a non-zero operator ceiling | Days after which a self-set password must be changed at the next login (REQ-028 AC2) |
| passwordPolicy.historyCount | integer | required | 0 | 0–24; not below the operator floor | Previous passwords, including the current one, that must not be reused (REQ-028 AC3) |
| personPasswordLogin | boolean | required | true | can be switched on only while the operator permits password login of persons | Administrators' switch of the password login of persons (US-011) |
| secondFactorPolicy.enforced | boolean | required | false | always `true` while the operator forces it (`oea.auth.second-factor.enforced`) | A person without second factor must enroll one after the password login (REQ-020, US-031) |
| secondFactorPolicy.exemptRoles | list of role IDs | required | empty | existing roles without admin-class permission | Roles that need no second factor; a person is exempt only if every locally assigned role is in the list (REQ-029, US-028) |
| diagramRendering.plantumlServerUrl | string | optional | `null` | 1–2000 characters; absolute `https` URL, or `http` for an allowed host; no user info, query or fragment | URL of the PlantUML server that renders `plantuml` blocks; `null` = not configured, no source leaves the instance (owner decision Q9). Stored in the table `diagram_rendering_settings` (V57) |
| diagramRendering.allowedHosts | list of strings | required | empty | at most 20; each a host name or IP address of 1–253 characters, without scheme, port or path, unique ignoring case | Internal hosts of the PlantUML server that may resolve to private addresses (REQ-178) |
| diagramRendering.drawioEditorUrl | string | optional | `null` | 1–2000 characters; an origin: `https`, or `http` with a loopback host; no path, query, fragment or user info | Origin of the Draw.io editor, which the browser frames; `null` = no editor. The content security policy of the portal follows it |
| diagramRendering.drawioEntitySearch | boolean | required | false | `true` only with a Draw.io editor URL | "Entity search in Draw.io labels": the embed URL of the editor loads the OEA plugin of the shipped container (`p=rnd`) and leaves out `offline=1`; off, the URL is unchanged and there is no search. Stored in `diagram_rendering_settings` (V64) |
| spellChecking.languageToolUrl | string | optional | `null` | 1–2000 characters; absolute `https` URL, or `http` for an allowed host; no user info, query or fragment | URL of the LanguageTool server of the spell checking of the chapter editor; `null` = not configured, only the browser checks and no chapter text leaves the instance (REQ-080, owner decision 2026-12-07). Stored in the table `spell_checking_settings` (V65) |
| spellChecking.allowedHosts | list of strings | required | empty | at most 20; each a host name or IP address of 1–253 characters, without scheme, port or path, unique ignoring case | Internal hosts of the LanguageTool server that may resolve to private addresses (REQ-178) |
| spellChecking.version | integer | required | 1 | >= 1; raised by one by every change | Version for optimistic locking: the `If-Match` of the update of the spell checking settings (V65) |
| updatedAt | datetime | required | | | Time of the last change |
| updatedBy | principal | optional | | person or system admin account | Actor of the last change |
| passwordPolicy.version, secondFactorPolicy.version | integer | required | 1 | >= 1; each raised by one by the change of its policy (ADR-052) | Versions for optimistic locking: the `If-Match` of the update of the password policy and of the second-factor policy (V60); separate, so that the two forms do not invalidate each other |

Per-request analytics values (`maxRows`, `timeoutSeconds`) may only lower these limits.

## Relationships

| Relationship | Target Object | Cardinality | Optional | Description |
|---|---|---|---|---|
| updatedBy | [person](./person.md) or [system-admin-account](./system-admin-account.md) | n:1 | yes | Last editor |

## Lifecycle

No lifecycle; the single record is created by the first migration with the defaults and only updated afterwards.

## Business Rules

| Rule ID | Statement | Trigger | Compliance Reference |
|---|---|---|---|
| BR-01 | Settings can be changed only by principals holding `settings:manage`; every change is audited (`settings.changed`) with old and new value | onUpdate | ADR-032, REQ-175 |
| BR-02 | Exactly one settings record exists per instance | onCreate | – |
| BR-03 | Analytics limits are enforced by the server; a request can only lower them; `analytics.statementTimeoutSeconds` cannot exceed the role default of `oea_analytics` | onAnalyticsQuery | ADR-034 §5, REQ-186 |
| BR-04 | The audit retention period is not a system setting; it is changed only through the dedicated retention operation (floor 365 days, reductions effective after 30 days) | onUpdate | ADR-033 §4, Q10 |
| BR-05 | The effective value of every password policy rule is the stricter of the stored value and the operator floor (`oea.auth.password-policy.*`); a stored value below a floor is rejected; changes are audited as `settings.password-policy-changed` | onUpdate, onPasswordSet | REQ-028, owner decision 2026-10-29 |
| BR-06 | The diagram rendering settings (PlantUML server URL, allowed internal hosts, Draw.io editor URL, entity search switch) are a record of their own with a version; a change needs `If-Match`, is audited as `settings.diagram-rendering-changed` with the old and new values of the changed fields, and a write that changes nothing keeps the version | onUpdate | REQ-178, REQ-078, owner decisions Q9 and 2026-12-05 |

## Examples

**Example 1**: Analytics enabled with lower limits

```yaml
analytics.enabled: true
analytics.statementTimeoutSeconds: 20
analytics.maxRows: 5000
analytics.poolSize: 4
sessionRetentionDays: 30
privilegedAssignmentApproval: true
```

## Distinction from Similar Objects

- **NOT** [metamodel-configuration](./metamodel-configuration.md): the metamodel shapes EA content; system settings control platform behavior.
- **NOT** deployment configuration: secrets, keys, database credentials and role names are set at deployment time, not through `settings:manage`.
- **NOT** the audit retention setting: see [audit-event](./audit-event.md).

## Usage in Use Cases

- No dedicated use case yet; settings are maintained by the system admin ([UC-02: System Admin Bootstrapping](../requirements/use-cases/UC-02-system-admin-bootstrapping.md) creates the first administrator).

## Concept Reference

- [§22 Analyzability and Query Architecture](../concept/70-platform/22-analyzability.md)
- [§21.8 Security and Authorization](../concept/70-platform/21-api-architecture.md)

## Notes

Change `us-031-second-factor-enforcement` adds the second-factor policy as typed columns (`second_factor_enforced`, `second_factor_exempt_roles`), read and written through `/admin/settings/second-factor-policy`.

Change `us-027-password-administration` adds the password policy and the switch `personPasswordLogin` as typed columns (`password_*`, `person_password_login`); they are read and written through `/admin/settings/password-policy`, not the general settings operation, which stays planned.

Created for ADR-034 DM-5. The settings were so far referenced by other business objects (`privilegedAssignmentApproval`, `allowReactivationOfOffboarded`, `sessionRetentionDays`) and the API schema `SystemSettings`, but not modeled. The storage form (single typed row with database CHECKs instead of a key-value table) is a modeling proposal, chosen so that value ranges are enforced in the database. Further settings defined only in the API (`SystemSettings` in `api/openapi.yaml`) still have to be added here.

Resolved (change `us-013-local-bootstrapping`): the audit checkpoint interval (ADR-033 §6, 5–1440 minutes, default 60) is deployment configuration (`oea.audit.checkpoint-interval`), not an instance setting. The single row is created by the bootstrapping together with `instanceSlug`; until then the instance counts as not bootstrapped.

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-10-13 | Business Engineer | Initial draft for ADR-034 DM-5 (analytics settings); existing settings of ADR-032 / Q19 / Q20 consolidated; audit retention excluded (ADR-033 §4) |
| 0.2.0 | 2026-10-15 | Business Engineer | `instanceSlug` (ADR-001, set by the bootstrapping, UC-02); checkpoint interval resolved as deployment configuration |
| 0.3.0 | 2026-10-15 | Business Engineer | Setup phase attributes (ADR-042) |
| 0.4.0 | 2026-10-30 | Business Engineer | Password policy and `personPasswordLogin` (change `us-027-password-administration`, REQ-028, US-027) |
| 0.5.0 | 2026-10-30 | Business Engineer | Second-factor policy (change `us-031-second-factor-enforcement`, REQ-020, REQ-029) |
| 0.6.0 | 2026-12-06 | Change api-2-if-match-shared-resources | Versions of the password policy and the second-factor policy (V60, ADR-052) |
| 0.7.0 | 2026-12-10 | Change us-082-spell-checking | `spellChecking.languageToolUrl`, `allowedHosts` and `version` (V65, REQ-080 AC3 AC6, owner decisions 2026-12-07 and 2026-12-10) |
| 0.8.0 | 2026-12-17 | Change us-150-four-eyes-approval | `approvalTimeoutDays` and the version of the setting "Four-eyes approval" (V72, US-150, REQ-194); switching off cancels pending requests; enabling needs two active administrators |
