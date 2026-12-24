import { readFileSync } from 'node:fs'
import { resolve } from 'node:path'
import { describe, expect, it } from 'vitest'
import de from '../../i18n/de.json'
import en from '../../i18n/en.json'

// every system field that the history of an entity can deliver has a label in both languages; the keys are read from the backend
// (`EntityHistory.SYSTEM_FIELDS`), so a new field without a label fails here and not as "history.fields.<key>" on the screen
const source = readFileSync(resolve(process.cwd(), '../backend/src/main/java/io/oea/app/history/EntityHistory.java'), 'utf8')
const KEYS = [...source.matchAll(/new SystemField\("([A-Za-z]+)"/g)].map((match) => match[1]!)

describe('the labels of the system fields in the history', () => {
  it('finds the system fields of the backend', () => {
    expect(KEYS).toEqual(expect.arrayContaining(['name', 'description', 'isLogical', 'metatypeId', 'sourceId', 'targetId', 'parentEntityId']))
  })

  it.each([
    ['en', en],
    ['de', de],
  ])('has a label for every field in %s', (_language, messages) => {
    const fields = (messages as { history: { fields: Record<string, string> } }).history.fields
    for (const key of KEYS) expect(fields[key]?.length ?? 0, key).toBeGreaterThan(0)
  })

  it('names the parent in both languages', () => {
    expect(en.history.fields).toHaveProperty('parentEntityId', 'Parent')
    expect(de.history.fields).toHaveProperty('parentEntityId', 'Übergeordnetes Element')
  })
})
