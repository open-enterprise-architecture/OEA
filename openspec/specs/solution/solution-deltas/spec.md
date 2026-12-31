# solution/solution-deltas Specification

## Purpose

Defines the entity deltas of a solution in project mode: the new entities an initiative introduces and the existing entities it retires. Covers how deltas are captured, read and removed, their checks, limits and audit, and how they appear on the page "Solution".

## Requirements

### Requirement: Capture a new entity

A principal with `solution:write` SHALL capture a delta `new` in a solution with an element metatype, a name, an optional description and property values. The delta SHALL NOT create an entity and SHALL NOT appear in the baseline.

Trace: US-040 AC1, REQ-040 AC2, owner decision 2026-11-12

#### Scenario: New entity

- **GIVEN** a solution in status `draft`
- **WHEN** a solution architect captures a delta `new` of the metatype Application with the name `Salesforce`
- **THEN** the response is 201 with the delta `new` named `Salesforce`
- **AND** the delta list of the solution shows it
- **AND** the baseline does not list `Salesforce`

#### Scenario: New entity with property values

- **GIVEN** the metatype Application has the mandatory property "Owner" (string) and the property "Users" (integer)
- **WHEN** a delta `new` with "Owner" `Sales` and "Users" `250` is captured
- **THEN** the delta holds both values

### Requirement: Checks of a new entity

A delta `new` SHALL be checked like the write of a new entity: name of 1–255 characters and not blank, description of at most 2000 characters, an existing element metatype, values matching the data type and constraints of their property, and a value for every mandatory property. A failed check SHALL answer 422 `validation-failed` naming the invalid fields and SHALL store nothing.

Trace: US-040 AC4, REQ-040

#### Scenario: Unknown metatype

- **WHEN** a delta `new` with a metatype ID that does not exist is captured
- **THEN** the response is 422 naming `metatypeId`
- **AND** no delta is stored

#### Scenario: Connection metatype

- **WHEN** a delta `new` with the connection metatype "Data flow" is captured
- **THEN** the response is 422 naming `metatypeId`

#### Scenario: Invalid property value

- **WHEN** a delta `new` with the value `many` for the integer property "Users" is captured
- **THEN** the response is 422 naming the value of that property
- **AND** no delta is stored

#### Scenario: Mandatory property missing

- **WHEN** a delta `new` of the metatype Application without a value for "Owner" is captured
- **THEN** the response is 422 naming `properties`

#### Scenario: Length of the name

- **WHEN** a delta `new` with a name of 255 characters is captured
- **THEN** the response is 201
- **WHEN** a delta `new` with a name of 256 characters or a blank name is captured
- **THEN** the response is 422 naming `name`

#### Scenario: Length of the description

- **WHEN** a delta `new` with a description of 2000 characters is captured
- **THEN** the response is 201
- **WHEN** a delta `new` with a description of 2001 characters is captured
- **THEN** the response is 422 naming `description`

### Requirement: Visibility of the values of a new entity

A value of a `role-restricted` property in a delta `new` SHALL need a write role of the property; without one, the request SHALL answer 403 and store nothing. A value of a `connection-scoped` property SHALL answer 403, because the entity of a delta `new` does not exist yet. When the deltas are read, a value the reader may not read SHALL be returned as redacted, without its value.

Trace: US-040 AC1, REQ-040, REQ-124, REQ-160, owner decision 2026-11-12

#### Scenario: Restricted property with a write role

- **GIVEN** the property "Cost" is `role-restricted` and writable by the role `finance`
- **WHEN** a solution architect with the role `finance` captures a delta `new` with a value of "Cost"
- **THEN** the response is 201

#### Scenario: Restricted property without a write role

- **GIVEN** the property "Cost" is `role-restricted` and writable by the role `finance`
- **WHEN** a solution architect without that role captures a delta `new` with a value of "Cost"
- **THEN** the response is 403
- **AND** no delta is stored

#### Scenario: Connection-scoped property

- **GIVEN** the property "Salary band" is `connection-scoped`
- **WHEN** a delta `new` with a value of "Salary band" is captured
- **THEN** the response is 403

#### Scenario: Restricted value redacted on read

- **GIVEN** a delta `new` holds a value of the `role-restricted` property "Cost"
- **WHEN** a principal without a read role of "Cost" reads the deltas
- **THEN** "Cost" is marked as redacted and carries no value
- **AND** a principal with a read role of "Cost" reads the value

### Requirement: Retire an entity of the baseline

A principal with `solution:write` SHALL capture a delta `retiring` for an entity of the baseline, given by its ID. An ID that is not an active entity of an element metatype SHALL answer 422 "Entity not found in the current landscape", naming `entityId`, and SHALL store nothing.

Trace: US-042 AC1, AC2, REQ-040 AC1

#### Scenario: Retire an entity

- **GIVEN** `CRM-Legacy` is in the baseline
- **WHEN** a solution architect captures a delta `retiring` for `CRM-Legacy`
- **THEN** the response is 201
- **AND** the delta list shows `CRM-Legacy` as `retiring`

#### Scenario: Entity not in the baseline

- **WHEN** a delta `retiring` is captured for an entity ID that does not exist, for a deleted entity, or for a data flow
- **THEN** the response is 422 "Entity not found in the current landscape" naming `entityId`
- **AND** no delta is stored

### Requirement: One delta per entity

A solution SHALL hold at most one delta per entity. A second delta `retiring` or `modified` of an entity, and a second `new` with the same metatype and name (case-insensitive), SHALL answer 422 "A delta already exists for this entity in this solution" with code `DELTA_EXISTS` and the existing delta's ID, storing nothing. Other solutions SHALL NOT be affected.

Trace: US-040 AC3, US-041 AC5, US-042 AC3, REQ-040 AC5, US-168 AC6

#### Scenario: Second new entity with the same name

- **GIVEN** the solution holds the delta `new` Application `Salesforce`
- **WHEN** a delta `new` Application `salesforce` is captured in the same solution
- **THEN** the response is 422 "A delta already exists for this entity in this solution"

#### Scenario: Same name, other metatype

- **GIVEN** the solution holds the delta `new` Application `Salesforce`
- **WHEN** a delta `new` Component `Salesforce` is captured
- **THEN** the response is 201

#### Scenario: Entity retired twice

- **GIVEN** the solution holds a delta `retiring` for `CRM-Legacy`
- **WHEN** another delta `retiring` for `CRM-Legacy` is captured in the same solution
- **THEN** the response is 422 "A delta already exists for this entity in this solution"

#### Scenario: Retired entity modified

- **GIVEN** the solution holds a delta `retiring` for `ERP-Core`
- **WHEN** a delta `modified` for `ERP-Core` is captured in the same solution
- **THEN** the response is 422 "A delta already exists for this entity in this solution"

#### Scenario: Existing delta named

- **GIVEN** the solution holds a delta `modified` for `ERP-Core`
- **WHEN** another delta `modified` for `ERP-Core` is captured in the same solution
- **THEN** the response is 422 with the code `DELTA_EXISTS` and the ID of the existing delta

#### Scenario: Other solution

- **GIVEN** the solution "CRM Replacement" holds a delta `retiring` for `CRM-Legacy`
- **WHEN** a delta `retiring` for `CRM-Legacy` is captured in the solution "Sales Portal"
- **THEN** the response is 201

### Requirement: Completed solution

A solution in status `implemented` or `archived` SHALL NOT accept a delta to be captured, edited or removed. The request SHALL answer 409 "This solution is completed and can no longer be changed" and change nothing. Every other status SHALL accept it.

Trace: US-040 AC2, US-041 AC4, US-042 AC4, REQ-040 AC4, solution:BR-03, owner decision 2026-11-12

#### Scenario: Implemented solution

- **GIVEN** a solution in status `implemented`
- **WHEN** a delta is captured, edited or removed in it
- **THEN** the response is 409 "This solution is completed and can no longer be changed"
- **AND** its deltas are unchanged

#### Scenario: Archived solution

- **GIVEN** a solution in status `archived`
- **WHEN** a delta is captured in it
- **THEN** the response is 409

#### Scenario: Solution in progress

- **GIVEN** a solution in status `in-progress`
- **WHEN** a delta is captured in it
- **THEN** the response is 201

### Requirement: Read the deltas

A principal with `entity:read` SHALL read the deltas of a solution, `new`, then `modified`, then `retiring`, each group by name (case-insensitive), then by delta ID. Each delta SHALL carry its ID, type, name, metatype and time of capture; a delta `modified` or `retiring` additionally the entity ID; a delta `new` additionally its description and property values; a delta `modified` its changes. An unknown solution SHALL answer 404.

Trace: US-040 AC1, US-041 AC1, US-042 AC1, REQ-040

#### Scenario: Delta list

- **GIVEN** a solution holds the deltas `new` `Salesforce` and `retiring` `CRM-Legacy`
- **WHEN** a principal with `entity:read` reads the deltas
- **THEN** `Salesforce` is listed before `CRM-Legacy`, each with its type, name and metatype
- **AND** `CRM-Legacy` carries its entity ID

#### Scenario: No deltas

- **WHEN** the deltas of a new solution are read
- **THEN** the list is empty

#### Scenario: Unknown solution

- **WHEN** the deltas of an unknown solution ID are read, or a delta is captured in it
- **THEN** the response is 404

### Requirement: Remove a delta

A principal with `solution:write` SHALL remove a delta of a solution together with its property values. A delta ID that does not belong to the solution SHALL answer 404.

Trace: REQ-040, owner decision 2026-11-12

#### Scenario: Remove a delta

- **GIVEN** a solution holds the delta `retiring` `CRM-Legacy`
- **WHEN** a solution architect removes it
- **THEN** the response is 204
- **AND** the delta list no longer shows `CRM-Legacy`
- **AND** a delta `retiring` for `CRM-Legacy` can be captured again

#### Scenario: Delta of another solution

- **WHEN** a delta of the solution "Sales Portal" is removed through the solution "CRM Replacement"
- **THEN** the response is 404
- **AND** the delta stays

### Requirement: Permissions for deltas

Capturing and removing a delta SHALL need `solution:write`, in any solution and not only as its owner. Reading the deltas SHALL need `entity:read`. A missing permission SHALL answer 403 and change nothing.

Trace: REQ-040, ADR-032, owner decision 2026-11-12

#### Scenario: Other solution architect

- **GIVEN** a solution owned by Michael
- **WHEN** another person with `solution:write` captures a delta in it
- **THEN** the response is 201

#### Scenario: Without solution:write

- **WHEN** a principal with `entity:read` but without `solution:write` captures or removes a delta
- **THEN** the response is 403

#### Scenario: Without entity:read

- **WHEN** a principal without `entity:read` reads the deltas
- **THEN** the response is 403

### Requirement: Audit of deltas

Capturing a delta SHALL write the audit event `solution.delta-added`, and removing one SHALL write `solution.delta-removed`. Each event SHALL name the solution, the delta, its type, and the entity ID or the metatype and name, and SHALL record the values of the delta as changes with old and new value. A rejected request SHALL NOT be audited.

Trace: REQ-040, ADR-033, owner decision 2026-12-23, US-168

#### Scenario: Delta captured

- **WHEN** a delta `new` `Salesforce` is captured
- **THEN** the audit log holds `solution.delta-added` with the solution, the delta, the type `new`, the metatype and the name `Salesforce`

#### Scenario: Delta removed

- **WHEN** a delta `retiring` `CRM-Legacy` is removed
- **THEN** the audit log holds `solution.delta-removed` with the solution, the delta, the type `retiring` and the entity ID

#### Scenario: Rejected capture

- **WHEN** a capture is rejected with 422
- **THEN** no `solution.delta-added` is written

### Requirement: Area "Changes" on the page "Solution"

The page "Solution" SHALL show an area "Changes" with the delta list; each row SHALL show the type, the name and the metatype. Without `solution:write`, or for a completed solution, the area SHALL show the list without write actions.

Trace: US-040 AC1, US-042 AC1, REQ-040, SCR-061

#### Scenario: Read only

- **WHEN** a principal without `solution:write` opens the page of a solution with deltas
- **THEN** the area "Changes" lists them without "New entity", "Remove" and "Retire"

### Requirement: Write actions on the page "Solution"

For a principal with `solution:write`, while the solution is not completed, the page SHALL offer the button "New entity" with a dialog for metatype, name, description and the properties of the chosen metatype, and the action "Remove" per delta after a confirmation. A rejected capture SHALL show the message of the response at the field it names.

Trace: US-040 AC1, REQ-040, SCR-061

#### Scenario: Capture a new entity in the dialog

- **WHEN** a solution architect opens "New entity", chooses Application, enters `Salesforce` and a value for each mandatory property, and saves
- **THEN** the dialog closes and the area "Changes" lists `Salesforce` as new

#### Scenario: Remove after confirmation

- **WHEN** a solution architect chooses "Remove" for a delta and confirms
- **THEN** the delta is no longer listed

#### Scenario: Rejected in the dialog

- **WHEN** the capture answers 422 naming `name`
- **THEN** the dialog stays open and shows the message at the name

### Requirement: Action "Retire" in the baseline

For a principal with `solution:write`, while the solution is not completed, each row of the baseline SHALL offer the action "Retire". A row that already has a delta SHALL show the marker "Retiring" instead.

Trace: US-042 AC1, SCR-061

#### Scenario: Retire from the baseline

- **WHEN** a solution architect chooses "Retire" in the baseline row `CRM-Legacy`
- **THEN** the area "Changes" lists `CRM-Legacy` as retiring
- **AND** the baseline row shows "Retiring" instead of the action

### Requirement: Capture a modification

A principal with `solution:write` SHALL capture a delta `modified` for an entity of the baseline, with a new name, a new description and property values, each optional. An empty property value SHALL mean that the value is removed. The delta SHALL NOT change the entity in the catalog. An ID that is not an entity of the baseline SHALL answer 422 "Entity not found in the current landscape" naming `entityId`.

Trace: US-041 AC1, AC3, REQ-040 AC3, AC6, owner decision 2026-11-12

#### Scenario: Modify a property

- **GIVEN** `ERP-Core` is in the baseline with the property "Release" `v4`
- **WHEN** a solution architect captures a delta `modified` for `ERP-Core` with "Release" `v5`
- **THEN** the response is 201 with the change "Release" from `v4` to `v5`
- **AND** the delta list shows `ERP-Core` as `modified`
- **AND** the catalog still holds "Release" `v4`

#### Scenario: Rename and describe

- **WHEN** a delta `modified` for `ERP-Core` with the name `ERP-Core 2` and a new description is captured
- **THEN** the delta holds the changes of the name and the description with their before values

#### Scenario: Remove a value

- **GIVEN** `ERP-Core` has the optional property "Users" `250`
- **WHEN** a delta `modified` with an empty value for "Users" is captured
- **THEN** the delta holds the change "Users" from `250` to no value

#### Scenario: Entity not in the baseline

- **WHEN** a delta `modified` is captured for an entity ID that does not exist, for a deleted entity or for a data flow
- **THEN** the response is 422 "Entity not found in the current landscape" naming `entityId`
- **AND** no delta is stored

### Requirement: Before values recorded by the server

Each change of a delta `modified` SHALL record the value of its field in the catalog at the moment of capture as its before value. A request SHALL NOT set a before value. A field whose new value equals its current value SHALL NOT be a change; a delta without any change SHALL answer 422 naming `properties` and store nothing.

Trace: US-041 AC2, owner decision 2026-11-12

#### Scenario: Before value from the catalog

- **GIVEN** `ERP-Core` has "Release" `v4`
- **WHEN** a delta `modified` with "Release" `v5` is captured
- **THEN** its before value is `v4`

#### Scenario: Before value stays when the catalog changes

- **GIVEN** a delta `modified` recorded "Release" from `v4` to `v5`
- **WHEN** the catalog value of "Release" changes to `v4.1`
- **THEN** the delta still shows the before value `v4`

#### Scenario: Nothing changes

- **WHEN** a delta `modified` for `ERP-Core` with "Release" `v4`, its current value, and nothing else is captured
- **THEN** the response is 422 naming `properties`

### Requirement: Checks of a modification

A delta `modified` SHALL be checked like an update of its entity: the name has 1–255 characters and is not blank, the description at most 2000 characters, each value matches the data type and constraints of its property, and a mandatory property keeps a value. A failed check SHALL answer 422 naming the invalid fields and store nothing.

Trace: US-041, REQ-040, owner decision 2026-11-12

#### Scenario: Invalid value

- **WHEN** a delta `modified` with the value `many` for the integer property "Users" is captured
- **THEN** the response is 422 naming the value of that property

#### Scenario: Mandatory value removed

- **GIVEN** "Owner" is mandatory for applications
- **WHEN** a delta `modified` with an empty value for "Owner" is captured
- **THEN** the response is 422 naming `properties`

#### Scenario: Length of the new name

- **WHEN** a delta `modified` with a name of 255 characters is captured
- **THEN** the response is 201
- **WHEN** a delta `modified` with a name of 256 characters or a blank name is captured
- **THEN** the response is 422 naming `name`

#### Scenario: Length of the new description

- **WHEN** a delta `modified` with a description of 2000 characters is captured
- **THEN** the response is 201
- **WHEN** a delta `modified` with a description of 2001 characters is captured
- **THEN** the response is 422 naming `description`

### Requirement: Visibility of a modification

A new value of a `role-restricted` property SHALL need a write role of the property, and a new value of a `connection-scoped` property SHALL need the entity in the writer's scope; otherwise the request SHALL answer 403 and store nothing. When the deltas are read, the before and after values of a property the reader may not read SHALL be redacted.

Trace: US-041, REQ-124, REQ-127, REQ-160

#### Scenario: Restricted property without a write role

- **GIVEN** the property "Cost" is `role-restricted` and writable by the role `finance`
- **WHEN** a solution architect without that role captures a delta `modified` with a value of "Cost"
- **THEN** the response is 403

#### Scenario: Connection-scoped property outside the scope

- **GIVEN** the property "Salary Band" is `connection-scoped` and `ERP-Core` is outside the writer's scope
- **WHEN** a delta `modified` for `ERP-Core` with a value of "Salary Band" is captured
- **THEN** the response is 403

#### Scenario: Restricted values redacted on read

- **GIVEN** a delta `modified` changes the `role-restricted` property "Cost"
- **WHEN** a principal without a read role of "Cost" reads the deltas
- **THEN** the change of "Cost" is redacted, without its before and after values

### Requirement: Edit a modification

A principal with `solution:write` SHALL replace the changes of a delta `modified` with the checks of a capture: a recorded field keeps its before value, an added one gets its current one, and a change the editor may not read or not write stays when not sent, a readable one also when sent unchanged. A delta `retiring` SHALL answer 422 naming `deltaType`, another solution's delta 404.

Trace: US-041, REQ-040, US-168 AC4, US-177, owner decision 2026-11-12

#### Scenario: Edit the after value

- **GIVEN** a delta `modified` records "Release" from `v4` to `v5`, and the catalog now holds `v4.1`
- **WHEN** the delta is edited to "Release" `v6` and "Users" `300`
- **THEN** the delta holds "Release" from `v4` to `v6` and "Users" from its current value to `300`

#### Scenario: Change the editor may not read

- **GIVEN** a delta `modified` changes "Release" and the `role-restricted` property "Cost"
- **WHEN** a solution architect without a read role of "Cost" edits "Release"
- **THEN** the change of "Cost" stays as recorded

#### Scenario: Change the editor may read but not write

- **GIVEN** a delta `modified` holds a change of "Cost" by Franz, and Kurt may read but not write "Cost"
- **WHEN** Kurt edits "Release" and sends "Cost" unchanged, or does not send it
- **THEN** the response is 200 and the change of "Cost" stays as recorded

#### Scenario: Other value without write access

- **WHEN** Kurt sends another value of "Cost" than the recorded one
- **THEN** the response is 403 and the delta stays unchanged

#### Scenario: Guess of a value the editor may not read

- **GIVEN** the delta `modified` holds `120` for "Cost", which Michael may neither read nor write
- **WHEN** he sends "Cost" `120`, and then `121`
- **THEN** both answer 403, and nothing is stored

#### Scenario: Edit a retiring delta

- **WHEN** a delta `retiring` is edited
- **THEN** the response is 422 naming `deltaType`

#### Scenario: Edit without solution:write

- **WHEN** a principal without `solution:write` edits a delta
- **THEN** the response is 403

#### Scenario: Error after an unchanged value

- **GIVEN** a delta `modified` changes "Cost", which Kurt may read but not write
- **WHEN** Kurt sends "Cost" unchanged first and then `many` for the integer property "Users"
- **THEN** the response is 422 naming `properties[1]`

### Requirement: Audit of modifications

Capturing a delta `modified` SHALL write `solution.delta-added`, editing one SHALL write `solution.delta-updated`. Both SHALL name the actor, solution, delta and entity and SHALL record exactly the attributes this save changed, each with the value in the solution before and after it. Values of restricted properties SHALL be stored encrypted. A rejected request SHALL NOT be audited.

Trace: REQ-040, REQ-160 AC4, REQ-203 AC5, ADR-033, owner decision 2026-12-23, US-168 AC10, design D9

#### Scenario: Modification audited

- **GIVEN** the catalog holds "Release" `v4`
- **WHEN** Franz captures a delta `modified` with "Release" `v5` and Kurt edits it to `v6`
- **THEN** the audit log holds `solution.delta-added` by Franz with "Release" from `v4` to `v5` and `solution.delta-updated` by Kurt with "Release" from `v5` to `v6`

#### Scenario: Attribute of another person not repeated

- **GIVEN** Franz changed the description in the delta
- **WHEN** Anna saves another name and sends the description unchanged
- **THEN** Anna's event records the name and not the description

#### Scenario: Attribute taken out

- **GIVEN** the delta changes "Release" from `v4` to `v5`
- **WHEN** Kurt saves the delta without "Release"
- **THEN** his event records "Release" from `v5` to `v4`

#### Scenario: Restricted property

- **WHEN** a writer of the `role-restricted` property "Cost" changes it in a delta
- **THEN** the audit change holds both values only encrypted

### Requirement: Actions "Modify" and "Edit" on the page "Solution"

For a principal with `solution:write`, while the solution is not completed, each row of the baseline without a delta SHALL offer "Modify", and each delta `modified` in the delta list SHALL offer "Edit". Both SHALL open the dialog "Modify entity", which shows per field the current value and an input for the new value, and sends only changed fields. A row of the baseline with a delta `modified` SHALL show the marker "Modified".

Trace: US-041 AC1, AC2, SCR-061

#### Scenario: Modify from the baseline

- **WHEN** a solution architect chooses "Modify" in the baseline row `ERP-Core`, enters "Release" `v5` and saves
- **THEN** the delta list shows `ERP-Core` as modified with one change
- **AND** the baseline row shows "Modified"

#### Scenario: Current values in the dialog

- **WHEN** the dialog "Modify entity" opens for `ERP-Core`
- **THEN** it shows "Release" `v4` as the current value, which cannot be edited

#### Scenario: Edit from the delta list

- **WHEN** a solution architect chooses "Edit" for the delta `modified` of `ERP-Core`, changes "Release" to `v6` and saves
- **THEN** the delta shows "Release" from `v4` to `v6`

### Requirement: Any number of deltas

A solution SHALL hold any number of deltas. Capturing a delta SHALL NOT be rejected because of the number of deltas the solution already holds.

Trace: REQ-040, owner decision 2026-11-13

#### Scenario: No limit of deltas

- **GIVEN** a solution holds 1000 deltas
- **WHEN** a further delta is captured
- **THEN** the response is 201

### Requirement: Paging of the deltas

The deltas SHALL be paged with `page` and `pageSize` from 1 to 200, default 50. The response SHALL carry the number of deltas per type over all pages and, while a following page exists, an opaque `nextCursor`; a query with `cursor` and `page` SHALL return the deltas after the cursor's page. A changed cursor, one of another solution or one without `page` SHALL answer 400 naming `cursor`.

Trace: owner decision 2026-11-13, REQ-071

#### Scenario: Pages by cursor

- **GIVEN** a solution with 60 deltas of all three types
- **WHEN** every page of size 20 is loaded with the cursor of the previous one
- **THEN** the pages hold every delta exactly once, in the order of the delta list, and the last page has no `nextCursor`
- **AND** each page carries the counts per type over all 60

#### Scenario: Limits of the page size

- **WHEN** the deltas are loaded with page size 1 or 200
- **THEN** the response is 200
- **WHEN** they are loaded with page size 0 or 201
- **THEN** the response is 400

#### Scenario: Cursor of another solution

- **WHEN** a cursor of another solution is sent, or a changed cursor
- **THEN** the response is 400 naming `cursor`

### Requirement: Load more deltas on the page "Solution"

The area "Changes" SHALL show the first page of the deltas and the total. While a following page exists, it SHALL offer "Load more", which appends the next page. After a delta is captured, edited or removed, the area SHALL load its first page again.

Trace: REQ-040, owner decision 2026-11-13, SCR-061

#### Scenario: Load more

- **GIVEN** a solution with 60 deltas
- **WHEN** a reader opens the page "Solution"
- **THEN** the area "Changes" shows 50 deltas, the total 60 and "Load more"
- **WHEN** the reader chooses "Load more"
- **THEN** it shows all 60 deltas and no longer offers "Load more"

#### Scenario: One page only

- **GIVEN** a solution with 50 deltas
- **WHEN** a reader opens the page "Solution"
- **THEN** the area "Changes" shows all 50 deltas without "Load more"

### Requirement: Values of a new entity before it exists

A value of a delta `new` has no entity yet. In the deltas, the capture response and the diff of a solution, a `connection-scoped` value SHALL be readable only through an override role, otherwise redacted; a `role-restricted` value SHALL be readable through a read or override role. This SHALL also hold for a default stored for a property the writer may not write.

Trace: REQ-160, security audit 2026-11 AA-02, issue #256

#### Scenario: Property became connection-scoped after the capture

- **GIVEN** a delta `new` with a value of "Salary band", which became `connection-scoped` after the capture
- **WHEN** a person with an account link reads the deltas of the solution
- **THEN** "Salary band" is marked as redacted and carries no value

#### Scenario: Override role reads the value

- **GIVEN** the same delta `new`
- **WHEN** a holder of an override role reads the deltas of the solution
- **THEN** the value of "Salary band" is returned

#### Scenario: Diff of the solution

- **GIVEN** the same delta `new`
- **WHEN** a person with an account link reads the diff of the solution
- **THEN** "Salary band" is redacted

#### Scenario: Stored default of a write-protected property

- **GIVEN** a delta `new` captured by a writer without the write role of the `role-restricted` property "Cost", whose default was stored
- **WHEN** a reader without a read role of "Cost" reads the deltas
- **THEN** "Cost" is redacted, and a reader with a read role sees the default

### Requirement: Deltas of a blocked entity

Capturing a delta `modified` or `retiring` of an entity with an open issue SHALL be rejected with 409 of type `entity-blocked` naming the entity, its open issues and their solution. Deltas captured before the issue arose SHALL stay editable and removable.

Trace: US-153 AC1, owner decision 2026-11-17

#### Scenario: Modify a blocked entity

- **WHEN** Michael captures a delta `modified` of "Salesforce", which has an open issue
- **THEN** the answer is 409 `entity-blocked`, and no delta is stored

#### Scenario: Retire a blocked entity

- **WHEN** Michael captures a delta `retiring` of "Salesforce"
- **THEN** the answer is 409 `entity-blocked`

#### Scenario: Entity without open issues

- **WHEN** the issue of "Salesforce" is resolved, and Michael captures the delta `modified`
- **THEN** the delta is stored

### Requirement: Snapshots in the checks of deltas

The checks of a delta SHALL treat the snapshots of its solution as part of the metamodel: a property or enumeration value that a snapshot names SHALL be accepted in a delta of that solution. In a delta of any other solution it SHALL be handled as any property the metatype does not have: an unmapped property is ignored, and a deleted enumeration value is rejected.

Trace: US-154 AC3

#### Scenario: Snapshot property in the own solution

- **WHEN** "CRM Replacement" kept "Cost Center", and Michael sets it in a delta of "CRM Replacement"
- **THEN** the delta is stored

#### Scenario: Snapshot property in another solution

- **WHEN** Michael sets "Cost Center" in a delta of "ERP Extension", which has no snapshot
- **THEN** the delta is stored without the value

### Requirement: Before values from the basis

For a solution that targets a plateau, a delta `modified` SHALL record its before values from the baseline of the solution, so from the basis of its plateau. A delta `modified` or `retiring` SHALL only be captured for an entity in that baseline; an entity retired by a predecessor solution SHALL still be capturable.

Trace: US-155 AC2, REQ-040, owner decision 2026-11-17

#### Scenario: Before value from the predecessor

- **GIVEN** "CRM Replacement" of "Target 2027" changes the description of "ERP-Core" to "Core ERP", and "Analytics Platform" targets "Target 2028" with the basis `predecessor`
- **WHEN** Michael captures a modification of "ERP-Core" in "Analytics Platform"
- **THEN** the before value of the description is "Core ERP"

#### Scenario: Before value from the catalog

- **GIVEN** "Website Relaunch" has no plateau
- **WHEN** Michael captures a modification of "ERP-Core" in it
- **THEN** the before value of the description is the one in the catalog

### Requirement: No delta for a proposed entity

A proposed entry of the baseline has no entity yet. A delta that names it SHALL be impossible; a delta naming an entity ID that is not in the baseline SHALL answer as before.

Trace: US-155 AC2

#### Scenario: Proposed entity

- **GIVEN** "Salesforce" is proposed by a solution of "Target 2027"
- **WHEN** Michael views it in the baseline of a solution of "Target 2028"
- **THEN** it has no entity ID, and no action captures a delta for it

### Requirement: Concurrent editing of a delta

When another person saves the delta a person edits, the dialog "Modify entity" SHALL take over the attributes the person has not changed and keep the person's input. For an attribute both changed differently it SHALL show a notice with the person who changed this attribute and the other value; saving SHALL store the own value, the last save wins. A redacted change SHALL be neither shown nor sent.

Trace: US-168 AC4, AC5, REQ-198 AC3, owner decision 2026-12-23, D6, D7

#### Scenario: Different attributes

- **GIVEN** Kurt changed the name in the dialog without saving
- **WHEN** Franz saves another description and Kurt then saves
- **THEN** the delta holds Kurt's name and Franz's description, and Kurt saw no conflict message

#### Scenario: Same attribute

- **GIVEN** Kurt changed the description in the dialog without saving
- **WHEN** Franz saves another description
- **THEN** Kurt's input stays and a notice names Franz and his description
- **AND** saving stores Kurt's description

#### Scenario: Two other persons save shortly after each other

- **GIVEN** Kurt changed the description in the dialog without saving
- **WHEN** Franz saves another description, Anna saves another name directly afterwards, and Kurt's dialog reads the delta only then
- **THEN** the notice at the description names Franz, not Anna

#### Scenario: Take over

- **WHEN** Kurt chooses "Take over" at the notice
- **THEN** the field shows Franz's value and the notice goes

#### Scenario: Unseen conflict on saving

- **GIVEN** Franz saved the same attribute and Kurt's dialog has not learned of it yet
- **WHEN** Kurt saves
- **THEN** nothing is stored, the notice appears, and the next save stores Kurt's value

#### Scenario: Retries

- **GIVEN** Kurt's save is rejected with 412 without a conflicting attribute
- **WHEN** the third attempt in a row is accepted
- **THEN** the delta holds Kurt's changes; when the third attempt is rejected too, the dialog shows "Changed by someone else meanwhile"

#### Scenario: Hidden change of another person

- **GIVEN** Franz changed "Cost" in the delta, and Kurt may not read "Cost"
- **WHEN** Kurt saves another description
- **THEN** the change of "Cost" stays as Franz recorded it

### Requirement: Concurrent first capture

When two persons capture a modification of the same entity in the same solution, the dialog of the second SHALL merge its input into the delta of the first by the rules of concurrent editing and save it as an edit instead of showing the refusal.

Trace: US-168 AC6, design D6

#### Scenario: Second capture

- **GIVEN** Kurt and Franz opened "Modify entity" for "SAP ERP" before a delta existed
- **WHEN** Franz saves a description and Kurt saves a name
- **THEN** the solution holds one delta of "SAP ERP" with both changes

#### Scenario: Delta removed meanwhile

- **WHEN** Franz removes the delta that Kurt edits
- **THEN** Kurt's input stays, the dialog says that the delta was removed, and saving captures it again

### Requirement: Editor of a changed attribute

Every change of a delta `modified` SHALL name the person who last changed its after value. An edit SHALL name the editor for the attributes it adds or gives another value, and SHALL keep the person of all others, also when their value is sent again. For a change the reader may not read, the person SHALL NOT be given.

Trace: US-168 AC5, owner decision 2026-12-23, design D7

#### Scenario: Value sent again

- **GIVEN** Franz changed the description of "SAP ERP" in the delta
- **WHEN** Kurt saves another name and sends the description unchanged
- **THEN** the change of the name names Kurt and that of the description still Franz

#### Scenario: Last save wins

- **WHEN** Kurt saves another description after Franz
- **THEN** the delta holds Kurt's description and names Kurt for it

#### Scenario: Redacted change

- **WHEN** a reader who may not read "Cost" reads a delta in which Franz changed "Cost"
- **THEN** the redacted change names no person

### Requirement: Read one delta

A principal with `entity:read` SHALL read one delta of a solution with its version, redacted as in the list. An unknown solution, an unknown delta and a delta of another solution SHALL answer 404. Every delta SHALL name its last editor: the person who edited it last, or who captured it if nobody edited it since.

Trace: US-168 AC5, AC6, REQ-040, design D6, D7

#### Scenario: Delta read

- **GIVEN** Franz captured the delta of "SAP ERP" and Kurt edited it
- **WHEN** a reader reads the delta
- **THEN** it carries its changes, its version and Kurt as the last editor

#### Scenario: Never edited

- **WHEN** a delta Franz captured is read before any edit
- **THEN** it names Franz as the last editor

#### Scenario: Delta of another solution

- **WHEN** a delta is read through the ID of another solution
- **THEN** the response is 404

### Requirement: Edit a proposed entity

A principal with `solution:write` SHALL replace name, description and values of a delta `new` with the checks of a capture, without defaults and without creating an entity. A value the editor may not read or not write SHALL stay when it is not sent, a readable one also when sent unchanged; anything else sent for it SHALL answer 403. The metatype SHALL stay. A request without a difference SHALL change nothing.

Trace: US-177 AC1, AC2, AC5, REQ-217, REQ-162, design D1

#### Scenario: Correct the name

- **GIVEN** "CRM Clowd" is proposed in "CRM Migration"
- **WHEN** Michael changes its name to "CRM Cloud"
- **THEN** the solution holds "CRM Cloud", and the repository has no such entity

#### Scenario: Mandatory value cleared

- **GIVEN** "Owner" is mandatory
- **WHEN** Michael clears it and saves
- **THEN** the response is 422 naming "Owner", and nothing is stored

#### Scenario: Length of name and description

- **WHEN** the name has 255 characters and the description 2000
- **THEN** the change is accepted; a name of 256 characters, a blank name or a description of 2001 characters answers 422 naming the field

#### Scenario: Default value cleared

- **GIVEN** the optional property "Status" has the default `planned`
- **WHEN** Michael clears it and saves
- **THEN** the proposed entity has no value of "Status"

#### Scenario: Value the editor may not read

- **GIVEN** the proposed entity has a value of "Cost", which Michael may not read
- **WHEN** Michael changes the description
- **THEN** the value of "Cost" stays

#### Scenario: Value the editor may not write

- **GIVEN** Michael may read but not write "Cost"
- **WHEN** he sends another value of "Cost"
- **THEN** the response is 403 and nothing is stored

#### Scenario: Guess of a value the editor may not read

- **GIVEN** the proposed entity holds `120` for "Cost", which Michael may neither read nor write
- **WHEN** he sends "Cost" `120`, and then `121`
- **THEN** both answer 403, and nothing is stored

#### Scenario: Name of another proposed entity

- **GIVEN** the solution proposes "CRM Cloud" and "CRM Clowd" of the same metatype
- **WHEN** Michael changes "CRM Clowd" to "crm cloud"
- **THEN** the response is 422 naming `name` with the code `DELTA_EXISTS`; changing only the case of its own name is accepted

#### Scenario: Nothing changed

- **WHEN** Michael saves without a difference
- **THEN** the response is 200, version and last editor stay, and no audit event is written

#### Scenario: Edit without solution:write

- **WHEN** Franz, who holds only `entity:read`, edits the proposed entity
- **THEN** the response is 403, and the client offers him no action for it

### Requirement: No delta write at the moment of the go-live

A capture, edit or removal of a delta SHALL take effect either before the go-live of its solution, which then goes live with it, or not at all. After the go-live or in an archived solution an edit SHALL answer 409, or 412 when it sends the version read before the go-live.

Trace: US-177 AC4, REQ-217 AC3, REQ-040 AC4, design D5

#### Scenario: Completed solution

- **GIVEN** the solution went live or is archived
- **WHEN** Michael saves a change of an entity it proposed, with its current version
- **THEN** the response is 409 `solution-completed`, and nothing is stored

#### Scenario: Write during the go-live of a plateau

- **GIVEN** a plateau goes live with two solutions
- **WHEN** Michael saves a change in the second one at the same moment
- **THEN** neither ends with a server error: the go-live takes his change, or his save is refused

#### Scenario: Edit and go-live at the same moment

- **WHEN** Michael saves another name while Anna puts the solution into production
- **THEN** either the entity has the new name, or Michael's save is refused and the delta keeps the old name

#### Scenario: Capture and go-live at the same moment

- **WHEN** Michael captures "Salesforce" while Anna puts the solution into production
- **THEN** either "Salesforce" goes live with the solution, or the capture answers 409 and the solution holds no delta "Salesforce"

#### Scenario: Removal and go-live at the same moment

- **WHEN** Michael removes the proposed entity "CRM Cloud" while Anna puts the solution into production
- **THEN** either the removal is refused and "CRM Cloud" goes live, or no entity "CRM Cloud" is created

### Requirement: Proposer and editors of a delta

Every delta SHALL name the person who captured it, also after edits by others. A delta `new` SHALL name per field the person who last set it: the capturing person, or the editor who gave it another value. A field sent unchanged SHALL keep its person. A property the reader may not read SHALL have no editor.

Trace: US-177 AC3, AC6, REQ-217 AC2, owner decision 2026-12-23, design D2, D3

#### Scenario: Changed by another person

- **GIVEN** Kurt proposed "CRM Clowd" with a description
- **WHEN** Michael changes the name and sends the description unchanged
- **THEN** the delta names Kurt as the capturing person, Michael as the last editor and at the name, and Kurt at the description

#### Scenario: Hidden value

- **WHEN** a reader who may not read "Cost" reads the delta
- **THEN** no editor of "Cost" is given

### Requirement: Audit of an edited proposal

Editing a delta `new` SHALL write `solution.delta-updated` with actor, solution, delta and exactly the changed fields, each with old and new value; values of restricted properties SHALL be stored encrypted. A rejected request SHALL NOT be audited.

Trace: US-177 AC1, REQ-217, REQ-160 AC4, design D4

#### Scenario: Name and value changed

- **WHEN** Michael changes the name from "CRM Clowd" to "CRM Cloud", adds "Users" `300` and removes "Status" `planned`
- **THEN** the audit log holds these three changes with their old and new values by Michael, and no other field

### Requirement: Action "Edit" for a proposed entity

For a principal with `solution:write`, while the solution is not completed, each delta `new` in the list "Changes" SHALL offer "Edit". It SHALL open a dialog with the current name, description and values and the metatype, which cannot be changed. A restricted value SHALL show without an input. A rejection SHALL keep the dialog open with the message at the field it names.

Trace: US-177 AC1, AC2, AC5, SCR-061, design D6

#### Scenario: Edit from the list

- **WHEN** Michael chooses "Edit" for "CRM Clowd", changes the name and saves
- **THEN** the dialog closes and the list shows "CRM Cloud"

#### Scenario: Completed solution

- **GIVEN** the solution is completed
- **WHEN** Michael opens it
- **THEN** no "Edit" is offered

### Requirement: Concurrent editing of a proposed entity

When another person saves the proposed entity a person edits, the dialog SHALL follow the rules of "Concurrent editing of a delta": untouched fields follow the server, own input stays, and a field both changed shows a notice with the person and the other value; the last save wins.

Trace: US-177 AC6, US-168 AC4, AC5, design D6

#### Scenario: Different fields

- **GIVEN** Kurt and Michael edit "CRM Cloud"
- **WHEN** Kurt saves the description and then Michael the name
- **THEN** the delta holds both changes

#### Scenario: Same field

- **GIVEN** Michael changed the description without saving
- **WHEN** Kurt saves another description
- **THEN** Michael's input stays, a notice names Kurt and his description, and saving stores Michael's

#### Scenario: Removed meanwhile

- **WHEN** Kurt removes the proposed entity that Michael edits
- **THEN** Michael's input stays, the dialog says that it was removed, and saving captures it again with its metatype
