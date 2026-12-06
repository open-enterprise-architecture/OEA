## ADDED Requirements

### Requirement: Documentation in a plateau go-live

A plateau go-live SHALL apply the solution documents of its solutions in their go-live order, each against the repository state the earlier ones left, as a single go-live applies them. Chapters copied from a source solution that never went live SHALL be taken over, unchanged ones included. The preview and the go-live SHALL count the changed documents per solution.

Trace: REQ-206, US-159, UC-11, owner decisions 2026-12-05

#### Scenario: Two solutions, different chapters

- **WHEN** "CRM Replacement" changed "Quality Goals" of "CRM" and "ERP Extension" changed "Risks", both of "Target 2027", and Kurt takes it live
- **THEN** the repository document of "CRM" has both changes, each version naming its solution

#### Scenario: Taken over from the predecessor

- **WHEN** "Analytics Platform" of "Target 2028" copied "CRM" from "CRM Replacement", which saved "Risks" afterwards, and both plateaus go live in turn without other changes
- **THEN** "Risks" has the content of "CRM Replacement"

#### Scenario: Source archived

- **WHEN** "Analytics Platform" copied "CRM" from "CRM Replacement" with its changed "Quality Goals" without changing it, "CRM Replacement" is archived, and "Target 2028" goes live after "Target 2027"
- **THEN** "Quality Goals" has the text of "CRM Replacement"

### Requirement: Documentation conflicts stop a plateau go-live

A chapter a solution changed or deleted SHALL be a documentation conflict when its state at its turn, the repository with the earlier solutions of the plateau applied, differs from its copied text or is gone. The preview SHALL list these conflicts per solution with their origin, and the go-live SHALL stop with 409 `merge-required`, listed per solution in SCR-066, changing nothing.

Trace: REQ-206, US-157 AC2, owner decisions 2026-12-05

#### Scenario: Same chapter in two solutions

- **WHEN** "CRM Replacement" and "ERP Extension" of "Target 2027" both changed "Quality Goals" of "CRM", "CRM Replacement" first
- **THEN** the go-live is answered with 409 `merge-required`, naming the chapter for "ERP Extension" with the origin "CRM Replacement", and nothing changes

#### Scenario: Changed by the source after the copy

- **WHEN** "Analytics Platform" changed "Risks" after copying it from "CRM Replacement", which changed it too afterwards, and "Target 2028" is taken live
- **THEN** the go-live is stopped with a conflict for "Risks" in "Analytics Platform" with the origin "Repository"

#### Scenario: Source archived, repository changed

- **WHEN** "CRM Replacement" is archived after "Analytics Platform" copied its changed "Quality Goals", and Anna saved "Quality Goals" in the repository after "CRM Replacement" copied it
- **THEN** the go-live of "Target 2028" is stopped with a conflict for "Quality Goals" in "Analytics Platform"

#### Scenario: Only the earlier solution changed

- **WHEN** only "CRM Replacement" changed "Quality Goals", and "ERP Extension" has a document of "CRM" without changing it
- **THEN** no conflict is listed

### Requirement: Resolution of plateau documentation conflicts

`solution:write` SHALL resolve a conflict of a plateau solution in SCR-070 against the state at its turn, which names its origin, with the resolutions of a single go-live. A state that changed since, by a save of the repository or of an earlier solution, SHALL give 409, and the conflict SHALL stay.

Trace: REQ-206, owner decisions 2026-12-05

#### Scenario: Solution against solution

- **WHEN** Michael opens the conflict of "Quality Goals" in "ERP Extension"
- **THEN** SCR-070 shows the merge of the copied text, the text of "CRM Replacement" and the text of "ERP Extension", headed "CRM Replacement" instead of "Repository"

#### Scenario: Resolved

- **WHEN** Michael resolves it with a merged text, and Kurt takes "Target 2027" live
- **THEN** the go-live runs, and "Quality Goals" has the merged text

#### Scenario: Earlier solution changed again

- **WHEN** "CRM Replacement" saves "Quality Goals" again while Michael merges
- **THEN** the resolution is rejected with 409, and the conflict stays
