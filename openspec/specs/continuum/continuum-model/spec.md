# continuum/continuum-model Specification

## Purpose

The continuum model setting of an instance: which metatypes, connections and properties stand for ABB, SBB, pattern, reference architecture, their connections, continuum level, industry, problem and governance status, edited on SCR-030 and filled from a package such as `oea-starter-continuum`.

## Requirements

### Requirement: Continuum model setting

The instance SHALL keep which metatype, property or value plays each of the twenty-six parts: the building block, TRM category and connection metatypes, the properties of level, industry, problem, SBB and architecture status, evaluation criteria and last review, and the values industry, prohibited, deprecated and approved; parts MAY be unset. `metamodel:write` SHALL set them with `If-Match`, audited.

Trace: US-107 to US-110, US-115 to US-117, US-119

#### Scenario: Change a part

- **WHEN** a metamodel administrator sets the own element type "Product" as SBB
- **THEN** the setting names "Product", and `metamodel.continuum-model-updated` is audited with the part

#### Scenario: Wrong kind

- **WHEN** a connection metatype is set as ABB, an element metatype as refines, a string property as continuum level, or an enum property as industry
- **THEN** each request is rejected with 422 naming the part, and nothing changes

#### Scenario: Wrong kind of a new part

- **WHEN** a connection metatype is set as pattern, an element metatype as composed-of, an enum property as problem, or a string property as architecture governance status
- **THEN** each request is rejected with 422 naming the part, and nothing changes

#### Scenario: Value of another property

- **GIVEN** the continuum level is "Continuum Level"
- **WHEN** the value "prohibited" of "SBB Governance Status" is set as industry level, and then the value "industry" of "Continuum Level"
- **THEN** the first request is rejected with 422 naming `industryLevel`, and the second is accepted

#### Scenario: Approved value of another property

- **GIVEN** the architecture governance status is "ABB Governance Status"
- **WHEN** the value "approved" of "SBB Governance Status" is set as approved value, and then the value "approved" of "ABB Governance Status"
- **THEN** the first request is rejected with 422 naming `approvedStatus`, and the second is accepted

#### Scenario: Value without its property

- **WHEN** the setting is saved with a prohibited or deprecated value while the SBB governance status is unset, or with an approved value while the architecture governance status is unset
- **THEN** each request is rejected with 422 naming `prohibitedStatus`, `deprecatedStatus` or `approvedStatus`, and nothing changes

#### Scenario: Deprecated value

- **GIVEN** the SBB governance status is "SBB Governance Status"
- **WHEN** a metamodel administrator sets its value "deprecated" as deprecated value, and then the value "deprecated" of "ABB Governance Status"
- **THEN** the first request is accepted and audited naming `deprecatedStatus`, and the second is rejected with 422 naming `deprecatedStatus`

#### Scenario: Deprecated equal to prohibited

- **WHEN** the value "prohibited" of "SBB Governance Status" is set as prohibited and as deprecated value
- **THEN** the request is rejected with 422 naming `deprecatedStatus`, and nothing changes

#### Scenario: Same metatype for ABB and SBB

- **WHEN** a metamodel administrator sets "Building Block" as ABB and as SBB
- **THEN** the request is rejected with 422 naming `sbb`

#### Scenario: Same metatype for two building block kinds

- **WHEN** a metamodel administrator sets "Architecture Building Block" as ABB and as pattern, and then "Architecture Pattern" as pattern and as reference architecture
- **THEN** the requests are rejected with 422 naming `pattern` and `referenceArchitecture`

#### Scenario: Without metamodel:write

- **WHEN** a holder of `entity:read` only changes the setting
- **THEN** the request is rejected with 403, nothing is audited, and the holder can still read the setting

#### Scenario: Stale version and locked instance

- **WHEN** a save carries a replaced version, no `If-Match`, or the instance is `import-only`
- **THEN** it is rejected with 412, 428 or 403 `metamodel-locked`, and nothing changes

#### Scenario: Deleted metatype, property or value

- **WHEN** the metatype set as refines, the property set as continuum level, the value set as prohibited, the value set as deprecated, the metatype set as pattern, or the property set as architecture governance status is deleted
- **THEN** the refines part, the continuum level and industry level parts, the prohibited part, the deprecated part, the pattern part, or the architecture governance status and approved parts are unset

#### Scenario: Unchanged write

- **WHEN** a metamodel administrator saves the setting without a change
- **THEN** the version stays, and nothing is audited

#### Scenario: Wrong kind of a TRM part

- **WHEN** a connection metatype is set as TRM category, an element metatype as classified-in, an enum property as evaluation criteria, or a text property as last reviewed
- **THEN** each request is rejected with 422 naming `trmCategory`, `classifiedIn`, `evaluationCriteria` or `lastReviewed`, and nothing changes

#### Scenario: TRM category equal to a building block part

- **WHEN** the ABB metatype is set as TRM category
- **THEN** the request is rejected with 422 naming `trmCategory`, and nothing changes

#### Scenario: Assignment parts not distinct

- **WHEN** "Preferred Standard" is set as preferred standard and as accepted alternative
- **THEN** the request is rejected with 422 naming `acceptedAlternative`, and nothing changes

#### Scenario: TRM part deleted

- **GIVEN** "Last Reviewed" is the last reviewed part
- **WHEN** a metamodel administrator deletes the property definition "Last Reviewed"
- **THEN** the part is unset without an audit event, and the other parts are unchanged

### Requirement: Continuum model in a package

A package MAY name its own metatypes, properties and enum values per part in the section `continuumModel`; a part outside the package or of the wrong kind SHALL be rejected with 422 naming the part. The import SHALL fill only unset parts, list them in the result and audit them; a value part SHALL be filled only when its property part names the property of the value.

Trace: US-107 to US-110, US-115 to US-117, US-119

#### Scenario: The continuum package fills the setting

- **GIVEN** no part is set
- **WHEN** `oea-starter-continuum` 1.3.0 is imported
- **THEN** every part names the type, property or value of the package, the import result lists the twenty-six parts, and the filling is audited with the cause `package-import`

#### Scenario: Update from 1.0.0 fills the new parts

- **GIVEN** `oea-starter-continuum` 1.0.0 is imported and filled the eleven parts of 1.0.0
- **WHEN** Kurt updates to 1.3.0
- **THEN** the eleven parts are unchanged, the import result lists `pattern`, `referenceArchitecture`, `composedOf`, `relatedTo`, `problem`, `architectureGovernanceStatus`, `approvedStatus`, `deprecatedStatus` and the seven TRM parts, and they name the elements of the package

#### Scenario: Update from 1.1.0 fills the deprecated value

- **GIVEN** `oea-starter-continuum` 1.1.0 is imported and filled its eighteen parts
- **WHEN** Kurt updates to 1.3.0
- **THEN** the eighteen parts are unchanged, and the import result lists `deprecatedStatus`, naming the value "deprecated" of "SBB Governance Status", and the seven TRM parts

#### Scenario: A set part is kept

- **GIVEN** the instance set the own enum property "Level" as continuum level
- **WHEN** `oea-starter-continuum` 1.3.0 is imported
- **THEN** the continuum level stays "Level", the industry level stays unset and is not listed, and the other parts name the package elements

#### Scenario: Element outside the package

- **WHEN** a package names a metatype of another package as ABB or as pattern in `continuumModel`
- **THEN** the import is rejected with 422 naming `/continuumModel/abb` or `/continuumModel/pattern`, and nothing is stored

#### Scenario: Update from 1.2.0 fills the TRM parts

- **GIVEN** `oea-starter-continuum` 1.2.0 is imported and filled its nineteen parts
- **WHEN** Kurt updates to 1.3.0
- **THEN** the nineteen parts are unchanged, and the import result lists only `trmCategory`, `classifiedIn`, `preferredStandard`, `acceptedAlternative`, `deprecatedOption`, `evaluationCriteria` and `lastReviewed`, naming the elements of the package
