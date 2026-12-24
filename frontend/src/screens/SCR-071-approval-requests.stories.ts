import type { Meta, StoryObj } from '@storybook/vue3-vite'
import { expect, userEvent, waitFor, within } from 'storybook/test'
import type { Me } from '../shared/api/session'
import AppHeader from '../app/AppHeader.vue'
import ApprovalRequestsPage from '../features/access/pages/ApprovalRequestsPage.vue'
import { session } from '../shared/state/session'
import { backend as approvals, ME_APPROVER, me } from '../test/approvals'
import { APPROVED, backend as notifications, notification, REQUESTED } from '../test/notifications'
import { expectMenuEntry } from '../test/menuEntry'

// SCR-071 Approval requests (UC-23, US-150, REQ-194; design D8 of us-150-four-eyes-approval): the requests of four-eyes
// approval by status and kind, "Approve" with an optional comment, "Reject" with a required reason, "Withdraw" for the own
// request and the notification bell of the header (docs/screens/SCREENS.md). The first story is the screen image.

/** One fetch for the header (the notifications) and the page (the requests). */
function both(api: ReturnType<typeof approvals>, bell: ReturnType<typeof notifications> = notifications()): typeof fetch {
  return (async (input: RequestInfo | URL, init?: RequestInit) => {
    const path = typeof input === 'string' ? input : input instanceof URL ? input.pathname : input.url
    return path.startsWith('/api/v1/me/notifications') ? bell.fetch(input, init) : api.fetch(input, init)
  }) as typeof fetch
}

function screen(fetchFn: typeof fetch, person: unknown = ME_APPROVER): Story {
  return {
    render: () => ({
      components: { AppHeader, ApprovalRequestsPage },
      setup: () => {
        session.me = person as Me
        session.loaded = true
        return { fetchFn }
      },
      template: `
        <AppHeader :fetch-fn="fetchFn" />
        <ApprovalRequestsPage :fetch-fn="fetchFn" />`,
    }),
  }
}

const meta: Meta<typeof ApprovalRequestsPage> = {
  title: 'Screens/SCR-071 Approval Requests',
  component: ApprovalRequestsPage,
}

export default meta
type Story = StoryObj<typeof meta>

/** The pending requests of the three kinds, with the SoD warning on one of them. */
export const Pending: Story = {
  ...screen(both(approvals())),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByText('Erika')).toBeInTheDocument()
    await expect(canvas.getAllByRole('button', { name: 'Approve' })).toHaveLength(3)
    await expect(canvas.getByText('Separation of duties conflict')).toBeInTheDocument()
    await expectMenuEntry(canvasElement, 'administration', 'Approval requests')
  },
}

/** Max asked for two of the changes: "Approve" is disabled with the hint and "Withdraw" is offered. */
export const OwnRequest: Story = {
  ...screen(both(approvals({ me: me(['role:assign'], 8, 'Max') })), me(['role:assign'], 8, 'Max')),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findAllByText('You requested this change')).toHaveLength(2)
    await expect(canvas.getAllByRole('button', { name: 'Withdraw' })).toHaveLength(2)
    await expect(canvas.getAllByRole('button', { name: 'Approve' })[0]).toBeDisabled()
  },
}

export const Empty: Story = {
  ...screen(both(approvals({ requests: [] }))),
  play: async ({ canvasElement }) => {
    await expect(await within(canvasElement).findByText('No pending requests.')).toBeInTheDocument()
  },
}

/** A decided request is listed with its status, its decider and the reason. */
export const RejectedFilter: Story = {
  ...screen(both(approvals())),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.click(await canvas.findByRole('combobox', { name: 'Status' }))
    const body = within(canvasElement.ownerDocument.body)
    await userEvent.click(await body.findByRole('option', { name: 'Rejected' }))
    await waitFor(() => expect(body.queryByRole('listbox')).toBeNull())
    await expect(await canvas.findByText('Not needed')).toBeInTheDocument()
    await expect(canvas.queryByRole('button', { name: 'Approve' })).not.toBeInTheDocument()
  },
}

/** The dialog of a rejection: the reason is required. */
export const Reject: Story = {
  ...screen(both(approvals())),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.click((await canvas.findAllByRole('button', { name: 'Reject' }))[0]!)
    const body = within(canvasElement.ownerDocument.body)
    await expect(await body.findByRole('heading', { name: 'Reject the request' })).toBeInTheDocument()
    await expect(body.getAllByRole('button', { name: 'Reject' }).at(-1)).toBeDisabled()
  },
}

/** The bell of the header with two unread notifications, opened. */
export const NotificationBell: Story = {
  ...screen(both(approvals(), notifications({ items: [REQUESTED, APPROVED] }))),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.click(await canvas.findByRole('button', { name: 'Notifications, 2 unread' }))
    const body = within(canvasElement.ownerDocument.body)
    await expect(await body.findByText(/Max asks for your approval: System Admin for Erika\./)).toBeInTheDocument()
    await expect(body.getByRole('button', { name: 'Mark all as read' })).toBeInTheDocument()
  },
}

const THREAD_PAYLOAD = { actor: 'Anna', diagram: 'Order to Cash', diagramId: 'd1000000-0000-4000-8000-000000000001', threadId: 't1000000-0000-4000-8000-000000000001' }

/** The notifications of comment threads (US-165): mention, reply, resolved and reopened, each linking to the diagram with its thread. */
export const NotificationBellThreads: Story = {
  ...screen(
    both(
      approvals(),
      notifications({
        items: [
          notification(14, 'comment-mentioned', THREAD_PAYLOAD),
          notification(13, 'comment-replied', THREAD_PAYLOAD),
          notification(12, 'thread-resolved', THREAD_PAYLOAD),
          notification(11, 'thread-reopened', THREAD_PAYLOAD),
        ],
      }),
    ),
  ),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.click(await canvas.findByRole('button', { name: 'Notifications, 4 unread' }))
    const body = within(canvasElement.ownerDocument.body)
    await expect(await body.findByText(/Anna mentioned you in a comment on the diagram Order to Cash\./)).toBeInTheDocument()
    await expect(body.getByText(/Anna resolved a thread you took part in on the diagram Order to Cash\./)).toBeInTheDocument()
  },
}
