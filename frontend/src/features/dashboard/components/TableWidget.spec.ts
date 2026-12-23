import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount } from '@vue/test-utils'
import { describe, expect, it, vi } from 'vitest'
import { defineComponent, h, provide } from 'vue'
import { ENTITY_DETAILS_ENABLED } from '../../../shared/components/EntityName.vue'
import { fetchWidgetData, type WidgetData } from '../api/dashboards'
import { dashboardApi, FILLED_DASHBOARD, ME_READER, TABLE_WIDGET, widgetData } from '../../../test/dashboards'
import type { RecordedRequest } from '../../../test/fetch'
import TableWidget from './TableWidget.vue'

function mountWidget(data: WidgetData | null = widgetData(TABLE_WIDGET), recorded: RecordedRequest[] = []) {
  const fetchFn = dashboardApi({ me: ME_READER, dashboards: [FILLED_DASHBOARD], recorded })
  return mount(TableWidget, { props: { data: data ?? undefined, loadPage: (page: number) => fetchWidgetData(FILLED_DASHBOARD.id, TABLE_WIDGET.id, page, fetchFn) }, global: { plugins: [ui] } })
}

// spec dashboard/widgets "Table widget", "Dashboard data" (US-058)
describe('TableWidget', () => {
  // spec repository/entity-details "Show details on every entity name": the name of a row, and the plain name in the portal
  it('offers "Show details" on the name column and, where the portal turns it off, shows the plain name', async () => {
    const wrapper = mountWidget()
    const rows = wrapper.findAll('[data-testid="widget-row"]')
    expect(rows[0]!.find('[data-testid="entity-name"]').exists()).toBe(true)
    expect(rows[0]!.findAll('td')[1]!.find('[data-testid="entity-name"]').exists()).toBe(false)
    const data = widgetData(TABLE_WIDGET)
    const Host = defineComponent({
      setup() {
        provide(ENTITY_DETAILS_ENABLED, false)
        return () => h(TableWidget, { data, loadPage: async () => ({ ok: true as const, value: data }) })
      },
    })
    const portal = mount(Host, { global: { plugins: [ui] } })
    await flushPromises()
    expect(portal.find('[data-testid="entity-name"]').exists()).toBe(false)
    expect(portal.findAll('[data-testid="widget-row"]')[0]!.text()).toContain('Application 01')
  })

  it('renders cell values as text', () => {
    const data = widgetData(TABLE_WIDGET)
    data.table!.rows[0]!.values.name = '<b>bold</b>'
    const wrapper = mountWidget(data)
    expect(wrapper.find('b').exists()).toBe(false)
    expect(wrapper.findAll('[data-testid="widget-row"]')[0]!.text()).toContain('<b>bold</b>')
  })

  it('shows the message of a widget with an error', () => {
    const wrapper = mountWidget(widgetData({ ...TABLE_WIDGET, id: 'a0000000-0000-4000-8000-000000000003' }))
    expect(wrapper.get('[data-testid="widget-error"]').text()).toContain('Catalog not found')
    expect(wrapper.find('[data-testid="widget-table"]').exists()).toBe(false)
  })

  it('names a saved view that is gone', () => {
    const wrapper = mountWidget({ widgetId: 'w', type: 'table', status: 'error', error: { code: 'view-not-found', message: 'x' } })
    expect(wrapper.get('[data-testid="widget-error"]').text()).toContain('Saved view not found')
  })

  it('says so for a table without rows and for missing data', () => {
    const empty = widgetData(TABLE_WIDGET)
    empty.table!.rows = []
    empty.table!.page.totalElements = 0
    expect(mountWidget(empty).find('[data-testid="widget-no-rows"]').exists()).toBe(true)
    expect(mountWidget(null).find('[data-testid="widget-no-data"]').exists()).toBe(true)
  })

  it('shows no pagination on a single page and one on several', () => {
    const single = widgetData(TABLE_WIDGET)
    single.table!.page = { page: 0, pageSize: 10, totalElements: 10, totalPages: 1 }
    expect(mountWidget(single).find('[data-testid="widget-pagination"]').exists()).toBe(false)
    expect(mountWidget().find('[data-testid="widget-pagination"]').exists()).toBe(true)
  })

  it('reads another page of the widget and keeps the page on a failure', async () => {
    const recorded: RecordedRequest[] = []
    const wrapper = mountWidget(widgetData(TABLE_WIDGET), recorded)
    wrapper.findComponent({ name: 'Pagination' }).vm.$emit('update:page', 5)
    await flushPromises()
    expect(recorded[0]!.path).toBe(`/api/v1/views/dashboards/${FILLED_DASHBOARD.id}/widgets/${TABLE_WIDGET.id}/data?page=4`)
    expect(wrapper.findAll('[data-testid="widget-row"]')).toHaveLength(7)
    expect(wrapper.get('[data-testid="widget-page-info"]').text()).toContain('Page 5 of 5')
    const failing = mount(TableWidget, {
      props: { data: widgetData(TABLE_WIDGET), loadPage: (page: number) => fetchWidgetData('unknown', TABLE_WIDGET.id, page, dashboardApi({ me: ME_READER, dashboards: [] })) },
      global: { plugins: [ui] },
    })
    failing.findComponent({ name: 'Pagination' }).vm.$emit('update:page', 2)
    await flushPromises()
    expect(failing.find('[data-testid="widget-page-failure"]').exists()).toBe(true)
    expect(failing.findAll('[data-testid="widget-row"]')).toHaveLength(10)
  })

  // spec platform/live-views "Dashboard figure" (US-167, design D7): a later page is read again, in the background
  it('reads its later page again, as a background read, when the dashboard data change', async () => {
    const first = widgetData(TABLE_WIDGET)
    const loadPage = vi.fn(async (page: number) => ({ ok: true as const, value: widgetData(TABLE_WIDGET, page) }))
    const wrapper = mount(TableWidget, { props: { data: first, loadPage }, global: { plugins: [ui] } })
    await wrapper.setProps({ data: widgetData(TABLE_WIDGET) })
    // on the first page the data replace the shown ones; no read
    expect(loadPage).not.toHaveBeenCalled()
    const pagination = wrapper.findComponent({ name: 'Pagination' })
    expect(pagination.exists()).toBe(true)
    await pagination.vm.$emit('update:page', 3)
    await flushPromises()
    expect(loadPage).toHaveBeenLastCalledWith(2, false)
    expect(wrapper.emitted('page')?.at(-1)).toEqual([2])
    await wrapper.setProps({ data: widgetData(TABLE_WIDGET) })
    await flushPromises()
    expect(loadPage).toHaveBeenLastCalledWith(2, true)
    expect(wrapper.emitted('page')?.at(-1)).toEqual([2])
  })

  it('keeps the shown page and says nothing when the background read of its page fails', async () => {
    const loadPage = vi
      .fn()
      .mockResolvedValueOnce({ ok: true, value: widgetData(TABLE_WIDGET, 2) })
      .mockResolvedValueOnce({ ok: false, rejection: { status: 500 } })
    const wrapper = mount(TableWidget, { props: { data: widgetData(TABLE_WIDGET), loadPage }, global: { plugins: [ui] } })
    await wrapper.findComponent({ name: 'Pagination' }).vm.$emit('update:page', 3)
    await flushPromises()
    await wrapper.setProps({ data: widgetData(TABLE_WIDGET) })
    await flushPromises()
    expect(wrapper.find('[data-testid="widget-page-failure"]').exists()).toBe(false)
    expect(wrapper.find('[data-testid="widget-table"]').exists()).toBe(true)
  })
})
