import type { Meta, StoryObj } from '@storybook/vue3-vite'
import { expect, userEvent, waitFor, within } from 'storybook/test'
import type { Me } from '../shared/api/session'
import AppHeader from '../app/AppHeader.vue'
import EntityHistoryPage from '../features/entity/pages/EntityHistoryPage.vue'
import ProposedEntityHistoryPage from '../features/entity/pages/ProposedEntityHistoryPage.vue'
import { DELTAS, OWNER, SOLUTIONS } from '../test/solutions'
import { session } from '../shared/state/session'
import { showDetails } from '../test/showDetails'
import { CRM_VERSIONS, crmState, HISTORY_IDS, historyApi, ME_HISTORY_READER, ME_RESTORER, MICHAEL, partiallyRestoredVersions, restoredVersions } from '../test/history'

// SCR-026 Change history (UC-14, US-098; design D5 of us-098-entity-history): the versions of an
// entity newest first with number, local time, person and the changed fields without values; a
// field the reader may not read carries the badge "Restricted"; filters by person and period;
// "Load more" above 50 versions; the empty state of an entity without changes; a version
// expanded to its diff and its complete state, and the comparison of two versions (US-099,
// US-100; design D5 of us-099-version-diff), and the action "Restore this version" with the
// badge "Restored from vN" of a restored version (US-101, US-102; design D5 of
// us-101-entity-restore), and "Partially restore" with the marker of a partially restored version
// (US-104, US-106; design D6 of us-104-partial-restore), and the two columns of US-170 (design D6 of us-170-main-window): the state at the
// selected version on the left, the timeline on the right, stacked below 768 px, and the history of a proposed entity
// (docs/screens/SCREENS.md). The first story is the screen image.

function screen(id: number = HISTORY_IDS.crm): Story {
  const fetchFn = historyApi({ me: ME_HISTORY_READER }).fetch
  return {
    render: () => ({
      components: { AppHeader, EntityHistoryPage },
      setup: () => {
        session.me = ME_HISTORY_READER as unknown as Me
        session.loaded = true
        return { fetchFn, id: String(id) }
      },
      template: `
        <AppHeader :fetch-fn="fetchFn" />
        <EntityHistoryPage :id="id" :fetch-fn="fetchFn" />`,
    }),
  }
}

const meta: Meta<typeof EntityHistoryPage> = {
  title: 'Screens/SCR-026 Change history',
  component: EntityHistoryPage,
}

export default meta
type Story = StoryObj<typeof meta>

export const Timeline: Story = {
  ...screen(),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByRole('heading', { name: 'Change history: CRM System' })).toBeInTheDocument()
    await expect(canvas.getByText('Created')).toBeInTheDocument()
    await expect(canvas.getByText('Version 5')).toBeInTheDocument()
    await expect(canvas.getByText('5 of 5 versions')).toBeInTheDocument()
  },
}

export const FilteredByPerson: Story = {
  ...screen(),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByRole('heading', { name: 'Change history: CRM System' })).toBeInTheDocument()
    await userEvent.click(canvas.getByRole('combobox'))
    await userEvent.click(await within(document.body).findByRole('option', { name: MICHAEL.name }))
    await expect(await canvas.findByText('3 of 3 versions')).toBeInTheDocument()
    // the list of persons is closed again before the accessibility check
    await waitFor(() => expect(document.body.querySelector('[role="listbox"]')).toBeNull())
  },
}

export const RestrictedField: Story = {
  ...screen(),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByText('Investment Cost · Restricted')).toBeInTheDocument()
  },
}

// version 1 only: the entry "Created" with its state, no comparison (US-098 AC3, design D9 of us-177-edit-proposed-entity)
export const CreatedOnly: Story = {
  ...screen(HISTORY_IDS.billing),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByRole('heading', { name: 'Created' })).toBeInTheDocument()
    await expect(await canvas.findByText('1 of 1 versions')).toBeInTheDocument()
    await expect(canvas.queryByRole('button', { name: 'Compare' })).not.toBeInTheDocument()
    await expect(canvas.queryByText(/No changes since creation/)).not.toBeInTheDocument()
  },
}

export const LoadMore: Story = {
  ...screen(HISTORY_IDS.large),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByText('50 of 51 versions')).toBeInTheDocument()
    await userEvent.click(canvas.getByRole('button', { name: 'Load more' }))
    await expect(await canvas.findByText('51 of 51 versions')).toBeInTheDocument()
    await expect(canvas.queryByRole('button', { name: 'Load more' })).not.toBeInTheDocument()
  },
}

export const Diff: Story = {
  ...screen(),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByRole('heading', { name: 'Change history: CRM System' })).toBeInTheDocument()
    await userEvent.click(canvas.getAllByRole('button', { name: 'Show changes' })[1]!)
    await expect(await canvas.findByText('CRM System', { selector: 'ins' })).toBeInTheDocument()
    await expect(canvas.getByText('CRM', { selector: 'del' })).toBeInTheDocument()
  },
}

/** A click on an earlier version shows its complete state on the left, marked "Earlier version", and expands its diff. */
export const EarlierVersion: Story = {
  ...screen(),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByRole('heading', { name: 'Change history: CRM System' })).toBeInTheDocument()
    await expect(await canvas.findByText('Current version')).toBeInTheDocument()
    await userEvent.click(canvas.getAllByRole('button', { name: 'Show changes' })[1]!)
    await expect(await canvas.findByText('Earlier version')).toBeInTheDocument()
    await expect(await canvas.findByRole('heading', { name: /^Version 4 of/ })).toBeInTheDocument()
    await expect(await canvas.findByTestId('history-state-4')).toBeVisible()
    await expect(canvas.getByTestId('history-version-4')).toHaveAttribute('aria-current', 'true')
  },
}

/** Side by side from a work area of 768 px, the state left of the timeline. */
export const TwoColumns: Story = {
  ...screen(),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    const state = await canvas.findByTestId('history-state-region')
    const timeline = canvas.getByTestId('history-timeline')
    await expect(state.getBoundingClientRect().right).toBeLessThanOrEqual(timeline.getBoundingClientRect().left + 1)
    await expect(document.documentElement.scrollWidth).toBeLessThanOrEqual(document.documentElement.clientWidth)
  },
}

/** Below 768 px the columns stack: the timeline first, the state below it. */
export const Stacked: Story = {
  render: () => ({
    components: { AppHeader, EntityHistoryPage },
    setup: () => {
      session.me = ME_HISTORY_READER as unknown as Me
      session.loaded = true
      return { fetchFn: historyApi({ me: ME_HISTORY_READER }).fetch, id: String(HISTORY_IDS.crm) }
    },
    template: '<div style="width: 700px"><EntityHistoryPage :id="id" :fetch-fn="fetchFn" /></div>',
  }),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    const state = await canvas.findByTestId('history-state-region')
    const timeline = canvas.getByTestId('history-timeline')
    await expect(state.getBoundingClientRect().top).toBeGreaterThanOrEqual(timeline.getBoundingClientRect().bottom - 1)
  },
}

/** The history of an entity that a solution proposes: one entry and its state. */
export const ProposedEntity: Story = {
  render: () => ({
    components: { ProposedEntityHistoryPage },
    setup: () => {
      session.me = ME_HISTORY_READER as unknown as Me
      session.loaded = true
      const solution = SOLUTIONS[0]!
      const delta = { ...DELTAS[0]!, properties: [{ propertyDefId: OWNER, propertyName: 'Owner', dataType: 'string', redacted: false, valueText: 'Logistics' }] }
      const json = (body: unknown) => new Response(JSON.stringify(body), { status: 200, headers: { 'Content-Type': 'application/json' } })
      const fetchFn = (async (input: RequestInfo | URL) => {
        const path = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, 'http://localhost').pathname
        if (path === '/api/v1/me') return json(ME_HISTORY_READER)
        if (path.endsWith(`/deltas/${delta.id}`)) return json(delta)
        return json(solution)
      }) as typeof fetch
      return { fetchFn, solutionId: solution.id, deltaId: delta.id }
    },
    template: '<ProposedEntityHistoryPage :solution-id="solutionId" :delta-id="deltaId" :fetch-fn="fetchFn" />',
  }),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByTestId('history-proposed-entry')).toBeVisible()
    await expect(canvas.getByTestId('history-proposed-text')).toHaveTextContent(/^Proposed on .+ by Kurt Keller$/)
    await expect(canvas.getByTestId('history-proposed-value-Owner')).toHaveTextContent('Logistics')
    await expect(canvas.queryByRole('button', { name: 'Compare' })).toBeNull()
  },
}

/** The history of a proposed entity that another person edited: who proposed it and who changed it last (US-177). */
export const ProposedEntityEdited: Story = {
  render: () => ({
    components: { ProposedEntityHistoryPage },
    setup: () => {
      session.me = ME_HISTORY_READER as unknown as Me
      session.loaded = true
      const solution = SOLUTIONS[0]!
      const delta = {
        ...DELTAS[0]!,
        name: 'Warehouse Cloud 2',
        updatedAt: '2026-11-14T08:00:00Z',
        lastEditedBy: { id: 9, name: 'Olga Ott' },
        properties: [{ propertyDefId: OWNER, propertyName: 'Owner', dataType: 'string', redacted: false, valueText: 'Logistics' }],
      }
      const json = (body: unknown) => new Response(JSON.stringify(body), { status: 200, headers: { 'Content-Type': 'application/json' } })
      const fetchFn = (async (input: RequestInfo | URL) => {
        const path = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, 'http://localhost').pathname
        if (path === '/api/v1/me') return json(ME_HISTORY_READER)
        if (path.endsWith(`/deltas/${delta.id}`)) return json(delta)
        return json(solution)
      }) as typeof fetch
      return { fetchFn, solutionId: solution.id, deltaId: delta.id }
    },
    template: '<ProposedEntityHistoryPage :solution-id="solutionId" :delta-id="deltaId" :fetch-fn="fetchFn" />',
  }),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByTestId('history-proposed-entry')).toBeVisible()
    await expect(canvas.getByTestId('history-proposed-text')).toHaveTextContent(/by Kurt Keller, last changed on .+ by Olga Ott$/)
    await expect(canvas.getByTestId('history-proposed-name')).toHaveTextContent('Warehouse Cloud 2')
  },
}

export const Compare: Story = {
  ...screen(),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByRole('heading', { name: 'Change history: CRM System' })).toBeInTheDocument()
    await userEvent.click(canvas.getByRole('button', { name: 'Compare' }))
    await userEvent.click(canvas.getByRole('checkbox', { name: 'Select version 5 for the comparison' }))
    await userEvent.click(canvas.getByRole('checkbox', { name: 'Select version 2 for the comparison' }))
    await expect(await canvas.findByText('Version 2 → Version 5')).toBeInTheDocument()
  },
}

export const Restored: Story = {
  render: () => ({
    components: { AppHeader, EntityHistoryPage },
    setup: () => {
      session.me = ME_RESTORER as unknown as Me
      session.loaded = true
      const fetchFn = historyApi({
        me: ME_RESTORER,
        entities: { [HISTORY_IDS.crm]: { name: 'CRM System', versions: restoredVersions(), state: crmState } },
      }).fetch
      return { fetchFn, id: String(HISTORY_IDS.crm) }
    },
    template: `
      <AppHeader :fetch-fn="fetchFn" />
      <EntityHistoryPage :id="id" :fetch-fn="fetchFn" />`,
  }),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByText('Restored from v3')).toBeInTheDocument()
    await expect(canvas.getByText('Reason: Wrong lifecycle status reverted')).toBeInTheDocument()
    // every version but the current one offers the restore
    await expect(canvas.getAllByRole('button', { name: 'Restore this version' })).toHaveLength(CRM_VERSIONS.length)
  },
}

export const PartiallyRestored: Story = {
  render: () => ({
    components: { AppHeader, EntityHistoryPage },
    setup: () => {
      session.me = ME_RESTORER as unknown as Me
      session.loaded = true
      const fetchFn = historyApi({
        me: ME_RESTORER,
        entities: { [HISTORY_IDS.crm]: { name: 'CRM System', versions: partiallyRestoredVersions(), state: crmState } },
      }).fetch
      return { fetchFn, id: String(HISTORY_IDS.crm) }
    },
    template: `
      <AppHeader :fetch-fn="fetchFn" />
      <EntityHistoryPage :id="id" :fetch-fn="fetchFn" />`,
  }),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByText('Partially restored from v4 (Description, Owner)')).toBeInTheDocument()
    await expect(canvas.getAllByRole('button', { name: 'Partially restore' })).toHaveLength(CRM_VERSIONS.length)
  },
}

// the open issues of solutions that block the entity, with a link to their solution (US-153 AC5)
export const OpenIssues: Story = {
  render: () => ({
    components: { AppHeader, EntityHistoryPage },
    setup: () => {
      session.me = ME_HISTORY_READER as unknown as Me
      session.loaded = true
      const fetchFn = historyApi({
        me: ME_HISTORY_READER,
        entities: {
          [HISTORY_IDS.crm]: {
            name: 'CRM System',
            versions: CRM_VERSIONS,
            state: crmState,
            openIssues: [
              {
                id: '0e000000-0000-4000-8000-000000000001',
                field: 'fd000000-0000-4000-8000-000000000009',
                label: 'Contact',
                kind: 'mandatory-missing',
                solutionId: '5d000000-0000-4000-8000-000000000001',
                solutionName: 'CRM Replacement',
              },
            ],
          },
        },
      }).fetch
      return { fetchFn, id: String(HISTORY_IDS.crm) }
    },
    template: `
      <AppHeader :fetch-fn="fetchFn" />
      <EntityHistoryPage :id="id" :fetch-fn="fetchFn" />`,
  }),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByText('Open issues')).toBeInTheDocument()
    await expect(canvas.getByRole('link', { name: 'CRM Replacement' })).toBeInTheDocument()
  },
}

/** "Show details" on the name in the title of the history (SCR-012, us-066-lineage-view). */
export const ShowDetails: Story = {
  ...screen(),
  play: async ({ canvasElement }) => {
    await within(canvasElement).findByText('Change history:', { exact: false })
    await showDetails(canvasElement, 'CRM System')
  },
}
