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
