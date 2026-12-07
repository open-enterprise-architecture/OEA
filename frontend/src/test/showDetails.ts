import { expect, userEvent, within } from 'storybook/test'
import { detailsState } from '../shared/state/entityDetails'
import { sapDetails, solutionDetails } from './entityDetails'

// The play step of the lists (us-066-lineage-view D2): a real right click on an entity name opens the menu, "Show details"
// opens the details modal. The fake backend answers the details of any entity with the name that was clicked.

/** A fetch that answers the details of every entity, and of every entity in a solution, with this name. */
function detailsOf(name: string): typeof fetch {
  return (async (input: RequestInfo | URL) => {
    const url = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, 'http://localhost')
    // no documentation and no offered collection, so the tab "Documentation" stays hidden (us-071-entity-documentation)
    if (/^\/api\/v1\/entities\/\d+\/documentation$/.test(url.pathname)) {
      return new Response(JSON.stringify({ documents: [], offered: [] }), { status: 200, headers: { 'Content-Type': 'application/json' } })
    }
    // the same in the state of a solution (us-071-solution-documentation)
    if (/^\/api\/v1\/solutions\/[^/]+\/entity-documentation$/.test(url.pathname)) {
      return new Response(JSON.stringify({ entityId: null, deltaId: null, readOnly: false, readOnlyReason: null, documents: [], offered: [] }), {
        status: 200,
        headers: { 'Content-Type': 'application/json' },
      })
    }
    const found = /^\/api\/v1\/entities\/(\d+)\/details$/.exec(url.pathname)
    const body = found ? sapDetails({ id: Number(found[1]), name, connectionCounts: [], diagramCount: 0 }) : solutionDetails({ name, connectionCounts: [], diagramCount: 0 })
    return new Response(JSON.stringify(body), { status: 200, headers: { 'Content-Type': 'application/json' } })
  }) as typeof fetch
}

/** Right-clicks the entity name `name` below `container`, chooses "Show details" and expects the modal of that entity. */
export async function showDetails(container: HTMLElement, name: string, index = 0): Promise<HTMLElement> {
  detailsState.fetchFn = detailsOf(name)
  const names = [...container.querySelectorAll<HTMLElement>('[data-testid="entity-name"]')].filter((element) => element.textContent?.trim() === name)
  await expect(names.length).toBeGreaterThan(index)
  await userEvent.pointer({ keys: '[MouseRight]', target: names[index]! })
  const body = within(container.ownerDocument.body)
  await userEvent.click(await body.findByRole('menuitem', { name: 'Show details' }))
  const dialog = await body.findByRole('dialog')
  await expect(await within(dialog).findByText(name, { selector: 'h2, [data-slot="title"]' })).toBeInTheDocument()
  await expect(await within(dialog).findByTestId('details-metatype')).toBeInTheDocument()
  return dialog
}
