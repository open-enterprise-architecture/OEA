import * as Y from 'yjs'
import { FRAGMENT } from './codec'
import type { SimClient, World } from './simulation'

/** What the random clients typed and deleted: every word is unique, so the end result can be checked word by word. */
export class Ledger {
  readonly inserted = new Set<string>()

  readonly deleted = new Set<string>()

  readonly gone = new Set<string>()

  readonly deletedAt = new Map<string, string>()

  /** Words that reached the shared text of the client that typed them; the probe starts to look from then on. */
  readonly known = new Set<string>()

  private counter = 0

  word(prefix: string): string {
    const word = `${prefix}${++this.counter}`
    this.inserted.add(word)
    return word
  }
}

function paragraphsOf(doc: Y.Doc): Y.XmlElement[] {
  return doc.getXmlFragment(FRAGMENT).toArray().filter((node): node is Y.XmlElement => node instanceof Y.XmlElement)
}

function textOf(paragraph: Y.XmlElement): Y.XmlText {
  let text = paragraph.get(0) as Y.XmlText | undefined
  if (!text) {
    text = new Y.XmlText()
    paragraph.insert(0, [text])
  }
  return text
}

/** One edit of a person: a word typed, a word deleted or a paragraph added. */
export function edit(world: World, client: SimClient, ledger: Ledger): void {
  const session = client.session
  if (!session.editable) return
  const doc = session.doc
  const rnd = world.rnd
  const paragraphs = paragraphsOf(doc)
  const roll = rnd()
  if (paragraphs.length === 0 || roll < 0.08) {
    const word = ledger.word(client.name)
    const paragraph = new Y.XmlElement('p')
    const text = new Y.XmlText()
    text.insert(0, `${word} `)
    paragraph.insert(0, [text])
    const fragment = doc.getXmlFragment(FRAGMENT)
    fragment.insert(Math.floor(rnd() * (fragment.length + 1)), [paragraph])
    return
  }
  const paragraph = paragraphs[Math.floor(rnd() * paragraphs.length)]!
  const text = textOf(paragraph)
  const content = text.toString()
  if (roll < 0.7 || content.trim() === '') {
    const starts = [0, ...[...content.matchAll(/\s+(?=\S)/g)].map((match) => match.index! + match[0].length)]
    const at = starts[Math.floor(rnd() * starts.length)]!
    text.insert(at, `${ledger.word(client.name)} `)
    return
  }
  const words = [...content.matchAll(/\S+\s?/g)]
  const pick = words[Math.floor(rnd() * words.length)]!
  ledger.deleted.add(pick[0].trim())
  ledger.deletedAt.set(pick[0].trim(), `${world.time.now()} ${client.name}`)
  world.trace?.push(`${world.time.now()} ${client.name} DELETE ${JSON.stringify(pick[0])} at ${pick.index} of ${JSON.stringify(content)} paragraphs=${paragraphs.length} doc=${JSON.stringify(doc.getXmlFragment(FRAGMENT).toString())}`)
  text.delete(pick.index!, pick[0].length)
}

/** The words of a Markdown text. */
export function wordsOf(markdown: string): string[] {
  return markdown.split(/\s+/).filter((word) => word.length > 0)
}
