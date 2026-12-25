import { describe, expect, it } from 'vitest'
import type { Me } from '../shared/api/session'
import { isPortalSession } from '../shared/state/portalSession'
import { isFramelessPath } from './frame'

// spec portal/portal-main-window "Frame of the portal" (US-175, design D3 of us-175-portal-frame): who is a portal session
const me = (...permissions: string[]): Me => ({ permissions: permissions.map((permission) => ({ permission, grantedBy: [] })) }) as unknown as Me

describe('isPortalSession', () => {
  it.each([
    ['only portal:read', me('portal:read'), true],
    ['portal:read and unrelated permissions', me('portal:read', 'catalog:manage'), true],
    ['portal:read and entity:read', me('portal:read', 'entity:read'), false],
    ['only entity:read', me('entity:read'), false],
    ['no permission', me(), false],
    ['no session', undefined, false],
  ])('is decided for %s', (_name, person, expected) => {
    expect(isPortalSession(person)).toBe(expected)
  })
})

describe('isFramelessPath', () => {
  it.each([
    ['/login', true],
    ['/me/password/', true],
    ['/portal', false],
    ['/portal/entities/7', false],
  ])('%s: %s', (path, expected) => {
    expect(isFramelessPath(path)).toBe(expected)
  })
})
