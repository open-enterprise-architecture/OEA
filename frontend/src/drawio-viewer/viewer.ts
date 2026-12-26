import { Graph, ModelXmlSerializer } from '@maxgraph/core'
import DOMPurify from 'dompurify'
import { elementLabel } from './label'
import { frameHeight, messageXml } from './protocol'

// The Draw.io preview, rendered within the instance without the Draw.io service (design D5 of us-078-plantuml-drawio;
// REQ-078 AC6 AC8 AC9, REQ-180 AC2): `@maxgraph/core` draws the `mxGraphModel` the application posts. The page runs in a
// sandboxed frame without `allow-same-origin` under its own content security policy, so a script in a label can neither
// run nor reach the application. As a second line of defence, every label passes DOMPurify before maxGraph puts it into
// the page. Stencil shapes of the draw.io libraries are not built into maxGraph and fall back to a rectangle.

const ownOrigin = new URL(window.location.href).origin
const container = document.getElementById('graph') as HTMLElement
let graph: Graph | undefined

/** The label without script, event handler and unknown markup; plain text stays as it is. */
function cleanLabel(value: string): string {
  return DOMPurify.sanitize(value, { ALLOWED_TAGS: ['b', 'i', 'u', 'em', 'strong', 'br', 'span', 'div', 'p', 'font', 'sub', 'sup', 'ul', 'ol', 'li'], ALLOWED_ATTR: ['style', 'color', 'size', 'face'] })
}

function render(xml: string): number {
  graph?.destroy()
  container.replaceChildren()
  graph = new Graph(container)
  graph.setEnabled(false)
  graph.setHtmlLabels(true)
  const original = graph.convertValueToString.bind(graph)
  graph.convertValueToString = (cell) => cleanLabel(elementLabel(cell.getValue()) ?? original(cell))
  new ModelXmlSerializer(graph.getDataModel()).import(xml)
  const bounds = graph.getGraphBounds()
  const width = Math.ceil(bounds.x + bounds.width + 10)
  const height = Math.ceil(bounds.y + bounds.height + 10)
  container.style.width = `${width}px`
  container.style.height = `${height}px`
  return height
}

window.addEventListener('message', (event: MessageEvent) => {
  if (event.source !== window.parent || event.origin !== ownOrigin) return
  const xml = messageXml(event.data)
  if (xml === undefined) return
  let height = 0
  try {
    height = render(xml)
  } catch {
    height = 0
  }
  const clamped = frameHeight({ height })
  window.parent.postMessage({ height: clamped ?? 0 }, ownOrigin)
})
