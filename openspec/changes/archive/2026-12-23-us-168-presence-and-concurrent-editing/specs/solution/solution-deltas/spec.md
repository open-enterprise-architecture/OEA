# Spec Delta

## ADDED Requirements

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

## MODIFIED Requirements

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

### Requirement: Edit a modification

A principal with `solution:write` SHALL replace the changes of a delta `modified` with the checks of a capture. A recorded field SHALL keep its before value; a field added SHALL record its current value. A recorded change of a property the editor may not read or not write SHALL stay when it is not sent or sent unchanged. Another delta type SHALL answer 422 naming `deltaType`; a delta of another solution 404.

Trace: US-041, REQ-040, owner decision 2026-11-12, US-168 AC4, design D6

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

#### Scenario: Edit a retiring delta

- **WHEN** a delta `retiring` is edited
- **THEN** the response is 422 naming `deltaType`

#### Scenario: Edit without solution:write

- **WHEN** a principal without `solution:write` edits a delta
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
