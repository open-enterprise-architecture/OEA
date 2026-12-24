import { describe, expect, it } from 'vitest'
import { diagramView, METATYPE_COMPONENT, METATYPE_OUTSIDER, METATYPE_PROCESS } from '../../../test/diagrams'
import { filterStencils, stencilGroups } from './stencils'

// spec diagram/stencil-list "Stencil list beside the canvas" (US-171, design D2 of us-171-stencil-list)
/** the diagram of a notation other than `bpmn2` */
function generic() {
  const view = diagramView()
  return { ...view, viewpoint: { ...view.viewpoint, notation: 'generic' as const } }
}

describe('the stencil types of a view', () => {
  it('lists the types the viewpoint allows, not the others', () => {
    const view = diagramView()
    const types = stencilGroups(view).flatMap((group) => group.types)
    expect(types.map((type) => type.id)).toEqual(view.viewpoint.allowedMetatypes.map((type) => type.id))
    expect(types.map((type) => type.id)).not.toContain(METATYPE_OUTSIDER)
  })

  it('carries the abbreviation and the visual hint of the mapping, and no symbol outside BPMN', () => {
    const view = generic()
    const [component] = stencilGroups(view)[0]!.types.filter((type) => type.id === METATYPE_COMPONENT)
    expect(component).toMatchObject({ name: 'Application Component', abbreviation: 'AC' })
    expect(component!.hint).toBeTruthy()
    expect(component!.symbol).toBeUndefined()
    // a notation other than BPMN has one group without a heading
    expect(stencilGroups(view)).toHaveLength(1)
    expect(stencilGroups(view)[0]!.id).toBeUndefined()
  })

  it('has no group for a viewpoint without types', () => {
    const view = diagramView()
    view.viewpoint = { ...view.viewpoint, allowedMetatypes: [] }
    expect(stencilGroups(view)).toEqual([])
  })
})

describe('the search of the list', () => {
  const groups = stencilGroups(generic())
  const names = (text: string) => filterStencils(groups, text).flatMap((group) => group.types.map((type) => type.name))

  it.each([
    ['', ['Application Component', 'Business Process']],
    ['   ', ['Application Component', 'Business Process']],
    ['PROC', ['Business Process']],
    ['  process  ', ['Business Process']],
    ['ion comp', ['Application Component']],
    ['s', ['Business Process']],
    ['xyz', []],
  ])('keeps for %j the types %j', (text, expected) => {
    expect(names(text).filter((name) => ['Application Component', 'Business Process'].includes(name))).toEqual(expected)
  })

  it('drops a group without a match', () => {
    expect(filterStencils(groups, 'xyz')).toEqual([])
    expect(METATYPE_PROCESS).toBeTruthy()
  })
})
