import { describe, expect, it } from 'vitest'
import { scopeOf, scopeQuery } from './viewScope'

// "Only this view" follows the active page (US-172, design D6 of us-172-message-log)
const ID = '5d000000-0000-4000-8000-000000000002'

describe('the scope of a page', () => {
  it.each([
    [`/diagrams/${ID}`, { kind: 'diagram', id: ID }],
    [`/catalogs/${ID}`, { kind: 'catalog', id: ID }],
    [`/solutions/${ID}`, { kind: 'solution', id: ID }],
    [`/solutions/${ID}/`, { kind: 'solution', id: ID }],
    [`/solutions/${ID}/diff`, { kind: 'solution', id: ID }],
    [`/solutions/${ID}/documentation-conflicts`, { kind: 'solution', id: ID }],
    [`/solutions/${ID}/deltas/${ID}/history`, { kind: 'solution', id: ID }],
    ['/entities/42/history', { kind: 'entity', id: 42 }],
    [`/entities/42/documentation/${ID}`, { kind: 'entity', id: 42 }],
  ])('%s has the scope %j', (path, scope) => {
    expect(scopeOf(path)).toEqual(scope)
  })

  it.each([['/'], ['/catalogs'], ['/diagrams'], ['/solutions'], ['/dashboards/' + ID], ['/entities/deleted'], ['/metamodel/properties'], ['/diagrams/not-an-id'], ['/portal/entities/4']])(
    '%s has none, so "Only this view" is disabled',
    (path) => {
      expect(scopeOf(path)).toBeUndefined()
    },
  )

  it('turns a scope into the one query parameter of the contract', () => {
    expect(scopeQuery(undefined)).toEqual({})
    expect(scopeQuery({ kind: 'diagram', id: ID })).toEqual({ diagramId: ID })
    expect(scopeQuery({ kind: 'solution', id: ID })).toEqual({ solutionId: ID })
    expect(scopeQuery({ kind: 'catalog', id: ID })).toEqual({ catalogId: ID })
    expect(scopeQuery({ kind: 'entity', id: 7 })).toEqual({ entityId: 7 })
  })
})
