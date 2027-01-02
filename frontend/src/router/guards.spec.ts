import { describe, expect, it } from 'vitest'
import type { Me } from '../shared/api/session'
import { passwordChangeTarget, portalTarget } from './guards'

const ME: Me = {
  principal: { principalType: 'person', displayName: 'Anna' },
  mfaSatisfied: false,
  spellChecking: { enabled: true, styleHints: true, language: null },
  roles: [],
  permissions: [],
}

// Design D8 of us-011-local-password: a temporary password leads only to the password change
describe('passwordChangeTarget', () => {
  it('sends a session with a required password change to the change page', () => {
    const me = { ...ME, requiredAction: 'change-password' as const }
    expect(passwordChangeTarget('/catalogs', me)).toBe('/me/password')
    expect(passwordChangeTarget('/me', me)).toBe('/me/password')
    expect(passwordChangeTarget('/me/password', me)).toBe(true)
    expect(passwordChangeTarget('/login', me)).toBe(true)
  })

  it('lets every other session through', () => {
    expect(passwordChangeTarget('/catalogs', ME)).toBe(true)
    expect(passwordChangeTarget('/catalogs', { ...ME, requiredAction: null })).toBe(true)
    expect(passwordChangeTarget('/catalogs', undefined)).toBe(true)
  })

  it('keeps a session that must enroll a second factor on the enrollment (US-031)', () => {
    const me = { ...ME, requiredAction: 'enroll-second-factor' as const }
    expect(passwordChangeTarget('/catalogs', me)).toBe('/me/second-factor')
    expect(passwordChangeTarget('/me', me)).toBe('/me/second-factor')
    expect(passwordChangeTarget('/me/second-factor', me)).toBe(true)
    expect(passwordChangeTarget('/login', me)).toBe(true)
  })
})

// spec portal/portal-catalogs "Landing page of a portal reader"
describe('portalTarget', () => {
  const reader = (permissions: string[]): Me => ({ ...ME, permissions: permissions.map((permission) => ({ permission, grantedBy: [] })) })

  // design D6 of us-182-read-audit-log: one route for the client and the portal, not redirected
  it.each([['portal:read'], ['portal:read', 'audit:read'], ['audit:read'], ['portal:read', 'entity:read', 'audit:read']])(
    'leaves the audit log to a session with %s',
    (...permissions) => {
      expect(portalTarget('/admin/audit-log', reader(permissions))).toBe(true)
      expect(portalTarget('/admin/audit-log', reader(permissions), { from: '2026-11-01', outcome: 'denied' })).toBe(true)
    },
  )

  it('sends a reader without entity:read from the start page and the catalogs to the portal', () => {
    const petra = reader(['portal:read'])
    expect(portalTarget('/', petra)).toBe('/portal')
    expect(portalTarget('/catalogs', petra)).toBe('/portal')
    expect(portalTarget('/catalogs/c0000000-0000-4000-8000-000000000001', petra)).toBe('/portal')
  })

  // spec portal/portal-dashboards "Dashboards on the portal pages", scenario "Work area link of a portal reader"
  it('sends a reader without entity:read from the dashboards to the portal and from a dashboard to its portal view', () => {
    const petra = reader(['portal:read'])
    const id = 'd0000000-0000-4000-8000-000000000001'
    expect(portalTarget('/dashboards', petra)).toBe('/portal')
    expect(portalTarget('/dashboards/', petra)).toBe('/portal')
    expect(portalTarget(`/dashboards/${id}`, petra)).toBe(`/portal/dashboards/${id}`)
  })

  // spec portal/portal-diagrams "Diagrams on the portal pages" (US-187)
  it('sends a reader without entity:read from the diagrams to the portal and from a diagram to its portal view, and nobody else', () => {
    const petra = reader(['portal:read'])
    expect(portalTarget('/diagrams', petra)).toBe('/portal')
    expect(portalTarget('/diagrams/d1', petra)).toBe('/portal/diagrams/d1')
    expect(portalTarget('/portal/diagrams/d1', petra)).toBe(true)
    for (const permissions of [['portal:read', 'entity:read'], [], ['entity:read']]) {
      expect(portalTarget('/diagrams', reader(permissions))).toBe(true)
      expect(portalTarget('/diagrams/d1', reader(permissions))).toBe(true)
    }
  })

  it('leaves the dashboards to readers with entity:read and to sessions without portal:read', () => {
    const id = 'd0000000-0000-4000-8000-000000000001'
    for (const permissions of [['portal:read', 'entity:read'], [], ['entity:read']]) {
      expect(portalTarget('/dashboards', reader(permissions))).toBe(true)
      expect(portalTarget(`/dashboards/${id}`, reader(permissions))).toBe(true)
    }
    expect(portalTarget('/dashboards', undefined)).toBe(true)
  })

  // spec portal/portal-entity-documentation "Tab Documentation on SCR-051", scenario "Work-area documentation link"
  it('sends a reader without entity:read from a documentation link of the work area to the tab of the portal view', () => {
    const collection = 'c0000000-0000-4000-8000-000000000001'
    expect(portalTarget(`/entities/7/documentation/${collection}`, reader(['portal:read']))).toBe(`/portal/entities/7?tab=documentation&document=${collection}`)
    expect(portalTarget(`/entities/7/documentation/${collection}/`, reader(['portal:read']))).toBe(`/portal/entities/7?tab=documentation&document=${collection}`)
  })

  it('leaves a documentation link of the work area to readers with entity:read and to other paths', () => {
    const collection = 'c0000000-0000-4000-8000-000000000001'
    expect(portalTarget(`/entities/7/documentation/${collection}`, reader(['portal:read', 'entity:read']))).toBe(true)
    expect(portalTarget(`/entities/7/documentation/${collection}`, reader([]))).toBe(true)
    expect(portalTarget(`/entities/7/documentation/${collection}`, undefined)).toBe(true)
    const petra = reader(['portal:read'])
    // no entity ID (0 and a letter), no collection, and a deeper path stay where they are
    expect(portalTarget(`/entities/0/documentation/${collection}`, petra)).toBe(true)
    expect(portalTarget(`/entities/x/documentation/${collection}`, petra)).toBe(true)
    expect(portalTarget('/entities/7/documentation', petra)).toBe(true)
    expect(portalTarget(`/entities/7/documentation/${collection}/chapters`, petra)).toBe(true)
  })

  // spec portal/portal-entity-lineage-history "Tab History of the portal view", scenario "Work-area link"
  it.each([
    ['/entities/7/history', '/portal/entities/7?tab=history'],
    ['/entities/7/history/', '/portal/entities/7?tab=history'],
    ['/entities/1/history', '/portal/entities/1?tab=history'],
  ])('sends a reader without entity:read from %s to the tab "History" of the portal view', (path, target) => {
    expect(portalTarget(path, reader(['portal:read']))).toBe(target)
  })

  it('does not carry the back link of the history over, because `from` is a period filter in the portal', () => {
    expect(portalTarget('/entities/7/history', reader(['portal:read']), { from: '/catalogs' })).toBe('/portal/entities/7?tab=history')
  })

  it.each(['/entities/0/history', '/entities/x/history', '/entities/07/history', '/entities/7/history/more', '/entities/history'])(
    'leaves the path %s alone',
    (path) => {
      expect(portalTarget(path, reader(['portal:read']))).toBe(true)
    },
  )

  // spec portal/portal-entity-lineage-history "Tab Lineage of the portal view", scenario "Work-area link"
  it.each([
    [{ start: '7' }, '/portal/entities/7?tab=lineage'],
    [{ start: '1' }, '/portal/entities/1?tab=lineage'],
    [{ start: '7', direction: 'upstream', depth: '3', metatypes: 'x', dataObject: '9' }, '/portal/entities/7?tab=lineage&direction=upstream&depth=3'],
    [{ start: '7', direction: 'sideways', depth: 'x' }, '/portal/entities/7?tab=lineage'],
    [{ start: '7', depth: '0' }, '/portal/entities/7?tab=lineage&depth=0'],
  ])('sends a reader without entity:read from /lineage with %j to %s', (query, target) => {
    expect(portalTarget('/lineage', reader(['portal:read']), query)).toBe(target)
  })

  it.each([{}, { start: '0' }, { start: 'x' }, { start: '' }, { start: ['7', '8'] }, { start: '07' }])(
    'leaves /lineage with the query %j alone',
    (query) => {
      expect(portalTarget('/lineage', reader(['portal:read']), query)).toBe(true)
    },
  )

  it('leaves the history and the lineage to readers with entity:read and to sessions without portal:read', () => {
    for (const permissions of [['portal:read', 'entity:read'], [], ['entity:read']]) {
      expect(portalTarget('/entities/7/history', reader(permissions))).toBe(true)
      expect(portalTarget('/lineage', reader(permissions), { start: '7' })).toBe(true)
    }
    expect(portalTarget('/entities/7/history', undefined)).toBe(true)
    expect(portalTarget('/lineage', undefined, { start: '7' })).toBe(true)
  })

  it('leaves the portal views of the dashboards and similar paths alone', () => {
    const petra = reader(['portal:read'])
    expect(portalTarget('/portal/dashboards/d0000000-0000-4000-8000-000000000001', petra)).toBe(true)
    expect(portalTarget('/dashboards/a/b', petra)).toBe(true)
    expect(portalTarget('/dashboardsx', petra)).toBe(true)
  })

  it('leaves the portal, the profile and the login to the portal reader', () => {
    const petra = reader(['portal:read'])
    expect(portalTarget('/portal', petra)).toBe(true)
    expect(portalTarget('/portal/catalogs/c0000000-0000-4000-8000-000000000001', petra)).toBe(true)
    // spec portal/portal-entity-view "Page SCR-051": the entity view is a portal page, also with entity:read
    expect(portalTarget('/portal/entities/101', petra)).toBe(true)
    expect(portalTarget('/portal/entities/101', reader(['portal:read', 'entity:read']))).toBe(true)
    expect(portalTarget('/me', petra)).toBe(true)
    expect(portalTarget('/login', petra)).toBe(true)
  })

  it('lets readers with entity:read and sessions without portal:read through', () => {
    expect(portalTarget('/catalogs', reader(['portal:read', 'entity:read']))).toBe(true)
    expect(portalTarget('/catalogs', reader([]))).toBe(true)
    expect(portalTarget('/', undefined)).toBe(true)
  })
})
