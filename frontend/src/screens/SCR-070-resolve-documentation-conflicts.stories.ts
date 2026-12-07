import type { Meta, StoryObj } from '@storybook/vue3-vite'
import { expect, userEvent, within } from 'storybook/test'
import type { Me } from '../shared/api/session'
import DocumentationConflictsPage from '../features/documentation/pages/DocumentationConflictsPage.vue'
import { session } from '../shared/state/session'
import { ME_DOC_WRITER } from '../test/documentation'
import { mergeConflict, plateauConflict, SOLUTION_DOCUMENT, SOLUTION_ID } from '../test/solutionDocumentation'
import type { DocumentationConflict } from '../features/documentation/api/solutionDocumentation'

// SCR-070 Resolve documentation conflicts (US-158; design D6 of us-071-solution-documentation): the merge window of the go-live,
// like the conflict editor of GitHub. The text of the chapter with the merged changes and conflict markers for overlapping
// changes, "Accept solution", "Accept repository" and "Accept both" per conflict, free editing, and "Mark as resolved" once no
// marker is left (docs/screens/SCREENS.md). The first story is the screen image.
const ME = { ...ME_DOC_WRITER, permissions: [{ permission: 'solution:write', grantedBy: [] as string[] }] }

/** A fake backend of the merge window: the conflicts, the solution and the resolution. */
function fetchOf(conflicts: DocumentationConflict[]): typeof fetch {
  const list = [...conflicts]
  return (async (input: RequestInfo | URL, init?: RequestInit) => {
    const url = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, 'http://localhost')
    const respond = (status: number, body: unknown) =>
      new Response(JSON.stringify(body), { status, headers: { 'Content-Type': status >= 400 ? 'application/problem+json' : 'application/json' } })
    if (url.pathname === '/api/v1/me') return respond(200, ME)
    if (url.pathname === `/api/v1/solutions/${SOLUTION_ID}`) {
      return respond(200, { id: SOLUTION_ID, name: 'CRM Renewal', status: 'draft', ownerId: 12, ownerName: 'Michael', createdAt: '2026-11-10T09:30:00Z', description: null, fromPlateauId: null, toPlateauId: null, createdBy: { principalType: 'person', id: 12, displayName: 'Michael' }, openIssueCount: 0 })
    }
    if (url.pathname === `/api/v1/solutions/${SOLUTION_ID}/documentation-conflicts`) return respond(200, list)
    if (url.pathname === `/api/v1/solutions/${SOLUTION_ID}/documents/${SOLUTION_DOCUMENT}`) return respond(200, { id: SOLUTION_DOCUMENT, version: 7 })
    if ((init?.method ?? 'GET') !== 'GET') {
      list.splice(0, 1)
      return respond(200, { id: SOLUTION_DOCUMENT, version: 8 })
    }
    return respond(404, { type: 'urn:oea:problem:not-found', title: 'Not found', status: 404 })
  }) as typeof fetch
}

const OVERLAP = mergeConflict({
  chapterId: 'c1000000-0000-4000-8000-000000000002',
  chapterTitle: 'Risks',
  base: { version: 1, title: 'Risks', alias: null, content: 'The data volume is unknown.\n\nThe vendor may raise prices.' },
  repository: { version: 3, title: 'Risks', alias: null, content: 'The data volume is unknown.\n\nThe vendor raised prices by 10 percent.' },
  solution: { version: 2, title: 'Risks', alias: null, content: 'The data volume is unknown.\n\nThe vendor may raise prices; a second vendor is evaluated.' },
})

function screen(conflicts: DocumentationConflict[]): Story {
  const fetchFn = fetchOf(conflicts)
  return {
    render: () => ({
      components: { DocumentationConflictsPage },
      setup: () => {
        session.me = ME as unknown as Me
        session.loaded = true
        return { fetchFn, id: SOLUTION_ID }
      },
      template: '<DocumentationConflictsPage :id="id" :fetch-fn="fetchFn" />',
    }),
  }
}

const meta: Meta<typeof DocumentationConflictsPage> = {
  title: 'Screens/SCR-070 Resolve documentation conflicts',
  component: DocumentationConflictsPage,
}

export default meta
type Story = StoryObj<typeof meta>

/** Two conflicts: "Quality Goals" with separate changes (merged without a marker) and "Risks" with an overlapping one. */
export const Conflicts: Story = {
  ...screen([OVERLAP, mergeConflict()]),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByTestId('conflict-detail')).toBeInTheDocument()
    await expect((canvas.getByTestId('conflict-content') as HTMLTextAreaElement).value).toContain('<<<<<<< Solution')
    await expect(canvas.getByTestId('conflict-resolve')).toBeDisabled()
    await expect(canvas.getByTestId('accept-solution')).toBeInTheDocument()
    await expect(canvas.getByTestId('accept-repository')).toBeInTheDocument()
    await expect(canvas.getByTestId('accept-both')).toBeInTheDocument()
  },
}

/** Accepting both sides removes the marker and enables "Mark as resolved". */
export const AcceptBoth: Story = {
  ...screen([OVERLAP]),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.click(await canvas.findByTestId('accept-both'))
    await expect(canvas.getByTestId('conflict-resolve')).toBeEnabled()
    await userEvent.click(canvas.getByTestId('conflict-resolve'))
    await expect(await canvas.findByTestId('conflicts-none')).toBeInTheDocument()
  },
}

/** A chapter the repository deleted: the text of the solution next to "deleted", with "Keep" and "Drop". */
export const DeletedInRepository: Story = {
  ...screen([mergeConflict({ kind: 'deleted-in-repository', repository: null })]),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByTestId('conflict-keep')).toBeInTheDocument()
    await expect(canvas.getByTestId('conflict-drop')).toBeInTheDocument()
  },
}

/** A conflict against the text of an earlier solution of the plateau: the marker, the header and the buttons name "CRM Replacement" instead of the repository (US-159). */
export const AgainstASolution: Story = {
  ...screen([
    plateauConflict({
      chapterId: 'c1000000-0000-4000-8000-000000000002',
      chapterTitle: 'Risks',
      base: { version: null, title: 'Risks', alias: null, content: 'The data volume is unknown.\n\nThe vendor may raise prices.' },
      repository: { version: null, title: 'Risks', alias: null, content: 'The data volume is unknown.\n\nThe vendor raised prices by 10 percent.' },
      solution: { version: 2, title: 'Risks', alias: null, content: 'The data volume is unknown.\n\nThe vendor may raise prices; a second vendor is evaluated.' },
    }),
  ]),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByTestId('conflict-detail')).toBeInTheDocument()
    await expect((canvas.getByTestId('conflict-content') as HTMLTextAreaElement).value).toContain('>>>>>>> CRM Replacement')
    await expect(canvas.getByTestId('conflict-sides')).toHaveTextContent('CRM Renewal against CRM Replacement')
    await expect(canvas.getByTestId('accept-repository')).toHaveTextContent('Accept CRM Replacement')
    await userEvent.click(canvas.getByTestId('accept-both'))
    await expect(canvas.getByTestId('conflict-resolve')).toBeEnabled()
  },
}
