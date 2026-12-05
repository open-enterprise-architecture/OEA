## ADDED Requirements

### Requirement: Documentation in the go-live

In the go-live transaction, every solution document SHALL be applied to its repository document, created for a new entity or a missing document: chapters changed, added, moved or deleted in the solution take effect; repository chapters the solution did not change, and those added after the copy, stay. The preview and the event SHALL count the changed documents.

Trace: REQ-206, US-158, owner decisions 2026-12-05

#### Scenario: Changed chapter

- **WHEN** "CRM Renewal" changed "Quality Goals" of "CRM" and the repository chapter is unchanged since the copy, and the solution goes live
- **THEN** the repository chapter has the content of the solution and a new version naming "CRM Renewal"

#### Scenario: Repository change kept

- **WHEN** the repository changed "Risks" after the copy and the solution did not change it
- **THEN** "Risks" keeps the repository content after the go-live

#### Scenario: New entity

- **WHEN** the delta `new` "Salesforce" with a solution document goes live
- **THEN** "Salesforce" has a repository document with the chapters of the solution

#### Scenario: Deleted chapter

- **WHEN** the solution deleted "Glossary", which is unchanged in the repository since the copy
- **THEN** "Glossary" is deleted in the repository

### Requirement: Documentation conflicts

A documentation conflict SHALL exist when a chapter changed in the solution was changed or deleted in the repository after the copy, a chapter the solution deleted was changed there, or an alias of the solution is taken in the merged document. A conflict SHALL block the go-live with 409 `merge-required` listing it, and nothing SHALL change.

Trace: REQ-206, owner decision 2026-12-05

#### Scenario: Both changed

- **WHEN** "CRM Renewal" changed "Quality Goals" and Anna saved it in the repository afterwards, and the solution goes live
- **THEN** the response is 409 `merge-required` naming the chapter, and nothing changes

#### Scenario: Changed in the solution, deleted in the repository

- **WHEN** the solution changed "Risks" and the repository deleted it after the copy
- **THEN** the preview lists a conflict of the kind `deleted-in-repository` for "Risks"

#### Scenario: Only the repository changed

- **WHEN** only the repository changed "Quality Goals" after the copy
- **THEN** the preview lists no conflict

### Requirement: Resolution of documentation conflicts

`solution:write` SHALL resolve a conflict of a chapter with a merged title, alias and content, naming the repository version merged against, or by keeping or dropping the chapter or the deletion for a deletion. A repository version that changed again SHALL give 409. A resolved chapter SHALL record that version, the conflict SHALL be gone, and the resolution SHALL be audited.

Trace: REQ-206, owner decision 2026-12-05

#### Scenario: Merged text

- **WHEN** Michael resolves the conflict of "Quality Goals" with a merged content against repository version 4
- **THEN** the solution chapter has the merged content and records version 4, and the preview lists no conflict

#### Scenario: Repository changed again

- **WHEN** Anna saves "Quality Goals" in the repository while Michael merges against version 4
- **THEN** the resolution is rejected with 409, and the conflict stays

#### Scenario: Chapter without a conflict

- **WHEN** a resolution names a chapter without a conflict
- **THEN** it is rejected with 422, and the chapter is unchanged

#### Scenario: Deletion in the solution kept

- **WHEN** the solution deleted "Glossary", the repository changed it to version 3 since, and Michael resolves with "Keep deletion" against version 3
- **THEN** the conflict is gone, and the go-live deletes "Glossary"

### Requirement: Merge window for documentation conflicts

SCR-070 SHALL show each conflicting chapter with a three-way merge of the copied, repository and solution text: merged changes taken, overlapping changes as conflict markers with "Accept solution", "Accept repository" and "Accept both", and free editing. "Mark as resolved" SHALL be enabled once no marker is left.

Trace: REQ-206, owner decision 2026-12-05

#### Scenario: Overlapping change

- **WHEN** the solution and the repository changed the same paragraph of "Quality Goals"
- **THEN** SCR-070 shows the paragraph between conflict markers, and "Mark as resolved" is disabled until Michael accepts a side or edits the markers away

#### Scenario: Separate changes

- **WHEN** the solution changed the first paragraph and the repository the last one
- **THEN** the merge shows both changes without a marker

#### Scenario: Opened from the go-live

- **WHEN** Michael chooses "Go live" on a solution with a documentation conflict
- **THEN** the conflicts are shown with "Resolve", which opens SCR-070
