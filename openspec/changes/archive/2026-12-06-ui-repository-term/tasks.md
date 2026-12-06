# Tasks

## 1. Frontend

- [x] 1.1 The texts of D1 in `frontend/src/i18n/en.json` and `de.json`.

  Verification: the unit specs and stories that assert the old texts assert the new ones (`SolutionDiffPage.spec.ts`, the SCR-061 and SCR-062 stories, and every other spec or story that finds one of the old texts); a search of `frontend/src` finds none of the old English or German texts of D1.

## 2. Documentation

- [x] 2.1 The manual (D2): Solutions, Plateaus and Navigation tree in en and de; on Concepts in en and de the removed bullet and the quoted basis label. Run the VitePress build.

  Verification: a search of `manual/` finds none of the old English or German texts of D1 and no remaining mention of the current state as *catalog* in these pages.

- [x] 2.2 SCREENS.md: the SCR-063 entry says "changed in the repository after the capture".

## 3. Checks

- [x] 3.1 All local checks:
  - in the frontend: unit tests, `vue-tsc --build` as in CI without `components.d.ts` and `auto-imports.d.ts`, the story tests and `npm run build`;
  - the manual: the VitePress build and `check_manual.py`;
  - `openspec validate ui-repository-term --strict` and `openspec validate --specs --strict`;
  - the links and screens scripts;
  - markdownlint on every changed Markdown file.
