/**
 * Test and story data and a fake backend for the library of the Enterprise Continuum (SCR-034, us-107-continuum-building-blocks): the
 * continuum model, the properties of the building block types, the paged list with its filters and the creation with the rules of
 * the server (a name, the industry of an industry-level ABB, a refined ABB that is no ABB).
 */
import type { components } from '../shared/api/generated/schema'
import type { RecordedRequest } from './fetch'

function me(displayName: string, id: number, permissions: string[]) {
  return {
    principal: { principalType: 'person', id, displayName },
    mfaSatisfied: true,
    spellChecking: { enabled: false, styleHints: false, language: null },
    roles: [],
    permissions: permissions.map((permission) => ({ permission, grantedBy: [] })),
    csrfToken: 'csrf-continuum',
  }
}

export const ME_LIBRARY_READER = me('Michael', 21, ['portal:read', 'entity:read'])
export const ME_LIBRARY_WRITER = me('Kurt', 22, ['portal:read', 'entity:read', 'entity:write', 'entity:delete'])
export const ME_LIBRARY_ADMIN = me('Anna', 23, ['portal:read', 'entity:read', 'entity:write', 'metamodel:write'])

export const CONTINUUM_IDS = {
  abbType: 'c2000000-0000-4000-8000-000000000001',
  sbbType: 'c2000000-0000-4000-8000-000000000002',
  refinesType: 'c2000000-0000-4000-8000-000000000003',
  implementsType: 'c2000000-0000-4000-8000-000000000004',
  level: 'c3000000-0000-4000-8000-000000000001',
  industry: 'c3000000-0000-4000-8000-000000000002',
  maturity: 'c3000000-0000-4000-8000-000000000003',
  abbStatus: 'c3000000-0000-4000-8000-000000000004',
  sbbStatus: 'c3000000-0000-4000-8000-000000000005',
  vendor: 'c3000000-0000-4000-8000-000000000006',
  version: 'c3000000-0000-4000-8000-000000000007',
  notes: 'c3000000-0000-4000-8000-000000000008',
  foundation: 'c4000000-0000-4000-8000-000000000001',
  common: 'c4000000-0000-4000-8000-000000000002',
  industryLevel: 'c4000000-0000-4000-8000-000000000003',
  organization: 'c4000000-0000-4000-8000-000000000004',
  prohibited: 'c4000000-0000-4000-8000-000000000005',
}

type Level = 'foundation' | 'common-systems' | 'industry' | 'organization'
const LEVEL_IDS: Record<Level, string> = {
  foundation: CONTINUUM_IDS.foundation,
  'common-systems': CONTINUUM_IDS.common,
  industry: CONTINUUM_IDS.industryLevel,
  organization: CONTINUUM_IDS.organization,
}

/** A building block of the fake repository. */
export interface FakeBlock {
  entityId: number
  name: string
  kind: 'abb' | 'sbb'
  level?: Level
  refines?: { entityId: number; name: string }[]
  /** the number of refined ABBs when it exceeds the listed ones */
  refinesCount?: number
  sourcePackage?: { packageId: string; version: string; name: string }
  /** an SBB without an implemented ABB, as the server derives it */
  withoutAbbReference?: boolean
  implements?: { entityId: number; name: string }[]
  /** the number of implemented ABBs when it exceeds the listed ones */
  implementsCount?: number
  governanceStatus?: string
}

export const LIBRARY_BLOCKS: FakeBlock[] = [
  { entityId: 601, name: 'Identity Provider', kind: 'abb', level: 'common-systems' },
  { entityId: 602, name: 'Enterprise IAM', kind: 'abb', level: 'organization', refines: [{ entityId: 601, name: 'Identity Provider' }] },
  { entityId: 603, name: 'Core Banking', kind: 'abb', level: 'industry' },
  { entityId: 604, name: 'Keycloak', kind: 'sbb', implements: [{ entityId: 602, name: 'Enterprise IAM' }, { entityId: 601, name: 'Identity Provider' }], governanceStatus: 'approved' },
]

export interface ContinuumApiOptions {
  me?: unknown
  blocks?: FakeBlock[]
  /** the ABB, SBB and level parts are unset */
  incomplete?: boolean
  /** the level and the governance status are restricted for the reader */
  restricted?: boolean
  /** the list answers with an error */
  failList?: boolean
  /** the page size of the fake, to see "Load more" with few blocks */
  pageSize?: number
  /** the answer of the creation, instead of the rules of the fake */
  createAnswer?: { status: number; body: unknown }
  recorded?: RecordedRequest[]
}

function json(status: number, body: unknown, contentType = 'application/json'): Response {
  return new Response(JSON.stringify(body), { status, headers: { 'Content-Type': contentType } })
}

const enumValue = (id: string, value: string, sortOrder: number) => ({ id, value, sortOrder })

const PROPERTIES = [
  { id: CONTINUUM_IDS.level, name: 'Continuum Level', dataType: 'enum', values: [['foundation', LEVEL_IDS.foundation], ['common-systems', LEVEL_IDS['common-systems']], ['industry', LEVEL_IDS.industry], ['organization', LEVEL_IDS.organization]] },
  { id: CONTINUUM_IDS.industry, name: 'Industry', dataType: 'string', values: [] },
  { id: CONTINUUM_IDS.maturity, name: 'Maturity Level', dataType: 'enum', values: [['experimental', 'c4000000-0000-4000-8000-000000000011'], ['established', 'c4000000-0000-4000-8000-000000000012']] },
  { id: CONTINUUM_IDS.abbStatus, name: 'ABB Governance Status', dataType: 'enum', values: [['proposed', 'c4000000-0000-4000-8000-000000000013'], ['approved', 'c4000000-0000-4000-8000-000000000014']] },
  { id: CONTINUUM_IDS.sbbStatus, name: 'SBB Governance Status', dataType: 'enum', values: [['approved', 'c4000000-0000-4000-8000-000000000015'], ['acceptable', 'c4000000-0000-4000-8000-000000000016'], ['prohibited', CONTINUUM_IDS.prohibited]] },
  { id: CONTINUUM_IDS.vendor, name: 'Vendor', dataType: 'string', values: [] },
  { id: CONTINUUM_IDS.version, name: 'Product Version', dataType: 'string', values: [] },
  { id: CONTINUUM_IDS.notes, name: 'Evaluation Notes', dataType: 'text', values: [] },
]

const definition = (property: (typeof PROPERTIES)[number]) => ({
  id: property.id,
  name: property.name,
  dataType: property.dataType,
  scope: 'imported',
  sqlColumnName: property.name.toLowerCase().replace(/ /g, '_'),
  version: 1,
  enumValues: property.values.map(([value, id], index) => enumValue(id!, value!, index)),
})

const MAPPINGS: Record<string, [string, 'mandatory' | 'optional'][]> = {
  [CONTINUUM_IDS.abbType]: [[CONTINUUM_IDS.level, 'mandatory'], [CONTINUUM_IDS.maturity, 'mandatory'], [CONTINUUM_IDS.abbStatus, 'mandatory'], [CONTINUUM_IDS.industry, 'optional']],
  [CONTINUUM_IDS.sbbType]: [[CONTINUUM_IDS.sbbStatus, 'mandatory'], [CONTINUUM_IDS.vendor, 'optional'], [CONTINUUM_IDS.version, 'optional'], [CONTINUUM_IDS.notes, 'optional']],
}

function metatype(id: string) {
  return {
    id,
    name: id === CONTINUUM_IDS.abbType ? 'Architecture Building Block' : 'Solution Building Block',
    abbreviation: id === CONTINUUM_IDS.abbType ? 'ABB' : 'SBB',
    isConnection: false,
    version: 1,
    propertyMappings: (MAPPINGS[id] ?? []).map(([propertyId, necessity], index) => ({
      id: `c5000000-0000-4000-8000-0000000000${String(index).padStart(2, '0')}`,
      propertyDefinition: definition(PROPERTIES.find((property) => property.id === propertyId)!),
      necessity,
      validFrom: '2026-01-01',
      sortOrder: index,
      state: 'active',
    })),
  }
}

/** The continuum model of the fake; a part is set unless the model is incomplete. */
export function continuumModel(incomplete = false) {
  const type = (id: string, name: string) => ({ metatypeId: incomplete ? null : id, metatypeName: incomplete ? null : name })
  return {
    abb: type(CONTINUUM_IDS.abbType, 'Architecture Building Block'),
    sbb: type(CONTINUUM_IDS.sbbType, 'Solution Building Block'),
    refines: type(CONTINUUM_IDS.refinesType, 'Refines'),
    implements: type(CONTINUUM_IDS.implementsType, 'Implements'),
    instanceOf: { metatypeId: null, metatypeName: null },
    conformsTo: { metatypeId: null, metatypeName: null },
    continuumLevel: { propertyDefId: incomplete ? null : CONTINUUM_IDS.level, propertyName: incomplete ? null : 'Continuum Level' },
    industryLevel: { enumValueId: incomplete ? null : LEVEL_IDS.industry, value: incomplete ? null : 'industry' },
    industry: { propertyDefId: incomplete ? null : CONTINUUM_IDS.industry, propertyName: incomplete ? null : 'Industry' },
    governanceStatus: { propertyDefId: incomplete ? null : CONTINUUM_IDS.sbbStatus, propertyName: incomplete ? null : 'SBB Governance Status' },
    prohibitedStatus: { enumValueId: incomplete ? null : CONTINUUM_IDS.prohibited, value: incomplete ? null : 'prohibited' },
    version: 1,
  } as components['schemas']['ContinuumModel']
}

/** A stateful fake of the continuum API: the library answers by the filters of its query. */
export function continuumApi(options: ContinuumApiOptions = {}): typeof fetch {
  const blocks = [...(options.blocks ?? LIBRARY_BLOCKS)]
  const recorded = options.recorded ?? []
  const pageSize = options.pageSize ?? 50
  let nextId = 900
  return async (input, init) => {
    const url = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, 'http://fake')
    const method = (init?.method ?? 'GET').toUpperCase()
    recorded.push({ path: url.pathname + url.search, init })
    const path = url.pathname
    if (path === '/api/v1/me') return json(200, options.me ?? ME_LIBRARY_READER)
    if (path === '/api/v1/metamodel/continuum-model') return json(200, continuumModel(options.incomplete))
    if (path === '/api/v1/metamodel/property-definitions') return json(200, PROPERTIES.map(definition))
    const type = /^\/api\/v1\/metamodel\/metatypes\/([^/]+)$/.exec(path)
    if (type) return json(200, metatype(type[1]!))
    if (path === '/api/v1/continuum/building-blocks' && method === 'GET') {
      if (options.failList) return json(500, { type: 'urn:oea:problem:internal', title: 'Error', status: 500 }, 'application/problem+json')
      const kind = url.searchParams.get('kind')
      const level = url.searchParams.get('level')
      const q = (url.searchParams.get('q') ?? '').toLowerCase()
      const size = Math.min(Number(url.searchParams.get('pageSize') ?? 50), pageSize)
      const start = Number(url.searchParams.get('cursor') ?? 0)
      const wanted = (level === 'none' ? undefined : Object.entries(LEVEL_IDS).find(([, id]) => id === level)?.[0]) as Level | undefined
      const matching = blocks.filter(
        (block) =>
          (!kind || block.kind === kind) &&
          (!q || block.name.toLowerCase().includes(q)) &&
          (level === null || (level === 'none' ? (options.restricted || block.level === undefined) : !options.restricted && block.level === wanted)),
      )
      const items = matching.slice(start, start + size).map((block) => ({
        entityId: block.entityId,
        name: block.name,
        metatype: { id: block.kind === 'abb' ? CONTINUUM_IDS.abbType : CONTINUUM_IDS.sbbType, name: block.kind === 'abb' ? 'Architecture Building Block' : 'Solution Building Block', abbreviation: block.kind.toUpperCase() },
        kind: block.kind,
        level: !options.restricted && block.level ? { id: LEVEL_IDS[block.level], value: block.level } : null,
        levelRestricted: Boolean(options.restricted),
        governanceStatus: !options.restricted && block.kind === 'sbb' ? (block.governanceStatus ?? null) : null,
        governanceStatusRestricted: Boolean(options.restricted) && block.kind === 'sbb',
        refines: block.refines ?? [],
        refinesCount: block.refinesCount ?? block.refines?.length ?? 0,
        sourcePackage: block.sourcePackage ?? null,
        withoutAbbReference: block.withoutAbbReference ?? (block.kind === 'sbb' && (block.implements?.length ?? 0) === 0),
        implements: block.implements ?? [],
        implementsCount: block.implementsCount ?? block.implements?.length ?? 0,
      }))
      return json(200, { items, nextCursor: start + size < matching.length ? String(start + size) : null })
    }
    if (path === '/api/v1/continuum/building-blocks' && method === 'POST') {
      if (options.createAnswer) return json(options.createAnswer.status, options.createAnswer.body, options.createAnswer.status < 300 ? 'application/json' : 'application/problem+json')
      const body = JSON.parse(String(init?.body)) as { kind: 'abb' | 'sbb'; name: string; properties?: { propertyDefId: string; value: string }[]; refinesIds?: number[]; implementsIds?: number[] }
      const value = (id: string) => body.properties?.find((property) => property.propertyDefId === id)?.value
      const errors: { field: string; message: string; code: string }[] = []
      if (body.name.trim() === '') errors.push({ field: 'name', message: 'The name must not be blank.', code: 'REQUIRED' })
      if (body.kind === 'abb' && value(CONTINUUM_IDS.level) === 'industry' && !value(CONTINUUM_IDS.industry)) {
        errors.push({ field: `properties[${CONTINUUM_IDS.industry}]`, message: 'An ABB on the industry level needs a value of Industry.', code: 'INDUSTRY_REQUIRED' })
      }
      ;(body.refinesIds ?? []).forEach((id, index) => {
        if (!blocks.some((block) => block.entityId === id && block.kind === 'abb')) {
          errors.push({ field: `refinesIds[${index}]`, message: 'No active ABB has this ID.', code: 'TARGET_NOT_FOUND' })
        }
      })
      if (errors.length > 0) return json(422, { type: 'urn:oea:problem:validation-failed', title: 'Batch not written', status: 422, errors }, 'application/problem+json')
      const entityId = nextId++
      const refined = (body.refinesIds ?? []).map((id) => blocks.find((block) => block.entityId === id)).filter((block) => block !== undefined)
      blocks.push({
        entityId,
        name: body.name,
        kind: body.kind,
        ...(value(CONTINUUM_IDS.level) ? { level: value(CONTINUUM_IDS.level) as Level } : {}),
        ...(refined.length > 0 ? { refines: refined.map((block) => ({ entityId: block.entityId, name: block.name })) } : {}),
        ...(body.kind === 'sbb' ? { implements: (body.implementsIds ?? []).map((id) => ({ entityId: id, name: blocks.find((block) => block.entityId === id)?.name ?? String(id) })), governanceStatus: value(CONTINUUM_IDS.sbbStatus) } : {}),
      })
      return json(201, { entityId, version: 1, connectionIds: [] })
    }
    return json(404, { type: 'urn:oea:problem:not-found', title: 'Not found', status: 404 }, 'application/problem+json')
  }
}
