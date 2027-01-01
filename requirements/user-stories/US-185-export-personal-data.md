# US-185: Export the Personal Data of a Person

**ID**: US-185
**Story Points**: 5
**Status**: backlog
**Sprint**: S34

## Story

As Max – Operator, I want to export everything OEA stores about a person, so that I can answer a request for access under the GDPR or the Swiss FADP completely and in time.

## Reference

**Use Case**: [UC-23: Manage Roles and Role Assignments](../use-cases/UC-23-manage-roles-and-role-assignments.md) (A10)
**Persona**: [SH-06: Max – Operator](../../business-analysis/stakeholders/SH-06-max-operator-sme.md)
**Requirements**: [REQ-189: Data subject rights and minimization for persons](../req/REQ-189-data-subject-rights-persons.md) (AC1)

## Acceptance Criteria

**AC1** (Export):

- Given: a person with sessions, role assignments and audit events as actor
- When: Max exports their data on the page of the person
- Then: he receives one JSON file with the profile, the identities and credentials (type and times only), the role assignments, the sessions, the audit events as actor and the references in the content of the architecture

**AC2** (No secrets):

- Then: the file contains no password hash, no secret of a second factor, no key and no token

**AC3** (Nothing about others):

- Then: the file names other persons only by role or pseudonym, for example who granted a role

**AC4** (Ended access):

- Given: the person is deactivated or offboarded
- When: Max exports their data
- Then: the file is complete

**AC5** (Audit):

- Then: an export is audited with actor and person, without the exported content

**AC6** (Without permission):

- When: a principal without `person:manage` or without `audit:read` exports the data of another person
- Then: it is rejected with 403

**AC7** (Own data):

- When: Erika exports her own data in her profile
- Then: she receives the same file without a further permission

**AC8** (Modeled person without a login):

- Given: a person exists only in the content of the architecture
- When: Max exports their data
- Then: the file contains the entity and the references to it

## Technical Notes

- API endpoints: missing in the contract, added first
- Every table that refers to a person is named in the design, with the decision whether it belongs to the export
- Anonymizing a person (REQ-189 AC2) is not part of this story and has no story yet

## Owner Decisions

- 2027-01-01: the export needs `person:manage` and `audit:read`
- 2027-01-01: a person exports the own data in the profile without the operator
- 2027-01-01: modeled persons without a login are covered

## Definition of Done

- [ ] AC1–AC8 fulfilled
- [ ] Tests written (unit, integration, component)
- [ ] Manual updated in English and German
- [ ] Entered in the traceability matrix

## Dependencies

- Waiting for: US-148, US-182 (both done)

## Notes

- 2027-01-01: created for S34 (owner decision)
