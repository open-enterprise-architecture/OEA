// A small world of one solution for the specs of the merge of kept changes (US-169): entities of the baseline, deltas with versions and
// the person who set each attribute, and the answers of the endpoints the merge uses. Plain data, so a spec can say what "Kurt saved
// meanwhile" means by calling `kurtSets`.
import type { SolutionDelta } from '../features/solution/api/solutions'

export const SOLUTION = '5d000000-0000-4000-8000-0000000000a1'
export const MICHAEL = { id: 7, name: 'Michael Moser' }
export const KURT = { id: 3, name: 'Kurt Keller' }
export const OWNER = '7b000000-0000-4000-8000-000000000001'
export const COST = '7b000000-0000-4000-8000-000000000006'
export const APPLICATION = '6a000000-0000-4000-8000-000000000001'

interface WEntity {
  name: string
  description: string
  props: Record<string, { value: string; redacted?: boolean }>
}
interface WDelta {
  id: string
  type: 'new' | 'modified' | 'retiring'
  entityId: number | null
  name: string
  description: string
  metatypeId: string
  version: number
  createdBy: { id: number; name: string }
  // the attributes of the delta and who set each
  fields: Record<string, { before?: string; after: string; by: { id: number; name: string }; redacted?: boolean }>
}

export class World {
  status: 'draft' | 'implemented' | 'archived' = 'draft'
  entities: Record<number, WEntity> = {
    102: { name: 'SAP ERP', description: 'Old', props: { [OWNER]: { value: 'IT' }, [COST]: { value: '5', redacted: false } } },
    103: { name: 'Billing', description: 'Billing system', props: { [OWNER]: { value: 'Finance' } } },
    104: { name: 'CRM-Legacy', description: 'Old CRM', props: { [OWNER]: { value: 'Sales' } } },
  }
  deltas: Record<string, WDelta> = {}
  /** the requests seen, as `METHOD path` */
  seen: string[] = []
  headers: Record<string, string>[] = []
  bodies: unknown[] = []
  /** requests to this part of a path fail like a lost network */
  down: string[] = []
  /** answers to a request with a fixed response, e.g. 502 */
  force: { part: string; method?: string; status: number; problem?: string; times?: number; errors?: unknown[] }[] = []
  /** the next n writes of deltas answer 412 (another person saved in between) */
  stale = 0
  /** permissions `/me` answers with */
  permissions = ['entity:read', 'solution:write']
  private next = 1

  entity(id: number): WEntity {
    return this.entities[id]!
  }

  add(delta: Partial<WDelta> & Pick<WDelta, 'type' | 'name'>): WDelta {
    const id = delta.id ?? `ae000000-0000-4000-8000-${String(this.next++).padStart(12, '0')}`
    const made: WDelta = { entityId: null, description: '', metatypeId: APPLICATION, version: 1, createdBy: KURT, fields: {}, ...delta, id }
    this.deltas[id] = made
    return made
  }

  /** Kurt changes an attribute of a delta: the version grows. */
  kurtSets(deltaId: string, key: string, value: string, by = KURT) {
    const delta = this.deltas[deltaId]!
    delta.fields[key] = { before: delta.fields[key]?.before, after: value, by }
    delta.version++
  }

  json(delta: WDelta): SolutionDelta {
    const entries = Object.entries(delta.fields)
    const text = (v: string) => ({ valueText: v })
    return {
      version: delta.version,
      id: delta.id,
      deltaType: delta.type,
      entityId: delta.entityId,
      name: delta.type === 'new' ? (delta.fields.name?.after ?? delta.name) : delta.name,
      metatypeId: delta.metatypeId,
      metatypeName: 'Application',
      description: delta.type === 'new' ? (delta.fields.description?.after ?? delta.description) : null,
      properties:
        delta.type === 'new'
          ? entries
              .filter(([key]) => key !== 'name' && key !== 'description')
              .map(([key, f]) => ({ redacted: f.redacted ?? false, propertyDefId: key, propertyName: key, dataType: 'string', ...(f.redacted ? {} : text(f.after)) }))
          : [],
      changes:
        delta.type === 'modified'
          ? entries.map(([key, f]) => ({
              field: key === 'name' || key === 'description' ? key : 'property',
              propertyDefId: key === 'name' || key === 'description' ? null : key,
              propertyName: null,
              dataType: null,
              redacted: f.redacted ?? false,
              before: f.before === undefined ? null : text(f.before),
              after: f.redacted ? null : text(f.after),
              lastEditedBy: f.by,
            }))
          : [],
      conflicts: [],
      createdAt: '2026-12-01T10:00:00Z',
      createdBy: delta.createdBy,
      updatedAt: null,
      entityDeleted: false,
      documentsInOtherSolutions: 0,
      lastEditedBy: delta.createdBy,
      fieldEditors:
        delta.type === 'new'
          ? entries.map(([key, f]) => ({ field: key === 'name' || key === 'description' ? key : 'property', propertyDefId: key === 'name' || key === 'description' ? null : key, lastEditedBy: f.by }))
          : [],
    } as unknown as SolutionDelta
  }

  /** The `fetch` of the specs. `by` is the person who writes. */
  fetch = async (input: RequestInfo | URL, init?: RequestInit): Promise<Response> => {
    const url = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, 'http://localhost')
    const method = (init?.method ?? 'GET').toUpperCase()
    const path = url.pathname.replace('/api/v1', '')
    this.seen.push(`${method} ${path}`)
    this.headers.push(Object.fromEntries(new Headers(init?.headers).entries()))
    const body = init?.body ? JSON.parse(String(init.body)) : undefined
    this.bodies.push(body)
    if (this.down.some((part) => path.includes(part))) throw new TypeError('network')
    const forced = this.force.find((entry) => path.includes(entry.part) && (!entry.method || entry.method === method) && (entry.times ?? 1) > 0)
    if (forced) {
      forced.times = (forced.times ?? 1) - 1
      return this.problem(forced.status, forced.problem, forced.errors)
    }
    const reply = (status: number, value?: unknown, extra: Record<string, string> = {}) =>
      new Response(value === undefined ? null : JSON.stringify(value), { status, headers: { 'Content-Type': 'application/json', ...extra } })
    if (path === '/me') return reply(200, { principal: { principalType: 'person', id: MICHAEL.id, displayName: MICHAEL.name }, permissions: this.permissions.map((permission) => ({ permission })), csrfToken: 'x' })
    if (path === '/me/offline-key') return reply(200, { keyId: 'aaaaaaaaaaaaaaaa', key: btoa(String.fromCharCode(...new Uint8Array(32).fill(1))).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '') })
    if (path === `/solutions/${SOLUTION}`) return reply(200, { id: SOLUTION, name: 'CRM Replacement', status: this.status, openIssueCount: 0 })
    const entity = new RegExp(`^/solutions/${SOLUTION}/landscape/(\\d+)$`).exec(path)
    if (entity) {
      const found = this.entities[Number(entity[1])]
      if (!found) return this.problem(404)
      return reply(200, {
        id: Number(entity[1]), name: found.name, description: found.description, metatypeId: APPLICATION, metatypeName: 'Application', lifecycle: 'active', version: 1,
        properties: Object.entries(found.props).map(([propertyDefId, v]) => ({ redacted: v.redacted ?? false, propertyDefId, propertyName: propertyDefId, dataType: 'string', ...(v.redacted ? {} : { valueText: v.value }) })),
      })
    }
    const one = new RegExp(`^/solutions/${SOLUTION}/deltas/([^/]+)$`).exec(path)
    if (one && method === 'GET') {
      const delta = this.deltas[one[1]!]
      return delta ? reply(200, this.json(delta), { ETag: `"${delta.version}"` }) : this.problem(404)
    }
    if (one && (method === 'PUT' || method === 'DELETE')) {
      const delta = this.deltas[one[1]!]
      if (!delta) return this.problem(404)
      const sent = Number((new Headers(init?.headers).get('If-Match') ?? '').replaceAll('"', ''))
      if (this.stale > 0) {
        this.stale--
        delta.version++
        return this.problem(412, 'stale-version')
      }
      if (sent !== delta.version) return this.problem(412, 'stale-version')
      if (method === 'DELETE') {
        delete this.deltas[delta.id]
        return reply(204)
      }
      if (delta.type === 'new') {
        // the content is replaced
        delta.fields = {}
        delta.fields.name = { after: body.name, by: MICHAEL }
        if (body.description) delta.fields.description = { after: body.description, by: MICHAEL }
        for (const p of body.properties ?? []) delta.fields[p.propertyDefId] = { after: p.value, by: MICHAEL }
      } else {
        const entity = delta.entityId === null ? undefined : this.entities[delta.entityId]
        const set = (key: string, after: string, before: string | undefined) => (delta.fields[key] = { before: delta.fields[key]?.before ?? before, after, by: MICHAEL })
        if (body.name !== undefined) set('name', body.name, entity?.name)
        if (body.description !== undefined) set('description', body.description, entity?.description)
        for (const p of body.properties ?? []) set(p.propertyDefId, p.value, entity?.props[p.propertyDefId]?.value)
      }
      delta.version++
      return reply(200, this.json(delta), { ETag: `"${delta.version}"` })
    }
    if (path === `/solutions/${SOLUTION}/deltas` && method === 'POST') {
      const existing = Object.values(this.deltas).find((d) => (body.entityId !== undefined && d.entityId === body.entityId) || (body.deltaType === 'new' && d.type === 'new' && d.name.toLowerCase() === String(body.name).toLowerCase() && d.metatypeId === body.metatypeId))
      if (existing) return this.problem(422, 'validation-failed', [{ field: 'name', message: 'A delta exists already.', code: 'DELTA_EXISTS' }], existing.id)
      const type = body.deltaType as WDelta['type']
      const delta = this.add({ type, name: body.name ?? this.entities[body.entityId]?.name ?? '', entityId: body.entityId ?? null, metatypeId: body.metatypeId ?? APPLICATION, createdBy: MICHAEL })
      if (type === 'new') {
        delta.fields.name = { after: body.name, by: MICHAEL }
        if (body.description) delta.fields.description = { after: body.description, by: MICHAEL }
        for (const p of body.properties ?? []) delta.fields[p.propertyDefId] = { after: p.value, by: MICHAEL }
      } else if (type === 'modified') {
        const entity = this.entities[body.entityId]!
        if (body.name !== undefined) delta.fields.name = { before: entity.name, after: body.name, by: MICHAEL }
        if (body.description !== undefined) delta.fields.description = { before: entity.description, after: body.description, by: MICHAEL }
        for (const p of body.properties ?? []) delta.fields[p.propertyDefId] = { before: entity.props[p.propertyDefId]?.value, after: p.value, by: MICHAEL }
      }
      return reply(201, this.json(delta), { ETag: `"${delta.version}"` })
    }
    return this.problem(404)
  }

  private problem(status: number, type?: string, errors?: unknown[], deltaId?: string): Response {
    return new Response(JSON.stringify({ type: type ? `urn:oea:problem:${type}` : 'about:blank', status, errors, deltaId }), { status, headers: { 'Content-Type': 'application/problem+json' } })
  }

  /** A gateway answer: no problem type. */
  gateway(status: number): Response {
    return new Response('<html>Bad gateway</html>', { status, headers: { 'Content-Type': 'text/html' } })
  }
}

export function world(): World {
  return new World()
}
