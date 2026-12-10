import type { Me } from '../shared/api/session'

/** Paths a session with a required password change may open (design D8 of us-011-local-password). */
const ALLOWED_WHILE_CHANGING = new Set(['/me/password', '/login'])

/** Paths a session with a required enrollment may open (design D6 of us-031-second-factor-enforcement). */
const ALLOWED_WHILE_ENROLLING = new Set(['/me/second-factor', '/login'])

/**
 * The redirect for a session that must change its password or enroll a second factor first, or
 * `true` to continue.
 */
export function passwordChangeTarget(path: string, me: Me | undefined): string | true {
  if (me?.requiredAction === 'change-password' && !ALLOWED_WHILE_CHANGING.has(path)) {
    return '/me/password'
  }
  if (me?.requiredAction === 'enroll-second-factor' && !ALLOWED_WHILE_ENROLLING.has(path)) {
    return '/me/second-factor'
  }
  return true
}

/** Paths of the work area that a reader without entity:read leaves for the portal (design D7 of s9-portal-catalogs). */
const WORK_AREA = [/^\/$/, /^\/catalogs(\/[^/]+)?\/?$/]

const DASHBOARDS = /^\/dashboards\/?$/
const DASHBOARD = /^\/dashboards\/([^/]+)\/?$/
const ENTITY_DOCUMENTATION = /^\/entities\/([1-9]\d*)\/documentation\/([^/]+)\/?$/

/**
 * The portal for a session with portal:read and without entity:read that opens the start page,
 * the catalogs or the dashboards, or `true` to continue. A dashboard of the work area leads to the
 * same dashboard in the portal (design D4 of us-061-portal-dashboards); a documentation link of the work area (SCR-069) to the
 * tab "Documentation" of the entity in the portal (design D5 of us-071-portal-entity-documentation).
 */
export function portalTarget(path: string, me: Me | undefined): string | true {
  const permissions = new Set(me?.permissions.map((entry) => entry.permission) ?? [])
  if (permissions.has('portal:read') && !permissions.has('entity:read') && WORK_AREA.some((pattern) => pattern.test(path))) {
    return '/portal'
  }
  if (permissions.has('portal:read') && !permissions.has('entity:read')) {
    if (DASHBOARDS.test(path)) {
      return '/portal'
    }
    const dashboard = DASHBOARD.exec(path)
    if (dashboard) {
      return `/portal/dashboards/${dashboard[1]}`
    }
    const documentation = ENTITY_DOCUMENTATION.exec(path)
    if (documentation) {
      return `/portal/entities/${documentation[1]}?tab=documentation&document=${documentation[2]}`
    }
  }
  return true
}
