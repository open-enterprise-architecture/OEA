import { afterEach, describe, expect, it } from 'vitest'
import { nextTick } from 'vue'
import type { Me } from '../shared/api/session'
import { session } from '../shared/state/session'
import { router } from './index'

// spec portal/portal-entity-lineage-history "Tab History of the portal view" and "Tab Lineage of the portal view", scenarios "Work-area link":
// the session may load after the first navigation, so the redirect also follows the session and reads the query of the route.

function reader(permissions: string[]): Me {
  return {
    principal: { principalType: 'person', id: 1, displayName: 'Petra' },
    mfaSatisfied: true,
    spellChecking: { enabled: true, styleHints: true, language: null },
    roles: [],
    permissions: permissions.map((permission) => ({ permission, grantedBy: [] })),
    csrfToken: 'csrf',
  } as unknown as Me
}

describe('the redirect of a portal reader', () => {
  afterEach(() => {
    session.me = undefined
  })

  it('moves a reader without entity:read to the tab "Lineage" when the session loads after the navigation', async () => {
    session.me = undefined
    await router.push('/lineage?start=7&direction=upstream&depth=3&metatypes=x')
    expect(router.currentRoute.value.path).toBe('/lineage')
    session.me = reader(['portal:read'])
    await nextTick()
    await router.isReady()
    await new Promise((resolve) => setTimeout(resolve, 0))
    expect(router.currentRoute.value.fullPath).toBe('/portal/entities/7?tab=lineage&direction=upstream&depth=3')
  })

  it('moves a reader without entity:read to the tab "History" at the navigation', async () => {
    session.me = reader(['portal:read'])
    await router.push('/entities/7/history?from=%2Fcatalogs')
    expect(router.currentRoute.value.fullPath).toBe('/portal/entities/7?tab=history')
  })

  it('leaves a reader with entity:read in the work area', async () => {
    session.me = reader(['portal:read', 'entity:read'])
    await router.push('/lineage?start=7')
    expect(router.currentRoute.value.fullPath).toBe('/lineage?start=7')
  })
})
