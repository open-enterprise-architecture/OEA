import { expect, userEvent, waitFor, within } from 'storybook/test'

/** Opens a menu of the menu bar, checks that it offers the entry (or not) and closes it again. */
export async function expectMenuEntry(canvasElement: HTMLElement, group: string, name: string, present = true): Promise<void> {
  const canvas = within(canvasElement)
  const body = within(document.body)
  await userEvent.click(await canvas.findByTestId(`menu-${group}`))
  if (present) {
    await waitFor(async () => expect(await body.findByRole('menuitem', { name })).toBeVisible())
  } else {
    await body.findByRole('menu')
    await expect(body.queryByRole('menuitem', { name })).toBeNull()
  }
  await userEvent.keyboard('{Escape}')
  await waitFor(() => expect(body.queryByRole('menu')).toBeNull())
}
