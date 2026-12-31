import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, describe, expect, it } from 'vitest'
import { labels } from '../../../i18n/labels'
import AuditEventDetails from './AuditEventDetails.vue'

const mounted: VueWrapper[] = []

const PROPERTY = 'c0a8f1d2-0000-4000-8000-000000000001'

function event(id: number, changes: unknown[] = []) {
  return {
    id,
    chainSeq: id,
    recordHash: 'ab'.repeat(32),
    eventType: 'entity.updated',
    category: 'change',
    severity: 'info',
    outcome: 'success',
    occurredAt: '2026-11-01T10:00:00Z',
    actorType: 'system',
    source: 'API',
    changes,
  }
}

const answer = (body: unknown, status = 200) =>
  new Response(JSON.stringify(body), { status, headers: { 'Content-Type': status < 400 ? 'application/json' : 'application/problem+json' } })

/** A fake whose answers the test settles itself, to finish requests in another order than they started. */
function controlled() {
  const pending = new Map<number, { resolve: (response: Response) => void; reject: (error: Error) => void }>()
  const fetchFn: typeof fetch = (input) => {
    const id = Number(/events\/(\d+)\/changes/.exec(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url)![1])
    return new Promise<Response>((resolve, reject) => pending.set(id, { resolve, reject }))
  }
  return { fetchFn, pending }
}

function show(props: { eventId: number; fetchFn: typeof fetch }) {
  const wrapper = mount(AuditEventDetails, { props: { historyAllowed: false, ...props }, global: { plugins: [ui] }, attachTo: document.body })
  mounted.push(wrapper)
  return wrapper
}

afterEach(() => {
  mounted.splice(0).forEach((wrapper) => wrapper.unmount())
  labels.bundle = {}
})

describe('the details of an audit event', () => {
  it('shows a failure of an earlier event that finishes later neither as failure nor as loading of the current one', async () => {
    const { fetchFn, pending } = controlled()
    const wrapper = show({ eventId: 1, fetchFn })
    await wrapper.setProps({ eventId: 2 })
    pending.get(2)!.resolve(answer(event(2)))
    await flushPromises()
    expect(wrapper.find('[data-testid="audit-details-summary"]').exists()).toBe(true)
    pending.get(1)!.reject(new TypeError('network'))
    await flushPromises()
    expect(wrapper.find('[data-testid="audit-details-failure"]').exists()).toBe(false)
    expect(wrapper.find('[data-testid="audit-details-summary"]').exists()).toBe(true)
  })

  it('drops a rejected answer of an earlier event as well', async () => {
    const { fetchFn, pending } = controlled()
    const wrapper = show({ eventId: 1, fetchFn })
    await wrapper.setProps({ eventId: 2 })
    pending.get(2)!.resolve(answer(event(2)))
    await flushPromises()
    pending.get(1)!.resolve(answer({ type: 'urn:oea:problem:internal-error', title: 'Error', status: 500 }, 500))
    await flushPromises()
    expect(wrapper.find('[data-testid="audit-details-failure"]').exists()).toBe(false)
  })

  it('names the properties and enumeration values by the labels of the person, else as stored', async () => {
    const changes = [
      { propertyName: 'name', isSystemField: true, oldValue: 'a', newValue: 'b', redacted: false, unreadable: false },
      { propertyName: 'is_logical', isSystemField: true, oldValue: 'false', newValue: 'true', redacted: false, unreadable: false },
      { propertyName: 'Tier', propertyDefinitionId: PROPERTY, isSystemField: false, oldValue: 'gold', newValue: 'silver', redacted: false, unreadable: false },
      { propertyName: 'Unknown', propertyDefinitionId: 'c0a8f1d2-0000-4000-8000-000000000002', isSystemField: false, oldValue: 'x', newValue: 'y', redacted: false, unreadable: false },
    ]
    const fetchFn: typeof fetch = async () => answer(event(5, changes))
    const plain = show({ eventId: 5, fetchFn })
    await flushPromises()
    const names = () => plain.findAll('[data-testid="audit-change"]').map((row) => row.find('td').text())
    expect(names()[0]).toContain('Name')
    expect(names()[1]).toContain('Logical element')
    expect(names()[2]).toContain('Tier')
    labels.bundle = { [`property-def.${PROPERTY}.label`]: 'Service tier', [`property-def.${PROPERTY}.value.gold`]: 'Gold plan' }
    await flushPromises()
    expect(names()[2]).toContain('Service tier')
    expect(names()[3]).toContain('Unknown')
    const values = plain.findAll('[data-testid="audit-change"]')[2]!
    expect(values.get('[data-testid="audit-change-old"]').text()).toBe('Gold plan')
    expect(values.get('[data-testid="audit-change-new"]').text()).toBe('silver')
    // a system field keeps its stored values
    expect(plain.findAll('[data-testid="audit-change"]')[1]!.get('[data-testid="audit-change-new"]').text()).toBe('true')
  })

  it('says "Not recorded" for a name without values, not for an empty description of a new entity', async () => {
    const without = (propertyName: string) => ({ propertyName, isSystemField: true, oldValue: null, newValue: null, redacted: false, unreadable: false })
    const wrapper = show({ eventId: 6, fetchFn: async () => answer(event(6, [without('name'), without('description')])) })
    await flushPromises()
    expect(wrapper.findAll('[data-testid="audit-change"]').map((row) => row.attributes('data-kind'))).toEqual(['notRecorded', 'values'])
  })

  it('names the time limit with the text of the audit log', async () => {
    const wrapper = show({
      eventId: 9,
      fetchFn: async () => answer({ type: 'urn:oea:problem:query-timeout', title: 'Timeout', status: 503 }, 503),
    })
    await flushPromises()
    expect(wrapper.get('[data-testid="audit-details-failure"]').text()).toBe('The query took too long. Narrow the period or the filters and try again.')
  })
})
