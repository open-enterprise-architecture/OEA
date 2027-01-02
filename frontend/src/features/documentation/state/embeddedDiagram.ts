import type { InjectionKey } from 'vue'
import { fetchDiagram } from '../../diagram/api/diagrams'
import { fetchDiagramView, type DiagramView } from '../../diagram/api/diagramView'

// Where an `oea-diagram` block of a chapter gets its diagram (design D4 of us-071-portal-entity-documentation). The work area
// reads `GET /diagrams/{id}` and `GET /views/diagrams/{id}` and draws the canvas with its details; a page provides another
// source: the web portal reads `GET /portal/diagrams/{id}` only, draws the canvas without interaction and links to the page of
// the diagram in the portal.

/** The diagram a block draws: its name, its version and the view. */
export interface EmbeddedDiagram {
  id: string
  name: string
  version: number
  view: DiagramView
}

export interface EmbeddedDiagramSource {
  /** `undefined` for a deleted or unknown diagram */
  load(id: string, fetchFn?: typeof fetch): Promise<EmbeddedDiagram | undefined>
  /** the page that the link "Open diagram" of the block opens */
  route(id: string): string
  /** the canvas selects shapes and opens details; `false` draws it with pan and zoom only */
  interactive: boolean
}

/** The source of the work area. */
export const WORK_AREA_DIAGRAMS: EmbeddedDiagramSource = {
  route: (id) => `/diagrams/${id}`,
  interactive: true,
  async load(id, fetchFn) {
    const [found, view] = await Promise.all([fetchDiagram(id, fetchFn), fetchDiagramView(id, fetchFn)])
    return found && view ? { id: found.id, name: found.name, version: found.version, view } : undefined
  },
}

export const EMBEDDED_DIAGRAMS: InjectionKey<EmbeddedDiagramSource> = Symbol('embedded-diagrams')
