import type { DiagramView } from '../api/diagramView'
import { bpmnSymbol, PALETTE_GROUPS, paletteGroup, type BpmnSymbol, type PaletteGroup } from './bpmnSymbols'
import { abbreviation, isBpmnView, notationElementOf, visualHint } from './canvasModel'

// The types of the stencil list (US-171, design D2 of us-171-stencil-list): every element type the viewpoint allows with its symbol, in a
// `bpmn2` diagram in the groups of the notation, and the search of the list. Pure functions.

export interface StencilType {
  id: string
  name: string
  abbreviation: string
  /** the visual hint of the mapping, the color of a box without a symbol */
  hint?: string
  /** the BPMN symbol of the notation element, in a diagram of the notation `bpmn2` */
  symbol?: BpmnSymbol
}

export interface StencilGroup {
  /** the group of a `bpmn2` diagram; `undefined` for the single group of every other notation */
  id?: PaletteGroup
  types: StencilType[]
}

/** The stencils of a view, in the order of the viewpoint; in a `bpmn2` diagram grouped, empty groups left out. */
export function stencilGroups(view: DiagramView): StencilGroup[] {
  const types = view.viewpoint.allowedMetatypes.map<StencilType>((type) => ({
    id: type.id,
    name: type.name,
    abbreviation: abbreviation(view, type.id) ?? '',
    hint: visualHint(view, type.id),
    symbol: bpmnSymbol(view.viewpoint.notation, notationElementOf(view, type.id)),
  }))
  if (!isBpmnView(view)) {
    return types.length > 0 ? [{ types }] : []
  }
  const grouped = new Map<PaletteGroup, StencilType[]>()
  for (const type of types) {
    const group = paletteGroup(notationElementOf(view, type.id))
    grouped.set(group, [...(grouped.get(group) ?? []), type])
  }
  return PALETTE_GROUPS.filter((group) => grouped.has(group)).map((group) => ({ id: group, types: grouped.get(group)! }))
}

/** The types whose name contains the text, ignoring case and spaces around it; groups without a match are left out. */
export function filterStencils(groups: StencilGroup[], text: string): StencilGroup[] {
  const needle = text.trim().toLocaleLowerCase()
  if (needle === '') return groups
  return groups
    .map((group) => ({ ...group, types: group.types.filter((type) => type.name.toLocaleLowerCase().includes(needle)) }))
    .filter((group) => group.types.length > 0)
}
