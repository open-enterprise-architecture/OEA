# solution/solution-deltas – Delta

## ADDED Requirements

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

## MODIFIED Requirements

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
