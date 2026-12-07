import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { renderingApi, renderingProblem, SVG } from '../../../test/rendering'
import type { RecordedRequest } from '../../../test/fetch'
import PlantumlBlock from './PlantumlBlock.vue'

// spec repository/documentation-rendering "PlantUML diagrams" (design D4 of us-078-plantuml-drawio; REQ-180 AC5)
const mounted: VueWrapper[] = []
const SOURCE = '@startuml\nAlice -> Bob: hi\n@enduml'

function block(props: { source?: string; fetchFn: typeof fetch; debounce?: number }) {
  const wrapper = mount(PlantumlBlock, { props: { source: SOURCE, ...props }, global: { plugins: [ui] }, attachTo: document.body })
  mounted.push(wrapper)
  return wrapper
}

const renders = (recorded: RecordedRequest[]) => recorded.filter((request) => request.path === '/api/v1/rendering/plantuml')

afterEach(() => {
  vi.useRealTimers()
  mounted.splice(0).forEach((wrapper) => wrapper.unmount())
  document.body.innerHTML = ''
})

describe('PlantumlBlock', () => {
  it('shows the code with a warning and sends no rendering request without a server', async () => {
    const recorded: RecordedRequest[] = []
    const wrapper = block({ fetchFn: renderingApi({ recorded, plantuml: false }) })
    await flushPromises()
    expect(wrapper.get('[data-testid="plantuml-reason"]').text()).toBe('PlantUML rendering is not configured')
    expect(wrapper.get('[data-testid="plantuml-fallback"] pre code').text()).toBe(SOURCE)
    expect(wrapper.find('[data-testid="plantuml-svg"]').exists()).toBe(false)
    expect(renders(recorded)).toHaveLength(0)
  })

  it('renders the SVG of the server and posts the source', async () => {
    const recorded: RecordedRequest[] = []
    const wrapper = block({ fetchFn: renderingApi({ recorded, plantuml: true }) })
    await flushPromises()
    expect(wrapper.get('[data-testid="plantuml-svg"] svg text').text()).toBe('Alice')
    expect(renders(recorded)).toHaveLength(1)
    expect(JSON.parse(String(renders(recorded)[0]!.init!.body))).toEqual({ source: SOURCE })
  })

  it('removes script, foreignObject, event handlers and external references from the SVG', async () => {
    const hostile =
      '<svg xmlns="http://www.w3.org/2000/svg" xmlns:xlink="http://www.w3.org/1999/xlink" onload="alert(1)">' +
      '<script>alert(1)</script><foreignObject><div>x</div></foreignObject>' +
      '<a href="https://evil.example/x"><text onclick="alert(2)">link</text></a>' +
      '<image href="https://evil.example/i.png" xlink:href="https://evil.example/i.png"/>' +
      '<rect id="r" style="fill:url(https://evil.example/f)" width="1" height="1"/>' +
      '<a xlink:href="#r"><text>frag</text></a></svg>'
    const wrapper = block({ fetchFn: renderingApi({ plantuml: true, render: () => new Response(hostile, { status: 200, headers: { 'Content-Type': 'image/svg+xml' } }) }) })
    await flushPromises()
    const shown = wrapper.get('[data-testid="plantuml-svg"]')
    expect(shown.find('script, foreignObject').exists()).toBe(false)
    expect(shown.html()).not.toMatch(/onload|onclick|evil\.example/)
    expect(shown.findAll('a').map((link) => link.attributes('href') ?? link.attributes('xlink:href') ?? null)).toEqual([null, '#r'])
    expect(shown.get('text').text()).toBe('link')
  })

  it.each([
    ['timeout', 502, 'rendering-failed', 'The PlantUML server did not answer in time.'],
    ['unreachable', 502, 'rendering-failed', 'The PlantUML server is not reachable.'],
    ['address-not-allowed', 502, 'rendering-failed', 'The PlantUML server is not allowed to be reached at its address.'],
    ['include', 422, 'validation-failed', 'The source holds an include or import directive, which is not allowed.'],
  ])('shows the code with the reason %s', async (reason, status, type, text) => {
    const wrapper = block({
      fetchFn: renderingApi({ plantuml: true, render: () => renderingProblem(status, type, status === 502 ? reason : undefined) }),
    })
    await flushPromises()
    expect(wrapper.get('[data-testid="plantuml-reason"]').text()).toBe(text)
    expect(wrapper.get('[data-testid="plantuml-fallback"] pre code').text()).toBe(SOURCE)
  })

  it('shows the code when the answer is no SVG', async () => {
    const wrapper = block({ fetchFn: renderingApi({ plantuml: true, render: () => new Response('<html/>', { status: 200, headers: { 'Content-Type': 'image/svg+xml' } }) }) })
    await flushPromises()
    expect(wrapper.find('[data-testid="plantuml-svg"]').exists()).toBe(false)
    expect(wrapper.get('[data-testid="plantuml-reason"]').text()).toBe('The PlantUML server could not render the source.')
  })

  describe('in the editor preview', () => {
    beforeEach(() => {
      vi.useFakeTimers()
    })

    it('sends nothing at 799 ms and one request at 800 ms', async () => {
      const recorded: RecordedRequest[] = []
      block({ fetchFn: renderingApi({ recorded, plantuml: true }), debounce: 800 })
      await vi.advanceTimersByTimeAsync(799)
      expect(renders(recorded)).toHaveLength(0)
      await vi.advanceTimersByTimeAsync(1)
      expect(renders(recorded)).toHaveLength(1)
    })

    it('restarts the wait with a change and aborts the previous request', async () => {
      const recorded: RecordedRequest[] = []
      const signals: AbortSignal[] = []
      const wrapper = block({
        fetchFn: renderingApi({
          recorded,
          plantuml: true,
          render: (_source, signal) => {
            signals.push(signal!)
            return new Promise<Response>(() => {})
          },
        }),
        debounce: 800,
      })
      await vi.advanceTimersByTimeAsync(800)
      expect(signals).toHaveLength(1)
      expect(signals[0]!.aborted).toBe(false)
      await wrapper.setProps({ source: '@startuml\nA -> C\n@enduml' })
      expect(signals[0]!.aborted).toBe(true)
      await vi.advanceTimersByTimeAsync(799)
      expect(renders(recorded)).toHaveLength(1)
      await vi.advanceTimersByTimeAsync(1)
      expect(renders(recorded)).toHaveLength(2)
      expect(JSON.parse(String(renders(recorded)[1]!.init!.body)).source).toContain('A -> C')
    })
  })

  it('renders at once without a debounce', async () => {
    const recorded: RecordedRequest[] = []
    block({ fetchFn: renderingApi({ recorded, plantuml: true }) })
    await flushPromises()
    expect(renders(recorded)).toHaveLength(1)
    expect(SVG).toContain('Alice')
  })
})
