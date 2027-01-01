import { describe, expect, it } from 'vitest'
import { problemBody, recorder } from '../../../test/recorder'
import { createAuthorizationRole, deleteAuthorizationRole, updateAuthorizationRole } from './roles'

// the client of the roles (us-150-four-eyes-approval task 3.1): the 201 with the role, the 202 with the request, and the rejections

const ROLE = { id: 'data-steward', name: 'Data steward', permissions: ['entity:read'], isBuiltin: false, privileged: false, assignableToServiceAccounts: false }
const REQUEST = { id: 'a1000000-0000-4000-8000-000000000003', kind: 'role-permission', status: 'pending', permissions: ['visibility:configure'] }
const CREATE = { id: 'data-steward', name: 'Data steward', permissions: ['entity:read'], assignableToServiceAccounts: false }

describe('Client of the authorization roles', () => {
  it('returns the role of a 201', async () => {
    const { requests, fetchFn } = recorder(201, ROLE)
    const outcome = await createAuthorizationRole(CREATE, fetchFn)
    expect(requests[0]!.method).toBe('POST')
    expect(requests[0]!.path).toBe('/api/v1/admin/roles')
    expect(outcome).toEqual({ ok: true, value: { kind: 'created', role: ROLE } })
  })

  it('returns the request of a 202', async () => {
    const { fetchFn } = recorder(202, REQUEST)
    const outcome = await createAuthorizationRole(CREATE, fetchFn)
    expect(outcome).toEqual({ ok: true, value: { kind: 'pending', request: REQUEST } })
  })

  it.each([
    [409, 'conflict'],
    [422, 'validation-failed'],
  ])('maps %i %s to a rejection', async (status, type) => {
    const { fetchFn } = recorder(status, problemBody(status, type), true)
    const outcome = await createAuthorizationRole(CREATE, fetchFn)
    expect(outcome.ok).toBe(false)
    if (!outcome.ok) expect(outcome.rejection.status).toBe(status)
  })

  // US-183: changing and deleting send the version read
  it.each([
    [200, { ...ROLE, version: 3 }, { kind: 'changed', role: { ...ROLE, version: 3 } }],
    [202, REQUEST, { kind: 'pending', request: REQUEST }],
  ])('changes a role with If-Match (%i)', async (status, body, value) => {
    const { requests, fetchFn } = recorder(status, body)
    const { id: _, ...definition } = CREATE
    const outcome = await updateAuthorizationRole('data-steward', definition, 2, fetchFn)
    expect(requests[0]).toMatchObject({ method: 'PUT', path: '/api/v1/admin/roles/data-steward' })
    expect(requests[0]!.headers.get('If-Match')).toBe('"2"')
    expect(outcome).toEqual({ ok: true, value })
  })

  it('deletes a role with If-Match and returns what uses it', async () => {
    const usage = { persons: 1, serviceAccounts: 0, idpGroupMappings: 0, properties: 0, overrideList: false, secondFactorExemption: false }
    const { requests, fetchFn } = recorder(409, { ...problemBody(409, 'role-in-use'), usage }, true)
    const outcome = await deleteAuthorizationRole('data-steward', 2, fetchFn)
    expect(requests[0]).toMatchObject({ method: 'DELETE', path: '/api/v1/admin/roles/data-steward' })
    expect(requests[0]!.headers.get('If-Match')).toBe('"2"')
    expect(outcome.ok).toBe(false)
    if (!outcome.ok) expect(outcome.rejection).toMatchObject({ problemType: 'role-in-use', usage })
  })
})
