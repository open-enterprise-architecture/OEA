## ADDED Requirements

### Requirement: Rate limit of conformance exports

Every export of the conformance analysis by a principal SHALL additionally count against a limit of 10 exports per minute, configurable by the operator and at least 1. An export above the limit SHALL be answered like a request above the per-principal limit, with `auth.throttled` naming the limit `analysis-export`, and SHALL produce no file and no export event.

Trace: REQ-186, REQ-175, US-120 AC3, change us-120-technology-diversity design D5

#### Scenario: Eleventh export within a minute

- **WHEN** Kurt requests 10 exports within one minute, and then an 11th
- **THEN** the 10th is answered with 200, and the 11th with 429, the problem type `urn:oea:problem:too-many-requests` and `Retry-After`, without a `continuum.analysis-exported` event

#### Scenario: Other requests unaffected

- **WHEN** Kurt is above the export limit and lists the drift
- **THEN** the drift is answered with 200
