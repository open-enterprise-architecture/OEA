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
const DIAGRAMS = /^\/diagrams\/?$/
const DIAGRAM = /^\/diagrams\/([^/]+)\/?$/
const ENTITY_DOCUMENTATION = /^\/entities\/([1-9]\d*)\/documentation\/([^/]+)\/?$/
const ENTITY_HISTORY = /^\/entities\/([1-9]\d*)\/history\/?$/
const LINEAGE = /^\/lineage\/?$/
const LINEAGE_DIRECTIONS = ['downstream', 'upstream', 'both', 'impact']

/** The query of a route as far as the guards read it. */
export type RouteQuery = Record<string, unknown>

function single(query: RouteQuery, key: string): string | undefined {
  const value = query[key]
  return typeof value === 'string' ? value : undefined
}

/**
 * The portal for a session with portal:read and without entity:read that opens the start page,
 * the catalogs, the dashboards or the diagrams, or `true` to continue. A dashboard or diagram of the work area leads to the
 * same one in the portal (design D4 of us-061-portal-dashboards, US-187); a documentation link of the work area (SCR-069) to the
 * tab "Documentation" of the entity in the portal (design D5 of us-071-portal-entity-documentation); the history of an entity
 * (SCR-026) and the lineage from a start (SCR-023, query `start`) to the tabs "History" and "Lineage" of the entity in the portal
 * (design D5 of us-071-portal-entity-lineage-history). The other parameters of the work area, e.g. its back link `from`, the
 * type filter and the data object, are not carried over; a `direction` and a `depth` that the portal tab accepts are.
 */
export function portalTarget(path: string, me: Me | undefined, query: RouteQuery = {}): string | true {
  const permissions = new Set(me?.permissions.map((entry) => entry.permission) ?? [])
  if (permissions.has('portal:read') && !permissions.has('entity:read') && WORK_AREA.some((pattern) => pattern.test(path))) {
    return '/portal'
  }
  if (permissions.has('portal:read') && !permissions.has('entity:read')) {
    if (DASHBOARDS.test(path) || DIAGRAMS.test(path)) {
      return '/portal'
    }
    const dashboard = DASHBOARD.exec(path)
    if (dashboard) {
      return `/portal/dashboards/${dashboard[1]}`
    }
    const diagram = DIAGRAM.exec(path)
    if (diagram) {
      return `/portal/diagrams/${diagram[1]}`
    }
    const documentation = ENTITY_DOCUMENTATION.exec(path)
    if (documentation) {
      return `/portal/entities/${documentation[1]}?tab=documentation&document=${documentation[2]}`
    }
    const history = ENTITY_HISTORY.exec(path)
    if (history) {
      return `/portal/entities/${history[1]}?tab=history`
    }
    const start = single(query, 'start')
    if (LINEAGE.test(path) && start !== undefined && /^[1-9]\d*$/.test(start)) {
      const direction = single(query, 'direction')
      const depth = single(query, 'depth')
      return (
        `/portal/entities/${start}?tab=lineage` +
        (direction !== undefined && LINEAGE_DIRECTIONS.includes(direction) ? `&direction=${direction}` : '') +
        (depth !== undefined && /^\d+$/.test(depth) ? `&depth=${depth}` : '')
      )
    }
  }
  return true
}
