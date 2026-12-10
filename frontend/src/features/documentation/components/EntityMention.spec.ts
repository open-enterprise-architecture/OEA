import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount } from '@vue/test-utils'
import { afterEach, describe, expect, it } from 'vitest'
import { PORTAL_ENTITY_LINK } from '../../../shared/components/EntityName.vue'
import { detailsState } from '../../../shared/state/entityDetails'
import type { MentionResolution } from '../../../shared/state/entityMention'
import { testRouter } from '../../../test/router'
import EntityMention from './EntityMention.vue'

// spec portal/portal-entity-documentation "Mentions and rendering in the portal", scenario "Follow a mention" (design D3 of
// us-071-portal-entity-documentation); the behavior without the key is that of us-073-entity-mentions
const RESOLVED: MentionResolution = { status: 'resolved', name: 'PostgreSQL', entityId: 7, deltaId: null }

async function mountMention(resolution: MentionResolution, portal: boolean) {
  const router = testRouter()
  await router.push('/')
  const wrapper = mount(EntityMention, {
    props: { resolution, storedName: 'stored' },
    global: { plugins: [ui, router], provide: portal ? { [PORTAL_ENTITY_LINK as symbol]: true } : {} },
  })
  await flushPromises()
  return { wrapper, router }
}

afterEach(() => {
  detailsState.stack = []
})

describe('EntityMention', () => {
  it('links to the portal view of the entity with the key and opens no details', async () => {
    const { wrapper, router } = await mountMention(RESOLVED, true)
    const link = wrapper.get('a[data-testid="entity-mention"]')
    expect(link.attributes('href')).toBe('/portal/entities/7')
    expect(link.text()).toBe('PostgreSQL')
    await link.trigger('click')
    await flushPromises()
    expect(router.currentRoute.value.path).toBe('/portal/entities/7')
    expect(detailsState.stack).toEqual([])
  })

  it('opens the details of the work area without the key', async () => {
    const { wrapper, router } = await mountMention(RESOLVED, false)
    expect(wrapper.find('a').exists()).toBe(false)
    await wrapper.get('button[data-testid="entity-mention"]').trigger('click')
    expect(detailsState.stack).toMatchObject([{ entityId: 7, name: 'PostgreSQL' }])
    expect(router.currentRoute.value.path).toBe('/')
  })

  it('shows the name of a proposed entity without an entity as text in the portal', async () => {
    const { wrapper } = await mountMention({ status: 'resolved', name: 'Salesforce', entityId: null, deltaId: 'd1' }, true)
    expect(wrapper.find('a, button').exists()).toBe(false)
    expect(wrapper.get('[data-testid="entity-mention-text"]').text()).toBe('Salesforce')
  })

  it.each([
    [{ status: 'deleted' } as MentionResolution, 'entity-mention-deleted', '[deleted]'],
    [{ status: 'pending' } as MentionResolution, 'entity-mention-pending', 'stored'],
  ])('shows %j without an action in the portal', async (resolution, testid, text) => {
    const { wrapper } = await mountMention(resolution, true)
    expect(wrapper.find('a, button').exists()).toBe(false)
    expect(wrapper.get(`[data-testid="${testid}"]`).text()).toBe(text)
  })
})
