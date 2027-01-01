import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import { createMemoryHistory, createRouter, RouterView } from 'vue-router'
import { defineComponent, h } from 'vue'
import { session } from '../../../shared/state/session'
import { ME_METAMODEL_ADMIN, visibilityApi, type VisibilityApi } from '../../../test/visibility'
import AuthorizationRolesPage from './AuthorizationRolesPage.vue'

const mounted: VueWrapper[] = []

async function open(options: Parameters<typeof visibilityApi>[0] = {}): Promise<{ wrapper: VueWrapper; api: VisibilityApi }> {
  const api = visibilityApi({ customRoles: true, overrideRoles: ['migration-support'], ...options })
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/login', component: { template: '<div />' } },
      { path: '/admin/roles', component: AuthorizationRolesPage, props: { fetchFn: api.fetch } },
    ],
  })
  await router.push('/admin/roles')
  const wrapper = mount(defineComponent({ render: () => h(RouterView) }), { global: { plugins: [ui, router] }, attachTo: document.body })
  mounted.push(wrapper)
  await flushPromises()
  return { wrapper, api }
}

function row(wrapper: VueWrapper, id: string) {
  return wrapper.findAll('[data-testid="role-row"]').find((candidate) => candidate.text().includes(id))!
}

function dialog(): HTMLElement {
  return document.body.querySelector('[data-testid="role-dialog"]') as HTMLElement
}

async function fill(testId: string, value: string) {
  const input = dialog().querySelector(`[data-testid="${testId}"] input, input[data-testid="${testId}"]`) as HTMLInputElement
  input.value = value
  input.dispatchEvent(new Event('input'))
  await flushPromises()
}

async function check(testId: string) {
  ;(dialog().querySelector(`[data-testid="${testId}"]`) as HTMLElement).click()
  await flushPromises()
}

async function newRole(wrapper: VueWrapper, id: string, permissions: string[] = []) {
  await wrapper.get('[data-testid="role-new"]').trigger('click')
  await flushPromises()
  await fill('role-id', id)
  await fill('role-name', `Role ${id}`)
  for (const permission of permissions) {
    await check(`role-permission-${permission}`)
  }
  ;(dialog().querySelector('[data-testid="role-save"]') as HTMLElement).click()
  await flushPromises()
}

// spec identity/authorization-roles "Page \"Authorization roles\""
describe('AuthorizationRolesPage', () => {
  beforeEach(() => {
    session.me = undefined
    session.loaded = false
    document.body.innerHTML = ''
  })

  afterEach(() => {
    mounted.splice(0).forEach((wrapper) => wrapper.unmount())
  })

  it('lists the roles with their permissions and markers', async () => {
    const { wrapper } = await open()
    expect(wrapper.findAll('[data-testid="role-row"]')).toHaveLength(4)
    expect(row(wrapper, 'viewer').find('[data-testid="role-builtin"]').exists()).toBe(true)
    expect(row(wrapper, 'viewer').text()).toContain('portal:read')
    expect(row(wrapper, 'migration-support').find('[data-testid="role-builtin"]').exists()).toBe(false)
    expect(row(wrapper, 'migration-support').find('[data-testid="role-override"]').exists()).toBe(true)
    expect(row(wrapper, 'migration-support').text()).toContain('Data migration of 2026')
  })

  it('creates a role and reloads the list ("List and create")', async () => {
    const { wrapper, api } = await open()
    await newRole(wrapper, 'iso')
    expect(api.rolePosts).toEqual([
      { id: 'iso', name: 'Role iso', description: null, permissions: [], assignableToServiceAccounts: false },
    ])
    expect(dialog()).toBeNull()
    expect(row(wrapper, 'iso').text()).toContain('No permissions')
  })

  it.each([
    ['metamodel:write and visibility:configure', 'combined', ['metamodel:write', 'visibility:configure'], 'combines metamodel administration'],
    ['a taken ID', 'viewer', [], 'The ID viewer is already taken.'],
  ])('keeps the dialog open with the reason for %s ("Rejected definition")', async (_, id, permissions, message) => {
    const { wrapper } = await open()
    await newRole(wrapper, id, permissions)
    expect(dialog()).not.toBeNull()
    expect(dialog().querySelector('[data-testid="role-failure"]')!.textContent).toContain(message)
  })

  // spec identity/authorization-roles "Pending administrative permissions of a new role" (us-150-four-eyes-approval)
  it('shows the notice and the badge when the administrative permissions wait for approval (202)', async () => {
    const { wrapper } = await open({ approval: true })
    await newRole(wrapper, 'data-steward', ['entity:read', 'visibility:configure'])
    expect(dialog()).toBeNull()
    expect(wrapper.get('[data-testid="role-pending-notice"]').text()).toContain('Its administrative permissions wait for the approval of a second administrator.')
    const steward = row(wrapper, 'data-steward')
    expect(steward.text()).toContain('entity:read')
    expect(steward.get('[data-testid="role-pending-permission"]').text()).toBe('visibility:configure – Waiting for approval')
    expect(steward.find('[data-testid="role-privileged"]').exists()).toBe(true)
  })

  it('shows no notice and no badge for a role without administrative permissions with approval on (201)', async () => {
    const { wrapper } = await open({ approval: true })
    await newRole(wrapper, 'reader', ['entity:read'])
    expect(wrapper.find('[data-testid="role-pending-notice"]').exists()).toBe(false)
    expect(row(wrapper, 'reader').find('[data-testid="role-pending-permission"]').exists()).toBe(false)
  })

  it('shows no notice after a 201 with approval off', async () => {
    const { wrapper } = await open()
    await newRole(wrapper, 'data-steward', ['entity:read', 'visibility:configure'])
    expect(wrapper.find('[data-testid="role-pending-notice"]').exists()).toBe(false)
    expect(row(wrapper, 'data-steward').find('[data-testid="role-pending-permission"]').exists()).toBe(false)
  })

  it('does not send an invalid ID', async () => {
    const { wrapper, api } = await open()
    await newRole(wrapper, 'X')
    expect(api.rolePosts).toEqual([])
    expect(dialog().textContent).toContain('Use 2 to 63 lowercase letters')
  })

  it('shows no roles without role:assign', async () => {
    const { wrapper } = await open({ me: ME_METAMODEL_ADMIN })
    expect(wrapper.find('[data-testid="no-roles-access"]').exists()).toBe(true)
    expect(wrapper.find('[data-testid="roles-table"]').exists()).toBe(false)
  })

  // US-183: changing and deleting custom roles
  describe('change and delete', () => {
    async function act(wrapper: VueWrapper, id: string, action: 'edit' | 'delete') {
      await row(wrapper, id).get(`[data-testid="role-${action}"]`).trigger('click')
      await flushPromises()
    }
    const body = (testId: string) => document.body.querySelector(`[data-testid="${testId}"]`) as HTMLElement | null
    async function press(testId: string) {
      body(testId)!.click()
      await flushPromises()
    }

    it('offers the actions for custom roles only', async () => {
      const { wrapper } = await open()
      for (const action of ['role-edit', 'role-delete']) {
        expect(wrapper.findAll(`[data-testid="${action}"]`)).toHaveLength(1)
        expect(row(wrapper, 'migration-support').find(`[data-testid="${action}"]`).exists()).toBe(true)
      }
    })

    it('changes a role with the version read and reloads the list ("Edit")', async () => {
      const { wrapper, api } = await open()
      await act(wrapper, 'migration-support', 'edit')
      expect(body('role-id')).toBeNull()
      expect(body('role-edit-hint')!.textContent).toContain('migration-support')
      await fill('role-name', 'Migration')
      await check('role-permission-entity:write')
      await press('role-save')
      expect(api.roleWrites).toEqual([
        {
          method: 'PUT',
          id: 'migration-support',
          ifMatch: '"4"',
          body: { name: 'Migration', description: 'Data migration of 2026', permissions: ['entity:read', 'entity:write'], assignableToServiceAccounts: false },
        },
      ])
      expect(dialog()).toBeNull()
      expect(row(wrapper, 'migration-support').text()).toContain('entity:write')
      expect(wrapper.find('[data-testid="role-pending-notice"]').exists()).toBe(false)
    })

    it('says that added administrative permissions wait (202)', async () => {
      const { wrapper } = await open({ approval: true })
      await act(wrapper, 'migration-support', 'edit')
      await check('role-permission-person:manage')
      await press('role-save')
      expect(wrapper.get('[data-testid="role-pending-notice"]').text()).toContain('The role was changed.')
      expect(row(wrapper, 'migration-support').get('[data-testid="role-pending-permission"]').text()).toContain('person:manage')
    })

    it.each([
      [1, true],
      [100, true],
      [0, false],
      [101, false],
    ])('a name of %i characters can be saved: %s', async (length, allowed) => {
      const { wrapper } = await open()
      await act(wrapper, 'migration-support', 'edit')
      await fill('role-name', 'n'.repeat(length))
      expect((body('role-save') as HTMLButtonElement).disabled).toBe(!allowed)
    })

    it.each([
      [{ status: 403, type: 'forbidden', reason: 'self-administration' }, 'You hold this role yourself.'],
      [{ status: 403, type: 'forbidden' }, 'needs the permission to assign roles'],
      [{ status: 404, type: 'not-found' }, 'does not exist any more'],
      [{ status: 409, type: 'role-approval-pending' }, 'wait for approval'],
      [{ status: 409, type: 'conflict' }, 'Built-in roles cannot be changed'],
      [{ status: 422, type: 'validation-failed', invalidFields: ['permissions'] }, 'exempt from the second factor'],
      [{ status: 422, type: 'validation-failed', invalidFields: ['assignableToServiceAccounts'] }, 'has to stay assignable'],
      [{ status: 429, type: 'too-many-requests' }, 'Too many requests'],
      [{ status: 500, type: 'internal' }, 'could not be saved'],
    ])('keeps the dialog open with the reason for %o', async (rejectRole, message) => {
      const { wrapper } = await open({ rejectRole })
      await act(wrapper, 'migration-support', 'edit')
      await press('role-save')
      expect(body('role-failure')!.textContent).toContain(message)
    })

    it.each(['edit', 'delete'] as const)('offers to reload after a change by someone else ("Changed meanwhile", %s)', async (action) => {
      const { wrapper } = await open({ rejectRole: { status: 412, type: 'stale-version' } })
      await act(wrapper, 'migration-support', action)
      await press(action === 'edit' ? 'role-save' : 'role-delete-ok')
      expect(body('stale-version-notice')).not.toBeNull()
      await press('stale-version-reload')
      expect(dialog()).toBeNull()
      expect(body('role-delete-dialog')).toBeNull()
      expect(row(wrapper, 'migration-support').exists()).toBe(true)
    })

    it('deletes a role only after the confirmation', async () => {
      const { wrapper, api } = await open()
      await act(wrapper, 'migration-support', 'delete')
      expect(body('role-delete-dialog')!.textContent).toContain('the ID migration-support cannot be used again')
      await press('role-delete-cancel')
      expect(api.roleWrites).toEqual([])
      await act(wrapper, 'migration-support', 'delete')
      await press('role-delete-ok')
      expect(api.roleWrites).toEqual([{ method: 'DELETE', id: 'migration-support', ifMatch: '"4"' }])
      expect(wrapper.findAll('[data-testid="role-row"]')).toHaveLength(3)
    })

    it.each([
      [
        { persons: 2, serviceAccounts: 0, idpGroupMappings: 1, properties: 0, overrideList: false, secondFactorExemption: false },
        ['2 persons', '1 group mapping'],
      ],
      [
        { persons: 1, serviceAccounts: 1, idpGroupMappings: 2, properties: 1, overrideList: true, secondFactorExemption: true },
        ['1 person', '1 service account', '2 group mappings', 'Visibility of 1 property', 'List of override roles', 'Roles exempt from the second factor'],
      ],
      [
        { persons: 0, serviceAccounts: 3, idpGroupMappings: 0, properties: 4, overrideList: false, secondFactorExemption: false },
        ['3 service accounts', 'Visibility of 4 properties'],
      ],
    ])('names what uses the role ("Role in use", %#)', async (usage, uses) => {
      const { wrapper } = await open({ rejectRole: { status: 409, type: 'role-in-use', usage } })
      await act(wrapper, 'migration-support', 'delete')
      await press('role-delete-ok')
      expect([...document.body.querySelectorAll('[data-testid="role-use"]')].map((use) => use.textContent)).toEqual(uses)
      expect(row(wrapper, 'migration-support').exists()).toBe(true)
    })

    it('says so when the deletion fails', async () => {
      const { wrapper } = await open({ rejectRole: { status: 500, type: 'internal' } })
      await act(wrapper, 'migration-support', 'delete')
      await press('role-delete-ok')
      expect(body('role-delete-failure')!.textContent).toContain('could not be deleted')
    })
  })
})
