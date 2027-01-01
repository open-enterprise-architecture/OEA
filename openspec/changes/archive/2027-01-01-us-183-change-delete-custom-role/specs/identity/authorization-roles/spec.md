# identity/authorization-roles Specification Delta

## ADDED Requirements

### Requirement: Change a custom role

A principal with `role:assign` SHALL change name, description, permissions and `assignableToServiceAccounts` of a custom role with `If-Match`. The change SHALL apply to all holders within 60 s without ending sessions and SHALL be audited as `role.changed` with old and new values. A request that changes nothing SHALL write nothing.

Trace: US-183 AC1, REQ-240 AC1, UC-23 A9, design D1, D2, D5

#### Scenario: Permission removed

- **GIVEN** Erika holds `migration-support` with `entity:read` and `entity:write`
- **WHEN** Max removes `entity:write`
- **THEN** the answer is 200 with a higher version, Erika gets 403 on a write within 60 s, and `role.changed` names the old and the new permissions

#### Scenario: Nothing changed

- **WHEN** Max saves the role with the values it has
- **THEN** the answer is 200, the version stays and no event is written

#### Scenario: Stale version

- **WHEN** Max saves with a version that someone else has changed meanwhile
- **THEN** the answer is 412 and nothing changes

#### Scenario: Limits

- **WHEN** the name has 100 characters, the description 1000 or the list 50 permissions
- **THEN** the definition passes the length checks
- **WHEN** the name has 0 or 101 characters, the description 1001 or the list 51 permissions
- **THEN** the answer is 400 and nothing changes

### Requirement: Rejected changes of a role

A change SHALL be rejected, storing nothing, with 422 for an unknown permission, a combination of SoD-2, an administrative permission in a role assignable to service accounts (SoD-4) or exempt from the second factor, and for removing the mark for service accounts while one holds the role; with 404 for an unknown or deleted role.

Trace: US-183 AC6, REQ-240 AC3, AC4, ADR-032 SoD-2, SoD-4, design D1

#### Scenario: Separation of duties

- **GIVEN** a custom role with `metamodel:write`
- **WHEN** Max adds `visibility:configure`
- **THEN** the answer is 422 naming `permissions` and nothing changes

#### Scenario: Role of a service account

- **GIVEN** a service account holds the role
- **WHEN** Max adds `person:manage`, with or without removing the mark for service accounts
- **THEN** the answer is 422 naming `assignableToServiceAccounts` and nothing changes

#### Scenario: Role exempt from the second factor

- **GIVEN** the second factor policy exempts the role
- **WHEN** Max adds an administrative permission
- **THEN** the answer is 422 naming `permissions`

### Requirement: Built-in and own roles are protected

A change or deletion SHALL be rejected, changing nothing, with 409 for a built-in role (SoD-5), and with 403 for a role the caller holds (SoD-1) or without `role:assign`, each 403 audited as `authz.denied`.

Trace: US-183 AC4, AC5, AC8, US-143 AC3, REQ-240 AC2, AC7, ADR-032 SoD-1, SoD-5

#### Scenario: Built-in role

- **WHEN** Max changes or deletes `viewer`
- **THEN** the answer is 409 and the role is unchanged

#### Scenario: Own role

- **GIVEN** Max holds the custom role through a group or an assignment, also one that begins tomorrow
- **WHEN** he changes or deletes it
- **THEN** the answer is 403 with the reason `self-administration`, and nothing changes

#### Scenario: Without role:assign

- **WHEN** Kurt, a metamodel administrator, changes or deletes a role
- **THEN** the answer is 403 and nothing changes

### Requirement: Delete a custom role

A principal with `role:assign` SHALL delete a custom role nothing uses, with `If-Match`. The role SHALL then be missing in every list and choice and SHALL NOT be assignable, its ID SHALL stay taken, ended assignments SHALL keep its name, and `role.deleted` SHALL be audited.

Trace: US-183 AC2, REQ-240 AC5, UC-23 A9, design D3

#### Scenario: Unused role

- **GIVEN** the only assignment of `migration-support` is revoked
- **WHEN** Max deletes the role
- **THEN** the answer is 204, the list and the single read no longer have it, the history of the person still names it, and `role.deleted` is audited

#### Scenario: Deleted role is assigned

- **WHEN** Max assigns the deleted role, maps a group to it or creates a role with its ID
- **THEN** the answer is 422, 422 and 409

### Requirement: A role in use is not deleted

The deletion SHALL be rejected with 409 `role-in-use` while an assignment that has not ended or is pending, a group mapping, a property that is not retired, the override list or the exemption from the second factor names the role. The answer SHALL say how many persons, service accounts, mappings and properties use it and whether the two lists do.

Trace: US-183 AC3, REQ-240 AC6, ADR-032 §5, design D3

#### Scenario: Each use

- **GIVEN** exactly one of these uses exists
- **WHEN** Max deletes the role
- **THEN** the answer is 409, `usage` names this use only, and nothing changes

#### Scenario: End of an assignment

- **GIVEN** an assignment of the role ends at a time
- **WHEN** Max deletes the role before this time
- **THEN** the answer is 409
- **WHEN** he deletes it at this time
- **THEN** the role is deleted

#### Scenario: Assigned at the same time

- **WHEN** one administrator assigns the role while another deletes it
- **THEN** exactly one of the two succeeds

### Requirement: Administrative permissions added to a role wait for approval

While four-eyes approval is on, administrative permissions added to a custom role SHALL wait in one request (202), and all other values SHALL change at once. Until the decision the holders SHALL keep what they had, also without a second factor, and the role SHALL be neither changed nor deleted, assigned nor mapped (409 `role-approval-pending`).

Trace: US-183 AC7, REQ-240 AC8, REQ-194, design D2

#### Scenario: Added permission waits

- **GIVEN** the approval is on and Erika holds `data-steward` with `entity:read` in a session without a second factor
- **WHEN** Max adds `visibility:configure` and `portal:read`
- **THEN** the answer is 202, Erika has `entity:read` and `portal:read` but not `visibility:configure`, and a further change answers 409

#### Scenario: Approved

- **WHEN** a second administrator approves
- **THEN** holders with a second factor have `visibility:configure`, and the version of the role is higher

#### Scenario: Withdrawn

- **WHEN** Max withdraws the request
- **THEN** the role has the permission neither granted nor pending and can be changed again

#### Scenario: Administrative permission removed

- **GIVEN** the approval is on
- **WHEN** Max removes an administrative permission
- **THEN** the change applies at once with 200

## MODIFIED Requirements

### Requirement: Page "Authorization roles"

A principal with `role:assign` SHALL see a page with all roles, their permissions and the markers built-in, privileged and override role. It SHALL create, change and, after a confirmation, delete custom roles in dialogs that show the reason of a rejection, for a role in use what uses it. Built-in roles SHALL have neither action. Others SHALL NOT see the page or its link.

Trace: US-151 AC6, US-183 AC1, AC2, AC3, AC5, UC-23 A5, A9

#### Scenario: List and create

- **GIVEN** Max holds `role:assign`
- **WHEN** he opens "Authorization roles" and creates `iso` in the dialog
- **THEN** the list shows the built-in roles and `iso` with no permissions

#### Scenario: Rejected definition

- **WHEN** Max creates a role combining `metamodel:write` and `visibility:configure`
- **THEN** the dialog stays open and shows the rejection

#### Scenario: Without role:assign

- **WHEN** Kurt, a metamodel administrator, opens the application
- **THEN** the header shows no link to the page

#### Scenario: Edit

- **WHEN** Max chooses "Edit" on `migration-support`, changes the name and saves
- **THEN** the list shows the new name; the rows of built-in roles have neither "Edit" nor "Delete"

#### Scenario: Role in use

- **WHEN** Max confirms the deletion of a role that two persons and a group mapping use
- **THEN** the dialog stays open and names both uses

#### Scenario: Changed meanwhile

- **WHEN** someone else has changed the role since the page read it
- **THEN** the dialog says so and offers to reload
