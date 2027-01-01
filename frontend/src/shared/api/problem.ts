import { i18n } from '../../i18n'
import type { components } from './generated/schema'

type Problem = components['schemas']['Problem'] & {
  invalidFields?: string[]
  loginTransaction?: string
  secondFactors?: string[]
  count?: number
  currentVersion?: number
  errors?: { field: string; message: string; code?: string; line?: number }[]
  truncated?: boolean
  solutions?: AffectedSolution[]
  conflicts?: { entityId: number; currentVersion: number }[]
  entities?: BlockedEntity[]
  reason?: string
  persons?: { id: number; displayName: string }[]
  deltaId?: string
  /** `viewpoint-name-taken` (409): a free name for the file's viewpoint (US-079) */
  suggestedName?: string
  usage?: RoleUsage
  shownBy?: CatalogDashboardUse
}

/** The dashboards that show a catalog (409 `catalog-in-use`, US-184). */
export type CatalogDashboardUse = components['schemas']['CatalogDashboardUse']

/** What still uses an authorization role (409 `role-in-use`, US-183). */
export type RoleUsage = components['schemas']['RoleUsage']

/** An entity with open issues of a solution (409 `entity-blocked`, US-153). */
export interface BlockedEntity {
  entityId: number
  entityName: string
  issues: { id: string; field: string; label: string; kind: string; solutionId: string; solutionName: string }[]
}

/**
 * An active solution a metamodel change affects (409 `solution-decision-required`, US-154): its
 * delta values and extension metatypes that the change touches, and the properties it loses.
 */
export interface AffectedSolution {
  id: string
  name: string
  status: string
  /** the target plateau of the solution, decided together with its other solutions (US-156) */
  plateau?: { id: string; name: string } | null
  deltaValues: number
  extensionMetatypes: number
  properties: { metatypeId: string; propertyDefId: string; label: string; enumValue?: string | null }[]
}

/** A rejected request, reduced to what the pages need (RFC 9457 problem types of the contract). */
export interface Rejection {
  status: number
  problemType: string
  invalidFields: string[]
  retryAfterSeconds?: number
  loginTransaction?: string
  secondFactors?: string[]
  /** `in-use`: the number of entities where the element is used */
  count?: number
  /** `stale-version` (412): the version the element has now */
  currentVersion?: number
  /** `validation-failed` with a message per field, where the contract gives one */
  errors?: { field: string; message: string; code?: string; line?: number }[]
  /** `invalid-package` (422): more errors than the listed ones */
  truncated?: boolean
  /** `solution-decision-required`: the active solutions that need a decision */
  solutions?: AffectedSolution[]
  /** `entity-version-conflict` (409): the entities that have another version now */
  conflicts?: { entityId: number; currentVersion: number }[]
  /** `entity-blocked` (409): the entities with open issues */
  entities?: BlockedEntity[]
  /** `rendering-failed` (502): why the PlantUML server could not render */
  reason?: string
  detail?: string
  /** `mention-not-allowed` (422): the mentioned persons who may not read the diagram (US-165) */
  persons?: { id: number; displayName: string }[]
  /** `validation-failed` of a capture with the code `DELTA_EXISTS`: the delta that exists already (US-168) */
  deltaId?: string
  /** `viewpoint-name-taken` (409): a free name for the file's viewpoint (US-079) */
  suggestedName?: string
  /** `role-in-use` (409): what still uses the role (US-183) */
  usage?: RoleUsage
  /** `catalog-in-use` (409): the dashboards that show the catalog (US-184) */
  shownBy?: CatalogDashboardUse
}

const PROBLEM_PREFIX = 'urn:oea:problem:'

/** A request answered with an error, for functions that throw instead of returning an outcome. */
export class RequestRejected extends Error {
  readonly rejection: Rejection

  constructor(rejection: Rejection) {
    super(`request rejected (HTTP ${rejection.status})`)
    this.rejection = rejection
  }
}

/**
 * The message for a request above a rate limit (429, REQ-186), with the waiting time of
 * `Retry-After`; `undefined` for other rejections.
 */
export function rateLimitMessage(rejection: Rejection | undefined): string | undefined {
  if (rejection?.status !== 429) {
    return undefined
  }
  return i18n.global.t('common.tooManyRequests', { seconds: rejection.retryAfterSeconds ?? 60 })
}

/** The message of a catalog query above its time limit (503 `query-timeout`), else undefined. */
export function queryTimeoutMessage(rejection: Rejection | undefined): string | undefined {
  return rejection?.problemType === 'query-timeout' ? i18n.global.t('catalog.queryTimeout') : undefined
}

export async function readRejection(response: Response): Promise<Rejection> {
  let problem: Problem | undefined
  try {
    problem = (await response.json()) as Problem
  } catch {
    problem = undefined
  }
  const retryAfter = Number.parseInt(response.headers.get('Retry-After') ?? '', 10)
  return {
    status: response.status,
    problemType: problem?.type?.startsWith(PROBLEM_PREFIX) ? problem.type.slice(PROBLEM_PREFIX.length) : 'unknown',
    invalidFields: problem?.invalidFields ?? [],
    retryAfterSeconds: Number.isFinite(retryAfter) ? retryAfter : undefined,
    loginTransaction: problem?.loginTransaction,
    secondFactors: problem?.secondFactors,
    count: problem?.count,
    currentVersion: problem?.currentVersion,
    errors: problem?.errors ?? [],
    truncated: problem?.truncated,
    solutions: problem?.solutions,
    conflicts: problem?.conflicts,
    entities: problem?.entities,
    reason: problem?.reason,
    detail: problem?.detail,
    persons: problem?.persons,
    deltaId: problem?.deltaId,
    suggestedName: problem?.suggestedName,
    usage: problem?.usage,
    shownBy: problem?.shownBy,
  }
}
