import { describe, expect, it } from 'vitest'
import { MENU_ENTRIES, MENU_GROUPS, visibleGroups } from './menu'

// The 16 links of the former header with the rules of its page, written down independently of `menu.ts` (design D3 of
// us-170-main-window): [test ID, path, permissions of which at least one shows the link].
const TODAY: [string, string, string[]][] = [
  ['header-portal', '/portal', ['portal:read']],
  ['header-catalogs', '/catalogs', ['entity:read']],
  ['header-dashboards', '/dashboards', ['entity:read']],
  ['header-diagrams', '/diagrams', ['entity:read']],
  ['header-lineage', '/lineage', ['entity:read']],
  ['header-continuum', '/continuum', ['entity:read']],
  ['header-deleted', '/entities/deleted', ['entity:restore']],
  ['header-solutions', '/solutions', ['entity:read']],
  ['header-plateaus', '/plateaus', ['plateau:write', 'plateau:go-live', 'solution:write']],
  ['header-metamodel', '/metamodel', ['entity:read', 'metamodel:write']],
  ['header-visibility', '/admin/property-visibility', ['visibility:configure']],
  ['header-override', '/admin/override-roles', ['visibility:configure']],
  ['header-roles', '/admin/roles', ['role:assign']],
  ['header-approvals', '/admin/approval-requests', ['role:assign']],
  ['header-persons', '/admin/persons', ['person:manage']],
  ['header-service-accounts', '/admin/service-accounts', ['service-account:manage']],
  ['header-audit-log', '/admin/audit-log', ['audit:read']],
  ['header-settings', '/admin/settings', ['settings:manage']],
]
const PERMISSIONS = [...new Set(TODAY.flatMap(([, , permissions]) => permissions))]

const shownIds = (permissions: string[]) => visibleGroups(new Set(permissions)).flatMap((group) => group.entries.map((entry) => entry.testId)).sort()
const expectedIds = (permissions: string[]) => TODAY.filter(([, , rule]) => rule.some((permission) => permissions.includes(permission))).map(([id]) => id).sort()

describe('menu entries', () => {
  it('are the 18 links of today with their paths', () => {
    expect(MENU_ENTRIES).toHaveLength(18)
    expect(MENU_ENTRIES.map((entry) => [entry.testId, entry.to]).sort()).toEqual(TODAY.map(([id, path]) => [id, path]).sort())
  })

  it.each(PERMISSIONS.map((permission) => [permission]))('shows for %s alone exactly the links of its rule', (permission) => {
    expect(shownIds([permission])).toEqual(expectedIds([permission]))
  })

  it('shows nothing without a permission and everything with all of them', () => {
    expect(shownIds([])).toEqual([])
    expect(visibleGroups(new Set())).toEqual([])
    expect(shownIds(PERMISSIONS)).toEqual(TODAY.map(([id]) => id).sort())
  })

  it('shows for an unrelated permission nothing', () => {
    expect(shownIds(['viewpoint:manage', 'entity:write'])).toEqual([])
  })

  it('shows an entry for each permission of its rule alone', () => {
    for (const [id, , rule] of TODAY) {
      for (const permission of rule) expect(shownIds([permission])).toContain(id)
    }
  })

  it('groups the entries as the design says and leaves no empty menu', () => {
    const all = visibleGroups(new Set(PERMISSIONS))
    expect(all.map((group) => group.id)).toEqual(MENU_GROUPS)
    expect(Object.fromEntries(all.map((group) => [group.id, group.entries.map((entry) => entry.id)]))).toEqual({
      repository: ['catalogs', 'dashboards', 'diagrams', 'deleted', 'portal'],
      solutions: ['solutions', 'plateaus'],
      analysis: ['lineage', 'continuum'],
      metamodel: ['metamodel', 'visibility', 'override'],
      administration: ['roles', 'approvals', 'persons', 'service-accounts', 'audit-log', 'settings'],
    })
    // a reader sees no "Administration" and no "Deleted entities"
    const reader = visibleGroups(new Set(['entity:read']))
    expect(reader.map((group) => group.id)).not.toContain('administration')
    expect(reader.flatMap((group) => group.entries.map((entry) => entry.id))).not.toContain('deleted')
  })
})
