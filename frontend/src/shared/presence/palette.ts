// The palette and the short forms of the display of presence, shared by the diagram header and the presence of objects
// (US-161, US-168; design D4, D8 of us-168-presence-and-concurrent-editing). Imports nothing from `features/`.

/** Avatars shown in a header before the rest goes into the list behind "+N". */
export const MAX_AVATARS = 5

/** The CSS color of a participant: the design token of its palette index (`--oea-collab-1` to `--oea-collab-12`). */
export function colourVar(colour: number): string {
  return `var(--oea-collab-${(((colour % 12) + 12) % 12) + 1})`
}

/** Up to two initials of a display name: the first letters of the first two words, or the first two letters of one word. */
export function initials(displayName: string): string {
  const words = displayName.trim().split(/\s+/).filter((word) => word.length > 0)
  if (words.length === 0) {
    return '?'
  }
  const letters = words.length === 1 ? Array.from(words[0]).slice(0, 2) : [Array.from(words[0])[0], Array.from(words[1])[0]]
  return letters.join('').toLocaleUpperCase()
}
