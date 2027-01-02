import { fetchPortalDiagramView } from '../api/portal'
import type { EmbeddedDiagramSource } from '../../documentation/state/embeddedDiagram'

/**
 * The source of the OEA diagrams embedded in the documentation of the portal (design D4 of us-071-portal-entity-documentation):
 * `GET /portal/diagrams/{id}` is the only read, name and version come from the view, the canvas has pan and zoom only and the block
 * links to the page of the diagram in the portal (US-187).
 */
export const PORTAL_DIAGRAMS: EmbeddedDiagramSource = {
  route: (id) => `/portal/diagrams/${id}`,
  interactive: false,
  async load(id, fetchFn) {
    const view = await fetchPortalDiagramView(id, fetchFn)
    return view ? { id: view.diagram.id, name: view.diagram.name, version: view.diagram.version, view } : undefined
  },
}
