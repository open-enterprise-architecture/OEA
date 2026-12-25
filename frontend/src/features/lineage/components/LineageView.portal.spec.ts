import ui from '@nuxt/ui/vue-plugin'
import { enableAutoUnmount, flushPromises, mount } from '@vue/test-utils'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { provide, defineComponent, h } from 'vue'
import { DWH, entityViewApi, lineageChain, ME_DETAILS_ARCHITECT, SAP } from '../../../test/entityDetails'
import { testRouter } from '../../../test/router'
import { PORTAL_ENTITY_LINK } from '../../../shared/components/EntityName.vue'
import { session } from '../../../shared/state/session'
import type { LineageLoader } from '../api/lineage'
import LineageView from './LineageView.vue'

// design D4 of us-071-portal-entity-lineage-history: the injected loader and the portal mode of the lineage view
enableAutoUnmount(afterEach)

type ViewProps = InstanceType<typeof LineageView>['$props']

async function mountView(props: ViewProps, portalLinks: boolean) {
  const router = testRouter()
  const Host = defineComponent({
    setup() {
      provide(PORTAL_ENTITY_LINK, portalLinks)
      return () => h(LineageView, props)
    },
  })
  const wrapper = mount(Host, { global: { plugins: [ui, router] }, attachTo: document.body })
  await flushPromises()
  await flushPromises()
  return { wrapper, router }
}

describe('LineageView with a loader and the portal flag', () => {
  it('calls the injected loader instead of the work-area query', async () => {
    const loader = vi.fn<LineageLoader>(async () => ({ ok: true as const, value: lineageChain() }))
    const fetchFn = vi.fn(entityViewApi())
    await mountView({ start: SAP, direction: 'upstream', depth: 7, loader, portal: true, fetchFn }, true)
    expect(loader).toHaveBeenCalledWith(SAP, 'upstream', 7)
    expect(fetchFn).not.toHaveBeenCalled()
    expect(document.querySelector(`[data-testid="lineage-node-${DWH}"]`)).not.toBeNull()
  })

  it('draws a node box as no control with the portal flag, its name as the control, and as a button without it', async () => {
    const loader: LineageLoader = async () => ({ ok: true, value: lineageChain() })
    await mountView({ start: SAP, direction: 'both', depth: 50, loader, portal: true }, true)
    const portal = document.querySelector(`[data-testid="lineage-node-${DWH}"]`)!
    expect(portal.getAttribute('role')).toBeNull()
    expect(portal.getAttribute('tabindex')).toBeNull()
    expect(portal.querySelector('a')).toBeNull()
    expect(portal.querySelector('[data-testid="entity-name"]')!.getAttribute('role')).toBe('button')
    document.body.innerHTML = ''
    await mountView({ start: SAP, direction: 'both', depth: 50, loader }, false)
    const work = document.querySelector(`[data-testid="lineage-node-${DWH}"]`)!
    expect(work.getAttribute('role')).toBe('button')
    expect(work.getAttribute('tabindex')).toBe('0')
  })

  it('leaves the "Configure" link out with the portal flag, also for a reader who may configure', async () => {
    session.me = ME_DETAILS_ARCHITECT as never
    const loader: LineageLoader = async () => ({
      ok: false,
      rejection: { status: 422, title: 'x', invalidFields: ['lineageModel'], errors: [{ field: 'lineageModel', code: 'LINEAGE_MODEL_INCOMPLETE', message: 'x' }] },
    } as never)
    await mountView({ start: SAP, direction: 'both', depth: 50, loader, portal: true }, true)
    expect(document.querySelector('[data-testid="lineage-incomplete"]')!.textContent).toContain('The data lineage is not configured')
    expect(document.querySelector('[data-testid="lineage-configure"]')).toBeNull()
    document.body.innerHTML = ''
    await mountView({ start: SAP, direction: 'both', depth: 50, loader }, false)
    expect(document.querySelector('[data-testid="lineage-configure"]')).not.toBeNull()
    expect(document.querySelector('[data-testid="lineage-incomplete"]')!.textContent).toContain('The lineage model is incomplete')
    session.me = undefined
  })
})
