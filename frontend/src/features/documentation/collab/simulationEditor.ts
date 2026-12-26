import * as Y from 'yjs'
import { editorCodec } from './editorCodec'
import type { SimClient, World } from './simulation'
import type { Ledger } from './simulationOps'

// The edits of the random runs with the real codec of the editor (review 1, B11): the schema of the chapter with lists, code
// blocks and tables, `updateYFragment` for every change. The people edit the Markdown of the document: a word typed or deleted,
// a list item, a table row, a line of code. Shared by the runs of the session with and without restored sessions.

export const CHAPTER = 'c1'
export const codec = editorCodec()
export const INITIAL = '# alpha\n\nbeta gamma\n\n- delta\n- epsilon\n\n| h1 | h2 |\n| -- | -- |\n| a1 | b1 |\n\n```\ncode1\n```'
export const INITIAL_WORDS = ['alpha', 'beta', 'gamma', 'delta', 'epsilon', 'h1', 'h2', 'a1', 'b1', 'code1']

/**
 * The words the people typed: `c0w12`, `ext3` and the like. Two people who write at the same place at the same moment
 * may end up without a space between them (`c0w12c1w3`), as in every shared text; both words are there. A word that was
 * cut does not match any more and counts as lost.
 */
export const TYPED = /c\d+w\d+|ext\d+/g

export function serverText(world: World): string | null {
  const state = world.server.states.get(CHAPTER)
  if (!state) return null
  const doc = new Y.Doc()
  if (state.snapshot) Y.applyUpdate(doc, state.snapshot)
  for (const row of state.rows) Y.applyUpdate(doc, row.bytes)
  return codec.toMarkdown(doc)
}

export function typedIn(markdown: string): Map<string, number> {
  const counted = new Map<string, number>()
  for (const word of markdown.match(TYPED) ?? []) counted.set(word, (counted.get(word) ?? 0) + 1)
  return counted
}

/** One edit of a person on the Markdown of the document. */
/**
 * `keep` is the number of words a line keeps at least after a deletion. With 1 a person never empties a line in their own view; with
 * the number of people at work, no set of concurrent deletions of single words can empty it either. An emptied block cannot be
 * written as Markdown, so the next edit through Markdown of somebody else removes the block and with it a word typed into it
 * meanwhile; that loss belongs to the edits of these tests, not to the session.
 */
export function edit(world: World, client: SimClient, ledger: Ledger, keep = 1): void {
  const session = client.session
  if (!session.editable) return
  const rnd = world.rnd
  const markdown = codec.toMarkdown(session.doc)
  const blocks = markdown === '' ? [] : markdown.split('\n\n')
  const roll = rnd()
  let next: string
  if (blocks.length === 0 || roll < 0.06) {
    // a new paragraph
    blocks.splice(Math.floor(rnd() * (blocks.length + 1)), 0, `${ledger.word(client.name)}`)
    next = blocks.join('\n\n')
  } else if (roll < 0.12) {
    // a new list item or a new table row, where the block is one
    const index = Math.floor(rnd() * blocks.length)
    const lines = blocks[index]!.split('\n')
    if (lines[0]!.startsWith('- ')) lines.splice(1 + Math.floor(rnd() * lines.length), 0, `- ${ledger.word(client.name)}`)
    else if (lines[0]!.startsWith('|')) {
      const cells = lines[0]!.split('|').length - 2
      lines.push(`| ${Array.from({ length: cells }, () => ledger.word(client.name)).join(' | ')} |`)
    } else lines.push(ledger.word(client.name))
    blocks[index] = lines.join('\n')
    next = blocks.join('\n\n')
  } else {
    const index = Math.floor(rnd() * blocks.length)
    const lines = blocks[index]!.split('\n')
    const candidates = lines.map((_line, at) => at).filter((at) => !/^(```|\| -+)/.test(lines[at]!.trim()) && !/^\|\s*-/.test(lines[at]!))
    if (candidates.length === 0) return
    const at = candidates[Math.floor(rnd() * candidates.length)]!
    const line = lines[at]!
    const typed = [...line.matchAll(/\b(?:c\d+w\d+|ext\d+|alpha|beta|gamma|delta|epsilon|h1|h2|a1|b1|code1)\b/g)]
    // a node is never emptied: a person who deletes the last word of an item takes the whole item away, which is another edit
    if (roll < 0.7 || typed.length <= keep) {
      // insert before the first word of the line text (after a list mark, a heading mark or a table border)
      const start = /^(?:#+ |[-*+] |\d+\. |\| )?/.exec(line)![0].length
      lines[at] = `${line.slice(0, start)}${ledger.word(client.name)} ${line.slice(start)}`
    } else {
      const pick = typed[Math.floor(rnd() * typed.length)]!
      // a word that a person wrote is deleted; only the words of the people are counted as deleted
      if (TYPED.test(pick[0])) ledger.deleted.add(pick[0])
      TYPED.lastIndex = 0
      lines[at] = `${line.slice(0, pick.index)}${line.slice(pick.index! + pick[0].length)}`.replace(/\s{2,}/g, ' ')
      if (!(INITIAL_WORDS as string[]).includes(pick[0])) ledger.deletedAt.set(pick[0], `${world.time.now()} ${client.name}`)
    }
    blocks[index] = lines.join('\n')
    next = blocks.join('\n\n')
  }
  codec.applyMarkdown(session.doc, next)
}
