import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { nextTick } from 'vue'
import { canvasShowing, endField, endIssue, focusField, holdsSelection, jumpState, registerCanvas, requestField, requestIssue, selectedEntityId } from './jump'
import { clearSelection, selectionState } from './selection'

// design D8 of us-172-message-log: the requests of the jump and the registry of the canvases in view
beforeEach(() => {
  clearSelection()
  jumpState.field = undefined
  jumpState.issue = undefined
  document.body.innerHTML = ''
})
afterEach(() => vi.restoreAllMocks())

describe('requests', () => {
  it('numbers them, and ends only the request it was given', () => {
    const first = requestField({ entityId: 1, field: 'name' })
    const second = requestField({ entityId: 1, field: 'description' })
    expect(second.token).toBeGreaterThan(first.token)
    endField(first.token)
    expect(jumpState.field).toBe(second)
    endField(second.token)
    expect(jumpState.field).toBeUndefined()
    const issue = requestIssue({ solutionId: 's', issueId: 'i' })
    endIssue(issue.token + 1)
    expect(jumpState.issue).toBe(issue)
    endIssue(issue.token)
    expect(jumpState.issue).toBeUndefined()
  })

  it('ends a request of an entity when another subject is selected, so that a late answer takes no focus', async () => {
    selectionState.current = { kind: 'entity', entityId: 5, name: 'A' }
    requestField({ entityId: 5, field: 'name' })
    selectionState.current = { kind: 'entity', entityId: 5, name: 'A renamed' }
    await nextTick()
    expect(jumpState.field).toBeDefined()
    selectionState.current = { kind: 'entity', entityId: 6, name: 'B' }
    await nextTick()
    expect(jumpState.field).toBeUndefined()
  })

  it('keeps a request while the selection is the canvas that shows the entity, and ends it for a diagram', async () => {
    selectionState.current = { kind: 'canvas', owner: 'c', fallback: { kind: 'entity', entityId: 5, name: 'A' } }
    requestField({ entityId: 5, field: 'name' })
    selectionState.current = { kind: 'canvas', owner: 'c', fallback: { kind: 'entity', entityId: 5, name: 'A' } }
    await nextTick()
    expect(jumpState.field).toBeDefined()
    selectionState.current = { kind: 'diagram', id: 'd', name: 'D' }
    await nextTick()
    expect(jumpState.field).toBeUndefined()
  })

  it('knows which entity the selection shows', () => {
    expect(selectedEntityId()).toBeUndefined()
    selectionState.current = { kind: 'entity', entityId: 9, name: 'A' }
    expect(selectedEntityId()).toBe(9)
    expect(holdsSelection({ entityId: 9 })).toBe(true)
    expect(holdsSelection({ entityId: 10 })).toBe(false)
    selectionState.current = { kind: 'entity', deltaId: 'd1', name: 'New', solution: { id: 's', name: 'S' } }
    expect(selectedEntityId()).toBeUndefined()
    expect(holdsSelection({ deltaId: 'd1' })).toBe(true)
    expect(holdsSelection({ deltaId: 'd2' })).toBe(false)
    selectionState.current = { kind: 'canvas', owner: 'c', fallback: { kind: 'entity', entityId: 11, name: 'A' } }
    expect(selectedEntityId()).toBe(11)
    selectionState.current = { kind: 'canvas', owner: 'c', fallback: { kind: 'diagram', id: 'd', name: 'D' } }
    expect(selectedEntityId()).toBeUndefined()
  })
})

describe('the field in a panel', () => {
  function panel(html: string): HTMLElement {
    const root = document.createElement('section')
    root.innerHTML = html
    document.body.appendChild(root)
    return root
  }

  it('puts the cursor in the input of the field', () => {
    const root = panel('<div data-field="a1" tabindex="-1"><label>Owner <input id="in" /></label></div><div data-field="a2"><textarea></textarea></div>')
    expect(focusField(root, 'a1')).toBe('focused')
    expect(document.activeElement?.id).toBe('in')
    expect(focusField(root, 'a2')).toBe('focused')
    expect(document.activeElement?.tagName).toBe('TEXTAREA')
  })

  it('focuses the group itself where the field has no input or lies in a disabled fieldset', () => {
    const root = panel('<fieldset disabled><div data-field="a1" tabindex="-1"><input /></div></fieldset><dl><dd data-field="a2" tabindex="-1">text</dd></dl>')
    expect(focusField(root, 'a1')).toBe('read-only')
    expect(document.activeElement?.getAttribute('data-field')).toBe('a1')
    expect(focusField(root, 'a2')).toBe('read-only')
    expect(document.activeElement?.getAttribute('data-field')).toBe('a2')
  })

  it('reports a field the panel has not', () => {
    const root = panel('<div data-field="a1"><input /></div>')
    expect(focusField(root, 'gone')).toBe('missing')
  })
})

describe('the canvases in view', () => {
  const handle = (id: string, over: Partial<Parameters<typeof registerCanvas>[0]> = {}) => ({ id, inView: () => true, active: () => false, draws: () => true, show: () => true, ...over })

  it('offers the canvas of the active side first, then the one of the other side', () => {
    const off = [registerCanvas(handle('other')), registerCanvas(handle('active', { active: () => true }))]
    expect(canvasShowing(1)?.id).toBe('active')
    off[1]!()
    expect(canvasShowing(1)?.id).toBe('other')
    off[0]!()
    expect(canvasShowing(1)).toBeUndefined()
  })

  it('leaves out a canvas that is not in view or does not draw the entity visibly', () => {
    const off = [
      registerCanvas(handle('hidden', { inView: () => false, active: () => true })),
      registerCanvas(handle('collapsed', { draws: (entityId) => entityId !== 1 })),
    ]
    expect(canvasShowing(1)).toBeUndefined()
    expect(canvasShowing(2)?.id).toBe('collapsed')
    off.forEach((remove) => remove())
  })

  it('does not remove a canvas that took the place of the one unregistering', () => {
    const first = handle('same')
    const second = handle('same', { active: () => true })
    const off = registerCanvas(first)
    const offSecond = registerCanvas(second)
    off()
    expect(canvasShowing(1)).toBe(second)
    offSecond()
  })
})
