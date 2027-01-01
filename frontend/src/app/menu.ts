// The grouped menus of the menu bar (US-170 AC8, design D3 of us-170-main-window): the links of the pages as
// data, each with the permission rule of its page. The menus hide links only; the server and the pages check the
// permissions as before.

export type MenuGroupId = 'repository' | 'solutions' | 'analysis' | 'metamodel' | 'administration'

export interface MenuEntry {
  id: string
  group: MenuGroupId
  to: string
  /** the i18n key of the label, the title of the page */
  label: string
  testId: string
  /** whether the permissions of the session show the entry */
  allowed: (permissions: ReadonlySet<string>) => boolean
}

const has = (permission: string) => (permissions: ReadonlySet<string>) => permissions.has(permission)
const any = (...list: string[]) => (permissions: ReadonlySet<string>) => list.some((permission) => permissions.has(permission))

export const MENU_GROUPS: MenuGroupId[] = ['repository', 'solutions', 'analysis', 'metamodel', 'administration']

export const MENU_ENTRIES: MenuEntry[] = [
  { id: 'catalogs', group: 'repository', to: '/catalogs', label: 'catalogs.title', testId: 'header-catalogs', allowed: has('entity:read') },
  { id: 'dashboards', group: 'repository', to: '/dashboards', label: 'dashboards.title', testId: 'header-dashboards', allowed: has('entity:read') },
  { id: 'diagrams', group: 'repository', to: '/diagrams', label: 'diagrams.title', testId: 'header-diagrams', allowed: has('entity:read') },
  { id: 'deleted', group: 'repository', to: '/entities/deleted', label: 'deletedEntities.title', testId: 'header-deleted', allowed: has('entity:restore') },
  { id: 'portal', group: 'repository', to: '/portal', label: 'portal.title', testId: 'header-portal', allowed: has('portal:read') },
  { id: 'solutions', group: 'solutions', to: '/solutions', label: 'solutions.title', testId: 'header-solutions', allowed: has('entity:read') },
  { id: 'plateaus', group: 'solutions', to: '/plateaus', label: 'plateaus.title', testId: 'header-plateaus', allowed: any('plateau:write', 'plateau:go-live', 'solution:write') },
  { id: 'lineage', group: 'analysis', to: '/lineage', label: 'lineage.title', testId: 'header-lineage', allowed: has('entity:read') },
  { id: 'continuum', group: 'analysis', to: '/continuum', label: 'continuum.title', testId: 'header-continuum', allowed: has('entity:read') },
  { id: 'metamodel', group: 'metamodel', to: '/metamodel', label: 'metamodel.title', testId: 'header-metamodel', allowed: any('entity:read', 'metamodel:write') },
  { id: 'visibility', group: 'metamodel', to: '/admin/property-visibility', label: 'visibility.title', testId: 'header-visibility', allowed: has('visibility:configure') },
  { id: 'override', group: 'metamodel', to: '/admin/override-roles', label: 'override.title', testId: 'header-override', allowed: has('visibility:configure') },
  { id: 'roles', group: 'administration', to: '/admin/roles', label: 'roles.title', testId: 'header-roles', allowed: has('role:assign') },
  { id: 'approvals', group: 'administration', to: '/admin/approval-requests', label: 'approvals.title', testId: 'header-approvals', allowed: has('role:assign') },
  { id: 'persons', group: 'administration', to: '/admin/persons', label: 'persons.title', testId: 'header-persons', allowed: has('person:manage') },
  { id: 'service-accounts', group: 'administration', to: '/admin/service-accounts', label: 'serviceAccounts.title', testId: 'header-service-accounts', allowed: has('service-account:manage') },
  { id: 'audit-log', group: 'administration', to: '/admin/audit-log', label: 'auditLog.title', testId: 'header-audit-log', allowed: has('audit:read') },
  { id: 'settings', group: 'administration', to: '/admin/settings', label: 'systemSettings.title', testId: 'header-settings', allowed: has('settings:manage') },
]

export interface MenuGroup {
  id: MenuGroupId
  entries: MenuEntry[]
}

/** The groups with at least one entry the permissions show; an empty menu does not show. */
export function visibleGroups(permissions: ReadonlySet<string>): MenuGroup[] {
  return MENU_GROUPS.map((id) => ({ id, entries: MENU_ENTRIES.filter((entry) => entry.group === id && entry.allowed(permissions)) })).filter(
    (group) => group.entries.length > 0,
  )
}
