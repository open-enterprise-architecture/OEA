import type { Meta, StoryObj } from '@storybook/vue3-vite'
import { expect, userEvent, waitFor, within } from 'storybook/test'
import type { SolutionDelta, SolutionDeltaConflict, SolutionLandscapeEntry } from '../features/solution/api/solutions'
import type { Me } from '../shared/api/session'
import AppHeader from '../app/AppHeader.vue'
import SolutionPage from '../features/solution/pages/SolutionPage.vue'
import { session } from '../shared/state/session'
import { emitLive } from '../shared/live/live'
import {
  APPLICATION,
  CONFLICT_KURT,
  CONFLICT_MARIA,
  DELTAS,
  DELTAS_WITH_MODIFIED,
  ME_SOLUTION_ARCHITECT,
  ME_SOLUTION_MANAGER,
  ME_SOLUTION_VIEWER,
  manyDeltas,
  MODIFIED_ERP,
  OPEN_ISSUES,
  SOLUTIONS,
  solutionApi,
} from '../test/solutions'
import { clearTree } from '../shared/state/navigation'
import { showDetails } from '../test/showDetails'
import { underlineOffset, underlineOnFirstLine } from '../test/spellStory'
import { navigationApi } from '../test/navigation'
import { plateauApi, TARGET_2027_ID, TARGET_2028_ID, withPlateaus } from '../test/plateaus'
import { presetKept } from '../test/solutionOfflineStory'
import { areaDocument, conflictRef, DELTA_ID, mergeConflict, OTHER_SOLUTION } from '../test/solutionDocumentation'

// SCR-061 Solution (UC-05, US-038, US-039): name, status, owner, creation time and the
// architecture vision of one solution (design D4 of us-038-create-solution), and its baseline
// with search, metatype filter and paging (design D5 of us-039-solution-baseline), and its
// changes: new and retiring entities, the dialog "New entity" and "Retire" in the baseline (design
// D9 of us-040-entity-deltas), and modifications with "Modify" and "Edit" (design D6 of
// us-041-modified-delta); the changes load page by page with "Load more", and "Compare" opens
// SCR-062 (design D0, D3 of us-043-diff-view); the warnings of conflicts with other active
// solutions on the entries, in the header and in the baseline (design D4 of
// us-044-conflict-warning), and "Go live" with its confirmation and the open issues after it
// (US-152; design D6 of us-152-solution-go-live) (docs/screens/SCREENS.md). The first story is the
// screen image.

// Warehouse Management (103) and ERP-Core (102) are also changed elsewhere; CRM-Legacy (101) is
// changed by another solution, and applications show parallel changes in the baseline.
const CONFLICTS: Record<number, SolutionDeltaConflict[]> = { 103: [CONFLICT_MARIA], 102: [CONFLICT_KURT], 101: [CONFLICT_MARIA, CONFLICT_KURT] }

function screen(
  id: string,
  landscape?: SolutionLandscapeEntry[],
  deltas: SolutionDelta[] = DELTAS,
  me: unknown = ME_SOLUTION_ARCHITECT,
  conflicts: Record<number, SolutionDeltaConflict[]> = {},
  deletedEntities: number[] = [],
  staleOnce = false,
  spellChecking = false,
): Story {
  const fetchFn = navigationApi({
    fallback: solutionApi({ landscape, deltas, me, conflicts, deletedEntities, parallelChangeMetatypes: [APPLICATION], staleOnce, spellChecking }).fetch,
  })
  return {
    render: () => ({
      components: { AppHeader, SolutionPage },
      setup: () => {
        session.me = me as Me
        session.loaded = true
        clearTree()
        return { fetchFn, id }
      },
      template: `
        <AppHeader :fetch-fn="fetchFn" />
        <SolutionPage :id="id" :fetch-fn="fetchFn" />`,
    }),
  }
}

const meta: Meta<typeof SolutionPage> = {
  title: 'Screens/SCR-061 Solution',
  component: SolutionPage,
}

export default meta
type Story = StoryObj<typeof meta>

export const Solution: Story = {
  ...screen('5d000000-0000-4000-8000-000000000002', undefined, DELTAS_WITH_MODIFIED, ME_SOLUTION_MANAGER, CONFLICTS),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByText('ERP Extension Logistics')).toBeInTheDocument()
    await expect(canvas.getByText(/Goal: warehouse logistics/)).toBeInTheDocument()
    await expect(canvas.getByText('Project mode (without plateaus)')).toBeInTheDocument()
    await expect(await canvas.findByText('CRM-Legacy')).toBeInTheDocument()
    await expect(canvas.getByText('Page 1 of 1 · 7 entities')).toBeInTheDocument()
    await expect(await canvas.findByText('Warehouse Cloud')).toBeInTheDocument()
    await expect(canvas.getAllByText('Retiring')).toHaveLength(2)
    await expect(canvas.getAllByText('Modified')).toHaveLength(2)
    await expect(canvas.getByText('2 changes')).toBeInTheDocument()
    await expect(canvas.getByRole('link', { name: 'Compare' })).toHaveAttribute('href', '/solutions/5d000000-0000-4000-8000-000000000002/diff')
    await expect(canvas.getByRole('button', { name: 'Place in navigation' })).toBeInTheDocument()
  },
}

/** "Place in navigation" (US-097): the folder as a path and the display label, as for catalogs. */
export const PlaceInNavigation: Story = {
  ...screen('5d000000-0000-4000-8000-000000000002', undefined, DELTAS_WITH_MODIFIED, ME_SOLUTION_MANAGER),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.click(await canvas.findByRole('button', { name: 'Place in navigation' }))
    const dialog = within(canvasElement.ownerDocument.body)
    await expect(await dialog.findByText('Place ERP Extension Logistics in the navigation')).toBeInTheDocument()
    await userEvent.click(dialog.getByTestId('place-submit'))
    await expect(await canvas.findByText('Placed in Repository.')).toBeVisible()
  },
}

/** A reader without `viewpoint:manage` is not offered "Place in navigation" (design D7 of us-095). */
export const NoPlacementForReader: Story = {
  ...screen('5d000000-0000-4000-8000-000000000002', undefined, DELTAS, ME_SOLUTION_VIEWER),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByText('ERP Extension Logistics')).toBeInTheDocument()
    await expect(canvas.queryByRole('button', { name: 'Place in navigation' })).toBeNull()
  },
}

export const Conflicts: Story = {
  ...screen('5d000000-0000-4000-8000-000000000002', undefined, DELTAS_WITH_MODIFIED, ME_SOLUTION_ARCHITECT, CONFLICTS),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(
      await canvas.findByText('2 changes also concern other active solutions. Please coordinate with their owners.'),
    ).toBeInTheDocument()
    await expect(canvas.getAllByTestId('delta-conflict').map((line) => line.textContent?.trim())).toEqual([
      "Also changed in 'Integration Platform' (owner: Kurt)",
      "Also changed in 'Solution A' (owner: Maria)",
    ])
    await expect(await canvas.findByText('Changed in 2 other solutions')).toBeInTheDocument()
    await expect(canvas.getAllByText('Changed in 1 other solution')).toHaveLength(2)
    // retiring CRM-Legacy saves the delta and names the other solutions
    const crm = (await canvas.findAllByRole('row')).find((row) => row.textContent?.includes('CRM-Legacy') && row.textContent.includes('Retire'))!
    await userEvent.click(within(crm).getByRole('button', { name: 'Retire' }))
    await expect(
      await canvas.findByText('Saved. CRM-Legacy is also changed in: Solution A, Integration Platform. Please coordinate with their owners.'),
    ).toBeInTheDocument()
  },
}

/** A change whose entity was deleted in the repository is marked, named in the go-live confirmation and blocks it (s17-entity-delete). */
export const DeletionConflict: Story = {
  ...screen('5d000000-0000-4000-8000-000000000002', undefined, DELTAS_WITH_MODIFIED, ME_SOLUTION_ARCHITECT, {}, [MODIFIED_ERP.entityId!]),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByText('Entity deleted')).toBeInTheDocument()
    await expect(canvas.getByText('1 change concerns a deleted entity. Remove it or restore the entity before the go-live.')).toBeInTheDocument()
    await userEvent.click(canvas.getByRole('button', { name: 'Go live' }))
    const body = within(canvasElement.ownerDocument.body)
    await expect(await body.findByTestId('go-live-deletion-conflicts')).toBeInTheDocument()
    await expect(body.getByTestId('go-live-confirm-button')).toBeDisabled()
  },
}

export const ManyChanges: Story = {
  ...screen('5d000000-0000-4000-8000-000000000002', undefined, manyDeltas(60)),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByText('50 of 60 changes')).toBeInTheDocument()
    await userEvent.click(canvas.getByRole('button', { name: 'Load more' }))
    await expect(await canvas.findByText('60 of 60 changes')).toBeInTheDocument()
    await expect(canvas.queryByRole('button', { name: 'Load more' })).not.toBeInTheDocument()
  },
}

export const ModifyEntityDialog: Story = {
  ...screen('5d000000-0000-4000-8000-000000000002', undefined, DELTAS),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    const row = (await canvas.findByText('ERP-Core')).closest('tr')!
    await userEvent.click(within(row as HTMLElement).getByRole('button', { name: 'Modify' }))
    const body = within(canvasElement.ownerDocument.body)
    await expect(await body.findByText('Current: 250')).toBeInTheDocument()
    await expect(body.getByText('Current: hidden')).toBeInTheDocument()
    await expect(body.getByRole('button', { name: 'Save modification' })).toBeEnabled()
  },
}

/** A change of the same delta by another person while the dialog is open (US-168): the field both changed keeps the own value and shows the notice. */
const concurrent = (() => {
  const deltas = DELTAS_WITH_MODIFIED.map((delta) => structuredClone(delta))
  const api = solutionApi({ deltas, me: ME_SOLUTION_ARCHITECT, parallelChangeMetatypes: [APPLICATION] })
  const fetchFn = navigationApi({ fallback: api.fetch })
  const story: Story = {
    render: () => ({
      components: { AppHeader, SolutionPage },
      setup: () => {
        session.me = ME_SOLUTION_ARCHITECT as Me
        session.loaded = true
        clearTree()
        return { fetchFn, id: '5d000000-0000-4000-8000-000000000002' }
      },
      template: `
        <AppHeader :fetch-fn="fetchFn" />
        <SolutionPage :id="id" :fetch-fn="fetchFn" />`,
    }),
  }
  return { story, deltas }
})()

export const ConcurrentEdit: Story = {
  ...concurrent.story,
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    const row = (await canvas.findByText('ERP-Core')).closest('tr')!
    await userEvent.click(within(row as HTMLElement).getByRole('button', { name: 'Edit' }))
    const body = within(canvasElement.ownerDocument.body)
    const users = (await body.findByTestId('modify-property-Users')).querySelector('input')!
    await userEvent.clear(users)
    await userEvent.type(users, '500')
    const delta = concurrent.deltas.find((candidate) => candidate.name === 'ERP-Core')!
    const change = delta.changes.find((candidate) => candidate.propertyName === 'Users')!
    change.after = { valueInt: 777 }
    change.lastEditedBy = { id: 9, name: 'Anna Meier' }
    delta.version += 1
    emitLive({ type: 'changes', entities: [], catalogs: [], dashboards: [], solutions: [delta.id ? '5d000000-0000-4000-8000-000000000002' : ''], all: false })
    await expect(await body.findByTestId(`modify-notice-${change.propertyDefId}`, {}, { timeout: 5000 })).toHaveTextContent('Anna Meier saved another value: “777”')
    await expect(users).toHaveValue(500)
    await expect(body.getByRole('button', { name: /^Take over/ })).toBeInTheDocument()
    await expect(body.getByRole('button', { name: /^Keep mine/ })).toBeInTheDocument()
  },
}

export const Changes: Story = {
  ...screen('5d000000-0000-4000-8000-000000000002', undefined, []),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByText('No changes yet.')).toBeInTheDocument()
    const row = (await canvas.findByText('CRM-Legacy')).closest('tr')!
    await userEvent.click(within(row as HTMLElement).getByRole('button', { name: 'Retire' }))
    await expect(await within(row as HTMLElement).findByText('Retiring')).toBeInTheDocument()
    await expect(canvas.queryByText('No changes yet.')).not.toBeInTheDocument()
  },
}

/** The table of the changes uses the width of a wide work area and not a fixed 48 rem (US-173, design D1 of us-173-work-area-tabs). */
export const WideWorkArea: Story = {
  render: (args, context) => {
    const inner = (screen('5d000000-0000-4000-8000-000000000002', undefined, DELTAS_WITH_MODIFIED, ME_SOLUTION_MANAGER, CONFLICTS).render as (a: unknown, c: unknown) => { components: object; setup: () => object; template: string })(args, context)
    return { ...inner, template: `<div class="@container overflow-y-auto" style="width: 1400px" data-testid="work-area">${inner.template}</div>` } as never
  },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    const table = await canvas.findByTestId('deltas-table')
    await waitFor(() => expect(table.getBoundingClientRect().width).toBeGreaterThan(900))
    // a narrow work area keeps the table at the width of the page: the cap of 48 rem applies below 64 rem of work area
    await expect(canvas.getByTestId('work-area').getBoundingClientRect().width).toBe(1400)
  },
}

export const NewEntityDialog: Story = {
  ...screen('5d000000-0000-4000-8000-000000000002'),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.click(await canvas.findByRole('button', { name: 'New entity' }))
    const body = within(canvasElement.ownerDocument.body)
    await expect(await body.findByText('An entity this initiative introduces. It enters the repository with the go-live.')).toBeInTheDocument()
    await expect(body.getByRole('button', { name: 'Add to the solution' })).toBeDisabled()
  },
}

/** "Edit" of a proposed entity opens its dialog with the fields of the proposal (US-177, design D1 of us-177-edit-proposed-entity). */
export const EditProposedEntityDialog: Story = {
  ...screen('5d000000-0000-4000-8000-000000000002'),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    const row = (await canvas.findByText('Warehouse Cloud')).closest('tr')!
    await userEvent.click(within(row as HTMLElement).getByRole('button', { name: 'Edit' }))
    const body = within(canvasElement.ownerDocument.body)
    await expect(await body.findByText('Edit proposed entity', { selector: 'h2, [role="heading"], div' })).toBeInTheDocument()
    await expect(body.getByTestId('delta-metatype-text')).toHaveTextContent('Application')
    await waitFor(() => expect(body.getByTestId('delta-name')).toHaveValue('Warehouse Cloud'))
    await expect(body.getByRole('button', { name: 'Save changes' })).toBeEnabled()
  },
}

/** Someone else renames the proposed entity while the dialog is open (US-177): the own name stays, the notice names the person. */
const concurrentProposal = (() => {
  const deltas = DELTAS.map((delta) => structuredClone(delta))
  const api = solutionApi({ deltas, me: ME_SOLUTION_ARCHITECT, parallelChangeMetatypes: [APPLICATION] })
  const fetchFn = navigationApi({ fallback: api.fetch })
  const story: Story = {
    render: () => ({
      components: { AppHeader, SolutionPage },
      setup: () => {
        session.me = ME_SOLUTION_ARCHITECT as Me
        session.loaded = true
        clearTree()
        return { fetchFn, id: '5d000000-0000-4000-8000-000000000002' }
      },
      template: `
        <AppHeader :fetch-fn="fetchFn" />
        <SolutionPage :id="id" :fetch-fn="fetchFn" />`,
    }),
  }
  return { story, deltas }
})()

export const EditProposedEntityConcurrent: Story = {
  ...concurrentProposal.story,
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    const row = (await canvas.findByText('Scanner Gateway')).closest('tr')!
    await userEvent.click(within(row as HTMLElement).getByRole('button', { name: 'Edit' }))
    const body = within(canvasElement.ownerDocument.body)
    const name = await body.findByTestId('delta-name')
    await waitFor(() => expect(name).toHaveValue('Scanner Gateway'))
    await userEvent.clear(name)
    await userEvent.type(name, 'Scanner Hub')
    const delta = concurrentProposal.deltas.find((candidate) => candidate.name === 'Scanner Gateway')!
    delta.name = 'Scanner Gateway 2'
    delta.fieldEditors = [{ field: 'name', propertyDefId: null, lastEditedBy: { id: 9, name: 'Anna Meier' } }]
    delta.version += 1
    emitLive({ type: 'changes', entities: [], catalogs: [], dashboards: [], solutions: ['5d000000-0000-4000-8000-000000000002'], all: false })
    await expect(await body.findByTestId('modify-notice-name', {}, { timeout: 5000 })).toHaveTextContent('Anna Meier saved another value: “Scanner Gateway 2”')
    await expect(name).toHaveValue('Scanner Hub')
    await expect(body.getByRole('button', { name: /^Take over/ })).toBeInTheDocument()
    await expect(body.getByRole('button', { name: /^Keep mine/ })).toBeInTheDocument()
  },
}

/** The description in the dialog "New entity" is checked like the chapter text: underlined after a pause, suggestions in the field. */
export const NewEntityDialogSpellChecking: Story = {
  ...screen('5d000000-0000-4000-8000-000000000002', undefined, DELTAS, ME_SOLUTION_ARCHITECT, {}, [], false, true),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.click(await canvas.findByRole('button', { name: 'New entity' }))
    const body = within(canvasElement.ownerDocument.body)
    const description = (await body.findByTestId('delta-description')) as HTMLTextAreaElement
    await userEvent.type(description, 'Das ist ein Fehlr hier')
    const underline = await waitFor(
      () => {
        const found = canvasElement.ownerDocument.body.querySelector('.oea-spell-spelling')
        if (!found) throw new Error('no underline yet')
        return found
      },
      { timeout: 4000 },
    )
    await expect(underline).toHaveTextContent('Fehlr')
    await expect(underlineOffset(description, underline, 'Das ist ein ')).toBeLessThan(2)
    await expect(underlineOnFirstLine(description, underline)).toBe(true)
    description.setSelectionRange(14, 14)
    description.click()
    const panel = await body.findByTestId('spell-popover')
    await expect(within(panel).getByTestId('spell-suggestion')).toHaveTextContent('Fehler')
  },
}

export const ReadOnly: Story = {
  ...screen('5d000000-0000-4000-8000-000000000002', undefined, DELTAS, ME_SOLUTION_VIEWER),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByText('Warehouse Cloud')).toBeInTheDocument()
    await expect(canvas.queryByRole('button', { name: 'New entity' })).not.toBeInTheDocument()
    await expect(canvas.queryByRole('button', { name: 'Remove' })).not.toBeInTheDocument()
    await expect(canvas.queryByRole('button', { name: 'Retire' })).not.toBeInTheDocument()
  },
}

export const Baseline: Story = {
  ...screen('5d000000-0000-4000-8000-000000000002'),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByText('Message Broker')).toBeInTheDocument()
    await userEvent.type(canvas.getByPlaceholderText('Search by name'), 'erp')
    await expect(await canvas.findByText('Page 1 of 1 · 1 entities')).toBeInTheDocument()
    await expect(canvas.getByText('ERP-Core')).toBeInTheDocument()
    await expect(canvas.queryByText('Message Broker')).not.toBeInTheDocument()
  },
}

export const EmptyLandscape: Story = {
  ...screen('5d000000-0000-4000-8000-000000000002', []),
  play: async ({ canvasElement }) => {
    await expect(
      await within(canvasElement).findByText('No entities in the current landscape – you can only create new entities'),
    ).toBeInTheDocument()
  },
}

export const NoMatch: Story = {
  ...screen('5d000000-0000-4000-8000-000000000002'),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByText('CRM-Legacy')).toBeInTheDocument()
    await userEvent.type(canvas.getByPlaceholderText('Search by name'), 'no such system')
    await expect(await canvas.findByText('No entity matches the search and the filter.')).toBeInTheDocument()
    await expect(canvas.queryByText(/No entities in the current landscape/)).not.toBeInTheDocument()
  },
}

export const NotFound: Story = {
  ...screen('5d000000-0000-4000-8000-0000000000ff'),
  play: async ({ canvasElement }) => {
    await expect(await within(canvasElement).findByText('Solution not found')).toBeInTheDocument()
  },
}

function goLiveScreen(api: ReturnType<typeof solutionApi>): Story {
  return {
    render: () => ({
      components: { AppHeader, SolutionPage },
      setup: () => {
        session.me = ME_SOLUTION_ARCHITECT as unknown as Me
        session.loaded = true
        return { fetchFn: api.fetch, id: SOLUTIONS[0]!.id }
      },
      template: `
        <AppHeader :fetch-fn="fetchFn" />
        <SolutionPage :id="id" :fetch-fn="fetchFn" />`,
    }),
  }
}

export const GoLive: Story = {
  ...goLiveScreen(solutionApi({ me: ME_SOLUTION_ARCHITECT, deltas: [...DELTAS, MODIFIED_ERP], openIssues: OPEN_ISSUES })),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    const body = within(canvasElement.ownerDocument.body)
    await userEvent.click(await canvas.findByRole('button', { name: 'Go live' }))
    await expect(await body.findByText('The go-live cannot be undone.')).toBeInTheDocument()
    await expect(body.getByText(/1 entity is changed/)).toBeInTheDocument()
  },
}

export const Implemented: Story = {
  ...goLiveScreen(
    solutionApi({
      me: ME_SOLUTION_ARCHITECT,
      deltas: [...DELTAS, MODIFIED_ERP],
      openIssues: OPEN_ISSUES,
      solutions: [{ ...SOLUTIONS[0]!, status: 'implemented', openIssueCount: 2 }, ...SOLUTIONS.slice(1)],
    }),
  ),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByText('Open issues (2)')).toBeInTheDocument()
    await expect(canvas.queryByRole('button', { name: 'Go live' })).not.toBeInTheDocument()
    await expect(canvas.getByRole('button', { name: 'Resolve' })).toBeInTheDocument()
  },
}

// a solution of the plateau Target 2028 with the basis "predecessor": the header names the
// plateaus, the baseline its basis, and the entries a solution of Target 2027 retires or proposes
// (US-155 AC2; design D8 of us-084-plateaus)
const CRM_PLATEAU = { solutionId: '5d000000-0000-4000-8000-0000000000aa', name: 'CRM Replacement' }
export const PlateauBasis: Story = {
  render: () => ({
    components: { AppHeader, SolutionPage },
    setup: () => {
      session.me = ME_SOLUTION_ARCHITECT as Me
      session.loaded = true
      const solution = { ...SOLUTIONS[0]!, fromPlateauId: TARGET_2027_ID, toPlateauId: TARGET_2028_ID }
      const landscape: SolutionLandscapeEntry[] = [
        { id: 101, name: 'CRM-Legacy', metatypeId: APPLICATION, metatypeName: 'Application', version: 3, parallelChanges: [], lifecycle: 'retiring', changedBy: CRM_PLATEAU, deltaId: null },
        { id: 102, name: 'ERP-Core', metatypeId: APPLICATION, metatypeName: 'Application', version: 4, parallelChanges: [], lifecycle: 'active', changedBy: null, deltaId: null },
        { id: null, name: 'Salesforce', metatypeId: APPLICATION, metatypeName: 'Application', version: 0, parallelChanges: [], lifecycle: 'proposed', changedBy: CRM_PLATEAU, deltaId: 'ae000000-0000-4000-8000-0000000000aa' },
      ]
      const fetchFn = withPlateaus(solutionApi({ me: ME_SOLUTION_ARCHITECT, solutions: [solution], landscape, deltas: [] }).fetch, plateauApi().fetch)
      return { fetchFn, id: solution.id }
    },
    template: `
      <AppHeader :fetch-fn="fetchFn" />
      <SolutionPage :id="id" :fetch-fn="fetchFn" />`,
  }),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByText('Plateau mode: from Target Cloud Migration 2027 to Target 2028')).toBeInTheDocument()
    await expect(await canvas.findByText('Basis: content of Target Cloud Migration 2027')).toBeInTheDocument()
    await expect(await canvas.findByText('Proposed by CRM Replacement')).toBeInTheDocument()
    await expect(canvas.getByText('Retiring by CRM Replacement')).toBeInTheDocument()
    // a solution of a plateau goes live with its plateau (us-086-plateau-go-live)
    await expect(canvas.getByRole('link', { name: 'Goes live with plateau Target 2028' })).toBeInTheDocument()
    await expect(canvas.queryByRole('button', { name: 'Go live' })).toBeNull()
  },
}

/** "Show details" on a delta `new` of the changes opens the details of the proposed entity in the state of the solution (SCR-012, us-066-lineage-view). */
export const NewDeltaDetails: Story = {
  ...screen('5d000000-0000-4000-8000-000000000002', undefined, DELTAS_WITH_MODIFIED, ME_SOLUTION_MANAGER),
  play: async ({ canvasElement }) => {
    await within(canvasElement).findByText('Warehouse Cloud')
    const dialog = await showDetails(canvasElement, 'Warehouse Cloud')
    await expect(await within(dialog).findByTestId('details-solution-badge')).toBeInTheDocument()
  },
}

/** The area "Documentation" (US-158; us-071-solution-documentation): the documents with their changed chapters, a conflict and a warning, and the go-live naming the conflict with "Resolve". */
export const Documentation: Story = {
  render: () => ({
    components: { AppHeader, SolutionPage },
    setup: () => {
      session.me = ME_SOLUTION_ARCHITECT as Me
      session.loaded = true
      const conflict = mergeConflict()
      const fetchFn = navigationApi({
        fallback: solutionApi({
          me: ME_SOLUTION_ARCHITECT,
          deltas: DELTAS_WITH_MODIFIED,
          documents: [
            areaDocument({ conflictCount: 1, warnings: [{ solutionId: OTHER_SOLUTION, name: 'Cloud Move' }] }),
            areaDocument({ documentId: '5a000000-0000-4000-8000-0000000000d2', subject: { entityId: null, deltaId: DELTA_ID, name: 'Salesforce' }, changedChapters: 3 }),
          ],
          documentationConflicts: [
            conflictRef(conflict),
          ],
        }).fetch,
      })
      return { fetchFn, id: '5d000000-0000-4000-8000-000000000002' }
    },
    template: `
      <AppHeader :fetch-fn="fetchFn" />
      <SolutionPage :id="id" :fetch-fn="fetchFn" />`,
  }),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByTestId('solution-documentation')).toBeInTheDocument()
    await expect(await canvas.findByText('Salesforce', { selector: '[data-testid="solution-document-subject"]' })).toBeInTheDocument()
    await expect(canvas.getByTestId('solution-document-conflicts')).toHaveTextContent('1 conflicts')
    await expect(canvas.getByTestId('solution-document-warning')).toHaveTextContent('Also revised in Cloud Move')
    await userEvent.click(canvas.getByRole('button', { name: 'Go live' }))
    const body = within(canvasElement.ownerDocument.body)
    await expect(await body.findByTestId('go-live-documentation-conflicts')).toHaveTextContent('1 documentation conflict must be resolved')
    await expect(body.getByTestId('go-live-resolve-documentation')).toBeInTheDocument()
    await expect(body.getByTestId('go-live-confirm-button')).toBeDisabled()
  },
}

/** A removal of a change that someone else changed meanwhile (ADR-052): the confirmation says so and offers "Reload". */
export const StaleVersion: Story = {
  ...screen('5d000000-0000-4000-8000-000000000002', undefined, DELTAS.map((delta) => ({ ...delta })), ME_SOLUTION_ARCHITECT, {}, [], true),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.click((await canvas.findAllByRole('button', { name: 'Remove' }))[0]!)
    const body = within(canvasElement.ownerDocument.body)
    await userEvent.click(await body.findByTestId('delta-remove-confirm'))
    await expect(await body.findByTestId('stale-version-notice')).toHaveTextContent('Changed by someone else meanwhile')
  },
}

const SOLUTION_ID = '5d000000-0000-4000-8000-000000000002'

/** Changes kept on this device while the connection was lost (US-169): the list and the baseline mark them; "Go live" is blocked. */
export const KeptChanges: Story = {
  render: (_args, context) => {
    const base = screen(SOLUTION_ID, undefined, DELTAS.map((delta) => ({ ...delta })), ME_SOLUTION_ARCHITECT).render!(_args, context) as { setup?: () => object }
    return {
      ...base,
      components: { AppHeader, SolutionPage },
      setup: () => {
        const inner = (base.setup?.() ?? {}) as Record<string, unknown>
        presetKept(SOLUTION_ID, 'ERP Extension Logistics', [
          { id: 'kept-retire', action: 'retire', entityId: 101, name: 'CRM-Legacy', metatypeName: 'Application', own: {} },
          { id: 'kept-remove', action: 'remove', deltaId: DELTAS[1]!.id, name: DELTAS[1]!.name, metatypeName: 'Technology Component', own: {} },
        ])
        return inner
      },
    }
  },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByTestId('baseline-kept-retire')).toHaveTextContent('Retirement not transferred')
    await expect(await canvas.findByText('Removal not transferred')).toBeInTheDocument()
    await expect(canvas.getByRole('button', { name: 'Go live' })).toBeDisabled()
    await expect(canvas.getByTestId('solution-go-live-blocked')).toBeInTheDocument()
  },
}

/** The list "Changes not applied" of the merge (US-169): per change the reason, the person and the own and the current value. */
export const ChangesNotApplied: Story = {
  render: (_args, context) => {
    const base = screen(SOLUTION_ID, undefined, DELTAS.map((delta) => ({ ...delta })), ME_SOLUTION_ARCHITECT).render!(_args, context) as { setup?: () => object }
    return {
      ...base,
      components: { AppHeader, SolutionPage },
      setup: () => {
        const inner = (base.setup?.() ?? {}) as Record<string, unknown>
        presetKept(SOLUTION_ID, 'ERP Extension Logistics', [
          {
            id: 'listed-conflict',
            state: 'not-applied',
            reason: 'conflict',
            person: 'Kurt Keller',
            action: 'modify',
            entityId: 102,
            name: 'ERP-Core',
            labels: { description: 'Description' },
            own: { description: 'Core ERP of the logistics' },
            conflicts: [{ key: 'description', mine: 'Core ERP of the logistics', theirs: 'ERP for warehouse logistics', person: 'Kurt Keller' }],
          },
          { id: 'listed-exists', state: 'not-applied', reason: 'exists', person: 'Maria Weber', action: 'propose', name: 'Warehouse Cloud', metatypeName: 'Application', own: { name: 'Warehouse Cloud' } },
          { id: 'listed-done', state: 'not-applied', reason: 'completed', action: 'retire', entityId: 101, name: 'CRM-Legacy', own: {} },
        ])
        return inner
      },
    }
  },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByRole('heading', { name: 'Changes not applied (3)' })).toBeInTheDocument()
    await expect(canvas.getByTestId('not-applied-line-listed-conflict-0')).toHaveTextContent('Description: yours “Core ERP of the logistics”, now “ERP for warehouse logistics”')
    await expect(canvas.getByTestId('not-applied-apply-listed-conflict')).toBeInTheDocument()
    await expect(canvas.getByTestId('not-applied-edit-listed-exists')).toBeInTheDocument()
    await expect(canvas.queryByTestId('not-applied-apply-listed-done')).not.toBeInTheDocument()
  },
}
