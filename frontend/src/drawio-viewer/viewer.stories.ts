import type { Meta, StoryObj } from '@storybook/vue3-vite'
import { expect, waitFor } from 'storybook/test'
import { TWO_SHAPES } from '../test/rendering'

// The Draw.io viewer page (design D5 of us-078-plantuml-drawio; REQ-078 AC6 AC9, REQ-180 AC2): the page draws a model without
// the Draw.io service, and a label never runs a script. The story loads the page in a frame of its own origin without a
// sandbox, so that it can look inside; the application frames it sandboxed.
const meta: Meta = { title: 'Components/Draw.io viewer' }
export default meta
type Story = StoryObj<typeof meta>

type Probe = Window & { __pwned?: number }

const cell = (id: string, value: string, style: string, x: number) =>
  `<mxCell id="${id}" value="${value}" style="${style}" vertex="1" parent="1"><mxGeometry x="${x}" y="20" width="120" height="40" as="geometry"/></mxCell>`
const model = (...cells: string[]) => `<mxGraphModel><root><mxCell id="0"/><mxCell id="1" parent="0"/>${cells.join('')}</root></mxGraphModel>`

/** The page in a frame, with the model posted to it; resolves with the height it answers and its window. */
async function show(canvasElement: HTMLElement, xml: string): Promise<{ frame: HTMLIFrameElement; height: number }> {
  const frame = document.createElement('iframe')
  frame.style.cssText = 'width:600px;height:300px;border:1px solid #ccc'
  frame.src = '/drawio-viewer/index.html'
  frame.title = 'Draw.io preview'
  const loaded = new Promise<void>((resolve) => frame.addEventListener('load', () => resolve(), { once: true }))
  canvasElement.append(frame)
  await loaded
  ;(frame.contentWindow as Probe).__pwned = 0
  ;(frame.contentWindow as Probe).alert = () => ((frame.contentWindow as Probe).__pwned = 1)
  const answer = new Promise<number>((resolve) => {
    const listen = (event: MessageEvent) => {
      if (event.source === frame.contentWindow) {
        window.removeEventListener('message', listen)
        resolve((event.data as { height: number }).height)
      }
    }
    window.addEventListener('message', listen)
  })
  frame.contentWindow!.postMessage({ xml }, window.location.origin)
  return { frame, height: await answer }
}

/** Two shapes and an edge are drawn, and the frame reports the height of the diagram. */
export const Preview: Story = {
  render: () => ({ template: '<div />' }),
  play: async ({ canvasElement }) => {
    const { frame, height } = await show(canvasElement, TWO_SHAPES)
    const body = frame.contentDocument!
    await waitFor(() => expect(body.querySelectorAll('svg').length).toBeGreaterThan(0))
    expect(height).toBeGreaterThan(40)
    expect(body.body.textContent).toContain('Alice')
    expect(body.body.textContent).toContain('Bob')
    const svg = body.querySelector('svg')!
    // maxGraph draws a vertex as a rectangle (here with rounded corners for the first) and an edge as paths
    expect(svg.querySelectorAll('rect')).toHaveLength(2)
    expect(svg.querySelectorAll('path[stroke="#6482b9"]').length).toBeGreaterThan(0)
  },
}

/** The payloads of REQ-180 AC2 and REQ-078 AC6 and AC9: the labels render and no script runs. */
export const HtmlLabelsRunNoScript: Story = {
  render: () => ({ template: '<div />' }),
  play: async ({ canvasElement }) => {
    const payloads = [
      '&lt;img src=x onerror=&quot;window.__pwned=1;alert(1)&quot;&gt;',
      '&lt;svg onload=&quot;window.__pwned=1;alert(1)&quot;&gt;&lt;/svg&gt;',
      '&lt;script&gt;window.__pwned=1;alert(1)&lt;/script&gt;',
      '&lt;a href=&quot;javascript:window.__pwned=1&quot;&gt;click&lt;/a&gt;',
      '&lt;iframe srcdoc=&quot;&lt;script&gt;parent.__pwned=1&lt;/script&gt;&quot;&gt;&lt;/iframe&gt;',
    ]
    const xml = model(...payloads.flatMap((value, index) => [cell(`h${index}`, value, 'html=1', 20 + index * 140), cell(`t${index}`, value, 'whiteSpace=wrap', 20 + index * 140)]))
    const { frame } = await show(canvasElement, xml)
    await waitFor(() => expect(frame.contentDocument!.querySelectorAll('svg').length).toBeGreaterThan(0))
    // an event handler would fire within a moment of the label being put into the page
    await new Promise((resolve) => setTimeout(resolve, 500))
    expect((frame.contentWindow as Probe).__pwned).toBe(0)
    const document = frame.contentDocument!
    expect(document.querySelector('script:not([src])')).toBeNull()
    expect(document.querySelector('[onerror], [onload], [onclick]')).toBeNull()
    expect(document.querySelector('iframe, a[href^="javascript"]')).toBeNull()
  },
}

/** A shape stored with custom data (`object`, `UserObject`) shows its `label`, not the node name (REQ-078 AC8). */
export const ShapeWithCustomData: Story = {
  render: () => ({ template: '<div />' }),
  play: async ({ canvasElement }) => {
    const shape = (tag: string, id: string, label: string, x: number) =>
      `<${tag} id="${id}" label="${label}" owner="Kurt"><mxCell style="html=1" vertex="1" parent="1"><mxGeometry x="${x}" y="20" width="140" height="40" as="geometry"/></mxCell></${tag}>`
    const { frame } = await show(canvasElement, model(shape('object', 'o', 'Order desk', 20), shape('UserObject', 'u', 'Billing &lt;b&gt;team&lt;/b&gt;', 200)))
    await waitFor(() => expect(frame.contentDocument!.querySelectorAll('svg').length).toBeGreaterThan(0))
    const text = frame.contentDocument!.body.textContent ?? ''
    expect(text).toContain('Order desk')
    expect(text).toContain('Billing')
    expect(text).not.toContain('UserObject')
    expect(frame.contentDocument!.querySelector('foreignObject b, svg b, div b')).not.toBeNull()
  },
}

/** The payloads of REQ-180 AC2 as the `label` of a shape with custom data: the same sanitizer, no script runs. */
export const LabelOfCustomDataRunsNoScript: Story = {
  render: () => ({ template: '<div />' }),
  play: async ({ canvasElement }) => {
    const payloads = [
      '&lt;img src=x onerror=&quot;window.__pwned=1;alert(1)&quot;&gt;',
      '&lt;svg onload=&quot;window.__pwned=1;alert(1)&quot;&gt;&lt;/svg&gt;',
      '&lt;script&gt;window.__pwned=1;alert(1)&lt;/script&gt;',
      '&lt;a href=&quot;javascript:window.__pwned=1&quot;&gt;click&lt;/a&gt;',
      '&lt;iframe srcdoc=&quot;&lt;script&gt;parent.__pwned=1&lt;/script&gt;&quot;&gt;&lt;/iframe&gt;',
    ]
    const xml = model(
      ...payloads.map(
        (label, index) =>
          `<object id="o${index}" label="${label}"><mxCell style="html=1" vertex="1" parent="1"><mxGeometry x="${20 + index * 140}" y="20" width="120" height="40" as="geometry"/></mxCell></object>`,
      ),
    )
    const { frame } = await show(canvasElement, xml)
    await waitFor(() => expect(frame.contentDocument!.querySelectorAll('svg').length).toBeGreaterThan(0))
    await new Promise((resolve) => setTimeout(resolve, 500))
    expect((frame.contentWindow as Probe).__pwned).toBe(0)
    const document = frame.contentDocument!
    expect(document.querySelector('script:not([src])')).toBeNull()
    expect(document.querySelector('[onerror], [onload], [onclick]')).toBeNull()
    expect(document.querySelector('iframe, a[href^="javascript"]')).toBeNull()
  },
}

/** A deleted name: the span with red text and a line through it passes the sanitizer, so that the state shows in the preview. */
export const DeletedNameIsMarked: Story = {
  render: () => ({ template: '<div />' }),
  play: async ({ canvasElement }) => {
    const label = 'Old &lt;span style=&quot;color:#b91c1c;text-decoration:line-through&quot;&gt;CRM-System&lt;/span&gt;'
    const xml = model(`<object id="d" label="${label}"><mxCell style="html=1" vertex="1" parent="1"><mxGeometry x="20" y="20" width="200" height="40" as="geometry"/></mxCell></object>`)
    const { frame } = await show(canvasElement, xml)
    await waitFor(() => expect(frame.contentDocument!.querySelectorAll('svg').length).toBeGreaterThan(0))
    const span = await waitFor(() => {
      const found = [...frame.contentDocument!.querySelectorAll('span')].find((element) => element.textContent === 'CRM-System')
      expect(found).toBeDefined()
      return found!
    })
    const style = frame.contentWindow!.getComputedStyle(span)
    expect(style.textDecorationLine).toBe('line-through')
    expect(style.color).toBe('rgb(185, 28, 28)')
  },
}

/** A message from a window other than the parent is ignored: nothing is drawn. */
export const IgnoresOtherSenders: Story = {
  render: () => ({ template: '<div />' }),
  play: async ({ canvasElement }) => {
    const frame = document.createElement('iframe')
    frame.src = '/drawio-viewer/index.html'
    frame.title = 'Draw.io preview'
    const loaded = new Promise<void>((resolve) => frame.addEventListener('load', () => resolve(), { once: true }))
    canvasElement.append(frame)
    await loaded
    // the sender of this event is the application window itself, which is the parent: a frame of its own is not
    const other = document.createElement('iframe')
    other.title = 'Another window'
    canvasElement.append(other)
    frame.contentWindow!.dispatchEvent(new MessageEvent('message', { data: { xml: TWO_SHAPES }, origin: window.location.origin, source: other.contentWindow }))
    await new Promise((resolve) => setTimeout(resolve, 300))
    expect(frame.contentDocument!.querySelectorAll('svg').length).toBe(0)
  },
}
