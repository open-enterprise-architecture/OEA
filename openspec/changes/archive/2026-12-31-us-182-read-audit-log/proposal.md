# Proposal: US-182 Read the audit log

## Why

OEA records every change, access and security event since its first version, but reading the events needs access to the database, which auditors do not and should not have. Second and last story of sprint S27.

## Business context

- Use cases: UC-23
- User stories: US-182
- Requirements: REQ-228, REQ-175, REQ-160, REQ-189
- Business objects: Person, Entity
- ADRs: ADR-013, ADR-024, ADR-032, ADR-033

Owner decisions of 2026-12-31:

- A holder of `audit:read` sees the old and new values of an entity change also without a role that reads entities. A restricted property the caller may not read is shown as "Restricted".
- Reading the audit log is recorded once per session, not per request.
- The IP address is shown in the details of an event, not in the list.
- The audit log is available in the client and in the web portal.
- The name of a modeled person, stored in plain text as a changed value today against ADR-033, is corrected in this change.

## What Changes

- New page "Audit log" (SCR-074) in the menu "Administration", which the menu bar offers in the client and in the web portal, only for holders of `audit:read`: the events latest first, page by page without a total, filters by period, actor, kind of event, severity and outcome
- Opening an event shows its details, the IP address and the changed properties with old and new value
- The operations `listAuditEvents` (now with a cursor) and `getAuditEventChanges` are implemented; a search of actors for the filter is new
- The first read of a session (of an access token for a service account) writes the event `audit.read`
- The planned operation `getPortalAuditEvents` is removed: the portal uses the same operations, because the permission is the same

## Capabilities

### New Capabilities

- `audit/audit-log-view`: list, filter and details of the audit events for holders of `audit:read`, in the client and in the portal

### Modified Capabilities

- `platform/audit-value-encryption`: no names of modeled persons in the audit trail

## Out of scope

- Export for a SIEM, check of the hash chain, retention settings (planned operations of their own)
- The log of the main window (US-172), which stays as it is
- Live update of the list, a full-text search, a filter by object or IP address, a total number of events

## Impact

- Contract: `listAuditEvents`, `getAuditEventChanges`, new `searchAuditActors`, `getPortalAuditEvents` removed; the allowlist entry of `getAuditEventChanges` in `scripts/check_openapi_conventions.py` removed
- Database: indexes on `audit.events`; a mark of the recorded read on `sessions` and `access_tokens` (initial schemas, no migration)
- Backend: a read store in `core/audit`, the use cases in `app/audit`, the controller in `api/audit`; `OeaPrincipal` carries the ID of the access token; `AuditValueCipher` decrypts a change for the reader
- Frontend: SCR-074 (one route for client and portal), menu entry, texts of all event types
- Documentation: US-182, REQ-228, UC-23, audit event catalog, SCREENS.md, data model with `business-objects/session.md` and `machine-credential.md`, sprint plan, manual en/de; ADR-032 and ADR-033 need no change (both allow removing the portal operation)
- Follow-up issue: the name of a modeled person is stored as a plain change of the system field `name` (design D3)
