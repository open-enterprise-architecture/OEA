import { Extension } from '@tiptap/core'
import { yCursorPlugin } from '@tiptap/y-tiptap'
import type { Awareness } from 'y-protocols/awareness'
import { colourVar } from '../../../shared/presence/palette'

// The cursors and selections of the other writers inside the editor (design D8 of us-178-document-co-editing). The name
// label shows for 3 s after the participant moved and on hover; nothing moves with a transition.

export const LABEL_MS = 3000

interface CursorUser {
  name: string
  color: string
  /** the palette index of the person: the design token is the color */
  colour?: number
}

const tokenOf = (user: CursorUser) => (user.colour === undefined ? user.color : colourVar(user.colour))

export function presenceCursors(awareness: Awareness) {
  const moved = new Map<number, number>()
  awareness.on('change', (change: { added: number[]; updated: number[] }) => {
    for (const id of [...change.added, ...change.updated]) moved.set(id, Date.now())
  })
  return Extension.create({
    name: 'oeaPresenceCursors',
    addProseMirrorPlugins() {
      return [
        yCursorPlugin(awareness, {
          // the document of the editor is replaced when the session joins; the own state keeps the number of the awareness
          awarenessStateFilter: (_current: number, other: number) => other !== awareness.clientID,
          cursorBuilder: (user: CursorUser, clientId: number) => {
            const caret = document.createElement('span')
            caret.className = 'oea-caret'
            caret.style.borderColor = tokenOf(user)
            caret.setAttribute('data-testid', 'remote-caret')
            const label = document.createElement('span')
            label.className = 'oea-caret-label'
            label.style.backgroundColor = tokenOf(user)
            label.textContent = user.name
            label.contentEditable = 'false'
            caret.appendChild(label)
            if (Date.now() - (moved.get(clientId) ?? 0) < LABEL_MS) {
              caret.classList.add('oea-caret-active')
              setTimeout(() => caret.classList.remove('oea-caret-active'), LABEL_MS)
            }
            return caret
          },
          selectionBuilder: (user: CursorUser) => ({
            class: 'oea-selection',
            style: `background-color: color-mix(in srgb, ${tokenOf(user)} 30%, transparent)`,
          }),
        }),
      ]
    },
  })
}
