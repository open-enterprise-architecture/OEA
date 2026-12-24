# Spec Delta

## MODIFIED Requirements

### Requirement: Leaving

A person who closes the object, loses the connection, the session or the permission SHALL disappear for the others within 5 seconds. A person whose object is out of view, in a hidden browser tab or in a tab of the work area in the background, SHALL leave after 60 seconds and be present again when it comes into view.

Trace: US-168 AC7, REQ-197 AC3, REQ-203 AC4, design D2, US-173 AC3, design D7 of us-173-work-area-tabs

#### Scenario: Permission withdrawn

- **GIVEN** Franz and Kurt have the same entity open
- **WHEN** Franz loses the read permission
- **THEN** his connection ends and Kurt no longer sees him within 5 seconds

#### Scenario: Tab in the background

- **GIVEN** Kurt and Franz have the same catalog open
- **WHEN** Kurt works in another tab of the work area for 60 seconds, and then returns to the catalog
- **THEN** Franz no longer sees Kurt after the 60 seconds, and sees him again after the return
