# continuum/continuum-model Specification

## Purpose

The continuum model setting of an instance: which metatypes, connections and properties stand for ABB, SBB, refinement, implementation, continuum level, industry and governance status, edited on SCR-030 and filled from a package such as `oea-starter-continuum`.

## Requirements

### Requirement: Continuum model setting

The instance SHALL keep which metatypes play ABB, SBB, refines, implements, instance-of and conforms-to, which properties play continuum level, industry and SBB governance status, and which values mean industry and prohibited; each part MAY be unset. `metamodel:write` SHALL set them with `If-Match`, not in `import-only`; entity readers SHALL read them. Changes SHALL be audited.

Trace: US-107, US-108, REQ-107, REQ-108, owner decisions 2026-12-07 and 2026-12-10

#### Scenario: Change a part

- **WHEN** a metamodel administrator sets the own element type "Product" as SBB
- **THEN** the setting names "Product", and `metamodel.continuum-model-updated` is audited with the part

#### Scenario: Wrong kind

- **WHEN** a connection metatype is set as ABB, an element metatype as refines, a string property as continuum level, or an enum property as industry
- **THEN** each request is rejected with 422 naming the part, and nothing changes

#### Scenario: Value of another property

- **GIVEN** the continuum level is "Continuum Level"
- **WHEN** the value "prohibited" of "SBB Governance Status" is set as industry level, and then the value "industry" of "Continuum Level"
- **THEN** the first request is rejected with 422 naming `industryLevel`, and the second is accepted

#### Scenario: Value without its property

- **WHEN** the setting is saved with a prohibited value while the SBB governance status is unset
- **THEN** the request is rejected with 422 naming `prohibitedStatus`, and nothing changes

#### Scenario: Same metatype for ABB and SBB

- **WHEN** a metamodel administrator sets "Building Block" as ABB and as SBB
- **THEN** the request is rejected with 422 naming `sbb`

#### Scenario: Without metamodel:write

- **WHEN** a holder of `entity:read` only changes the setting
- **THEN** the request is rejected with 403, nothing is audited, and the holder can still read the setting

#### Scenario: Stale version and locked instance

- **WHEN** a save carries a replaced version, no `If-Match`, or the instance is `import-only`
- **THEN** it is rejected with 412, 428 or 403 `metamodel-locked`, and nothing changes

#### Scenario: Deleted metatype, property or value

- **WHEN** the metatype set as refines, the property set as continuum level, or the value set as prohibited is deleted
- **THEN** the refines part, the continuum level and industry level parts, or the prohibited part is unset

#### Scenario: Unchanged write

- **WHEN** a metamodel administrator saves the setting without a change
- **THEN** the version stays, and nothing is audited

### Requirement: Continuum model in a package

A package MAY name its own metatypes, properties and enum values per part in the section `continuumModel`; a part outside the package or of the wrong kind SHALL be rejected with 422 naming the part. The import SHALL fill only unset parts, list them in the result and audit them; a value part SHALL be filled only when its property part names the property of the value.

Trace: US-107, US-108, owner decisions 2026-12-07 and 2026-12-10

#### Scenario: The continuum package fills the setting

- **GIVEN** no part is set
- **WHEN** `oea-starter-continuum` 1.0.0 is imported
- **THEN** every part names the type, property or value of the package, the import result lists the eleven parts, and each filling is audited with the cause `package-import`

#### Scenario: A set part is kept

- **GIVEN** the instance set the own enum property "Level" as continuum level
- **WHEN** `oea-starter-continuum` 1.0.0 is imported
- **THEN** the continuum level stays "Level", the industry level stays unset and is not listed, and the other parts name the package elements

#### Scenario: Element outside the package

- **WHEN** a package names a metatype of another package as ABB in `continuumModel`
- **THEN** the import is rejected with 422 naming `/continuumModel/abb`, and nothing is stored
