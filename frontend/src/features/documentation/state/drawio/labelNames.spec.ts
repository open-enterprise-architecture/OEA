import { describe, expect, it } from 'vitest'
import type { MentionResolution, MentionResolver } from '../../../../shared/state/entityMention'
import { DELETED_COLOR, editorXml, locate, previewModel, savedXml } from './labelNames'

// The names in Draw.io labels (design D1, D3, D4 and D5 of us-180-drawio-label-names; US-180, REQ-070 AC11 to AC14).

const escapeAttribute = (value: string) => value.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/"/g, '&quot;').replace(/\n/g, '&#xa;')

interface ShapeOptions {
  html?: boolean
  tag?: string
}

/** A model with one shape `a` holding `label` and `mentions`; `html` puts `html=1` into the style (the default). */
function model(label: string, mentions: string | undefined, options: ShapeOptions = {}): string {
  const { html = true, tag = 'object' } = options
  const attributes = `label="${escapeAttribute(label)}"${mentions !== undefined ? ` oeaMentions="${escapeAttribute(mentions)}"` : ''}`
  const cell = `<mxCell style="${html ? 'html=1;' : ''}rounded=1" vertex="1" parent="1"><mxGeometry x="20" y="20" width="80" height="40" as="geometry"/></mxCell>`
  const shape = tag === 'mxCell'
    ? `<mxCell id="a" value="${escapeAttribute(label)}" ${mentions !== undefined ? `oeaMentions="${escapeAttribute(mentions)}" ` : ''}style="${html ? 'html=1' : ''}" vertex="1" parent="1"><mxGeometry as="geometry"/></mxCell>`
    : `<${tag} id="a" ${attributes}>${cell}</${tag}>`
  return `<mxGraphModel><root><mxCell id="0"/><mxCell id="1" parent="0"/>${shape}</root></mxGraphModel>`
}

function shape(xml: string): Element {
  return new DOMParser().parseFromString(xml, 'application/xml').getElementById?.('a') ?? new DOMParser().parseFromString(xml, 'application/xml').querySelector('[id="a"]')!
}
const labelOf = (xml: string) => shape(xml).getAttribute('label') ?? shape(xml).getAttribute('value')
const mentionsOf = (xml: string) => shape(xml).getAttribute('oeaMentions')

const resolved = (name: string, entityId = 1): MentionResolution => ({ status: 'resolved', name, entityId, deltaId: null })
const resolver = (known: Record<string, MentionResolution>): MentionResolver => (key) => known[key] ?? { status: 'pending' }
const CRM = '[[CRM-System#entity:12]]'

describe('locate', () => {
  it.each([
    ['the whole text', 'CRM-System', 'CRM-System', 0],
    ['text around', 'old CRM-System (Test)', 'CRM-System', 4],
    ['a space before a bracket', 'CRM-System (Test)', 'CRM-System', 0],
    ['a digit after, separated', 'CRM-System 2', 'CRM-System', 0],
    ['a no-break space in the label', 'Foo\u00a0Bar', 'Foo Bar', 0],
    ['brackets as spaces', 'Foo [x]', 'Foo  x ', 0],
    ['an ampersand', 'A & B', 'A & B', 0],
    ['a name of 1 character', 'x', 'x', 0],
    ['a name of 255 characters', 'n'.repeat(255), 'n'.repeat(255), 0],
  ])('finds the name in %s', (_label, text, name, start) => {
    expect(locate([text], [name])[0]).toEqual({ part: 0, start, end: start + name.length })
  })

  it.each([
    ['a letter before', 'xCRM-System', 'CRM-System'],
    ['a letter after', 'CRM-Systeme', 'CRM-System'],
    ['a digit after', 'CRM-System2', 'CRM-System'],
    ['a digit before', '2CRM-System', 'CRM-System'],
    ['another case', 'crm-system', 'CRM-System'],
    ['a different name', 'CRM', 'CRM-System'],
    ['an empty text', '', 'CRM-System'],
    ['a name of spaces', 'a b', '   '],
  ])('finds nothing with %s', (_label, text, name) => {
    expect(locate([text], [name])[0]).toBeUndefined()
  })

  it('gives the longer name its place first, so that "ERP" and "ERP Cloud" do not take each other', () => {
    expect(locate(['ERP ERP Cloud'], ['ERP', 'ERP Cloud'])).toEqual([
      { part: 0, start: 0, end: 3 },
      { part: 0, start: 4, end: 13 },
    ])
    expect(locate(['ERP Cloud'], ['ERP', 'ERP Cloud'])).toEqual([undefined, { part: 0, start: 0, end: 9 }])
  })

  it('gives the same entity twice two occurrences, and of three mentions the last two', () => {
    expect(locate(['ERP and ERP'], ['ERP', 'ERP'])).toEqual([{ part: 0, start: 0, end: 3 }, { part: 0, start: 8, end: 11 }])
    expect(locate(['ERP and ERP'], ['ERP', 'ERP', 'ERP'])).toEqual([undefined, { part: 0, start: 0, end: 3 }, { part: 0, start: 8, end: 11 }])
  })

  it('does not find a name that is split over two texts', () => {
    expect(locate(['CRM', '-System'], ['CRM-System'])[0]).toBeUndefined()
    expect(locate(['CRM', 'CRM-System'], ['CRM-System'])[0]).toEqual({ part: 1, start: 0, end: 10 })
  })
})

describe('previewModel', () => {
  const rename = resolver({ 'entity:12': resolved('Salesforce CRM', 12) })

  it('shows the current name and keeps the text around it', () => {
    const preview = previewModel(model('CRM-System (Test)', CRM), rename)
    expect(labelOf(preview.xml)).toBe('Salesforce CRM (Test)')
    expect(preview.deleted).toEqual([])
  })

  it('shows the current name in a label of HTML', () => {
    const preview = previewModel(model('<b>CRM-System</b><br>(Test)', CRM), rename)
    expect(labelOf(preview.xml)).toBe('<b>Salesforce CRM</b><br>(Test)')
  })

  it.each([['object'], ['UserObject']])('reads a shape stored as %s', (tag) => {
    expect(labelOf(previewModel(model('CRM-System', CRM, { tag }), rename).xml)).toBe('Salesforce CRM')
  })

  it('ignores oeaMentions on a plain cell', () => {
    const xml = model('CRM-System', CRM, { tag: 'mxCell' })
    expect(previewModel(xml, rename).xml).toBe(xml)
  })

  it.each([
    ['pending', resolver({})],
    ['the same name', resolver({ 'entity:12': resolved('CRM-System', 12) })],
  ])('returns the same string when nothing changes (%s)', (_name, resolve) => {
    const xml = model('CRM-System (Test)', CRM)
    expect(previewModel(xml, resolve).xml).toBe(xml)
  })

  it('returns XML without oeaMentions as the same string', () => {
    const xml = '<mxGraphModel><root><mxCell id="0"/><object id="a" label="x"><mxCell/></object></root></mxGraphModel>'
    expect(previewModel(xml, rename)).toEqual({ xml, deleted: [] })
  })

  it('returns text that is no XML as it is', () => {
    expect(previewModel('oeaMentions <<<', rename).xml).toBe('oeaMentions <<<')
  })

  it('shows the stored name of a deleted entity red and struck through, and lists it', () => {
    const preview = previewModel(model('CRM-System (Test)', CRM), resolver({ 'entity:12': { status: 'deleted' } }))
    expect(labelOf(preview.xml)).toBe(`<span style="color:${DELETED_COLOR};text-decoration:line-through">CRM-System</span> (Test)`)
    expect(preview.deleted).toEqual(['CRM-System'])
  })

  it('marks a deleted name in a label without html=1 and escapes the label as a whole', () => {
    const preview = previewModel(model('<i>CRM-System</i> & more', CRM, { html: false }), resolver({ 'entity:12': { status: 'deleted' } }))
    expect(labelOf(preview.xml)).toBe(`&lt;i&gt;<span style="color:${DELETED_COLOR};text-decoration:line-through">CRM-System</span>&lt;/i&gt; &amp; more`)
  })

  it('shows the name again, unmarked, after a restore', () => {
    const preview = previewModel(model('CRM-System', CRM), resolver({ 'entity:12': resolved('CRM-System', 12) }))
    expect(labelOf(preview.xml)).toBe('CRM-System')
    expect(preview.deleted).toEqual([])
  })

  it('does not mark or list a deleted entity whose name is not in the label', () => {
    const preview = previewModel(model('something else', CRM), resolver({ 'entity:12': { status: 'deleted' } }))
    expect(labelOf(preview.xml)).toBe('something else')
    expect(preview.deleted).toEqual([])
  })

  it.each([
    ['with html=1', true, '&lt;b&gt;A &amp; B&lt;/b&gt;'],
    ['without html=1', false, '&lt;b&gt;A &amp; B&lt;/b&gt;'],
  ])('shows a name with markup as typed %s', (_name, html, expected) => {
    const preview = previewModel(model('CRM-System', CRM, { html }), resolver({ 'entity:12': resolved('<b>A & B</b>', 12) }))
    expect(labelOf(preview.xml)).toBe(expected)
  })

  it('escapes the whole label without html=1 when it holds a mention, and keeps line breaks', () => {
    const preview = previewModel(model('<b>x</b>\nCRM-System', CRM, { html: false }), rename)
    expect(labelOf(preview.xml)).toBe('&lt;b&gt;x&lt;/b&gt;<br>Salesforce CRM')
  })

  it('replaces two entities, the same one twice and "ERP" with "ERP Cloud" each at its own place', () => {
    const mentions = '[[ERP#entity:1]][[ERP Cloud#entity:2]][[ERP#entity:1]]'
    const preview = previewModel(model('ERP ERP Cloud ERP', mentions), resolver({ 'entity:1': resolved('SAP', 1), 'entity:2': resolved('SAP Cloud', 2) }))
    expect(labelOf(preview.xml)).toBe('SAP SAP Cloud SAP')
  })

  it('leaves a second occurrence without a mention as it is', () => {
    const preview = previewModel(model('ERP and ERP', '[[ERP#entity:1]]'), resolver({ 'entity:1': resolved('SAP', 1) }))
    expect(labelOf(preview.xml)).toBe('SAP and ERP')
  })

  it('resolves a proposed entity by its delta key in lower case', () => {
    const uuid = 'AAAAAAAA-0000-4000-8000-000000000001'
    const preview = previewModel(model('Cloud', `[[Cloud#delta:${uuid}]]`), resolver({ [`delta:${uuid.toLowerCase()}`]: { status: 'resolved', name: 'Cloud 2', entityId: null, deltaId: uuid.toLowerCase() } }))
    expect(labelOf(preview.xml)).toBe('Cloud 2')
  })

  it.each([
    ['a name edited by hand', 'CRM'],
    ['a letter after', 'CRM-Systeme'],
    ['a digit after', 'CRM-System2'],
  ])('does not follow a rename when the label holds %s', (_name, label) => {
    expect(labelOf(previewModel(model(label, CRM), rename).xml)).toBe(label)
  })

  it('does not find a name split by formatting', () => {
    const xml = model('<b>CRM</b>-System', CRM)
    expect(previewModel(xml, rename).xml).toBe(xml)
  })

  it('takes a name of 255 characters and ignores one of 256', () => {
    const long = (length: number) => 'n'.repeat(length)
    const known = resolver({ 'entity:12': resolved('short', 12) })
    expect(labelOf(previewModel(model(long(255), `[[${long(255)}#entity:12]]`), known).xml)).toBe('short')
    const unchanged = model(long(256), `[[${long(256)}#entity:12]]`)
    expect(previewModel(unchanged, known).xml).toBe(unchanged)
  })

  it.each([
    ['2147483647', true],
    ['2147483648', false],
    ['0', false],
  ])('takes the entity ID %s: %s', (id, taken) => {
    const xml = model('CRM-System', `[[CRM-System#entity:${id}]]`)
    const result = previewModel(xml, resolver({ [`entity:${id}`]: resolved('Other', Number(id)) }))
    expect(labelOf(result.xml)).toBe(taken ? 'Other' : 'CRM-System')
  })

  it('ignores anything between and around valid mentions', () => {
    const xml = model('A B', `x [[A#entity:1]] junk [[bad#entity:0]][[B#entity:2]]`)
    const result = previewModel(xml, resolver({ 'entity:1': resolved('A2', 1), 'entity:2': resolved('B2', 2) }))
    expect(labelOf(result.xml)).toBe('A2 B2')
  })

  it('shows a rename of a name with a no-break space', () => {
    const preview = previewModel(model('Foo\u00a0Bar', '[[Foo Bar#entity:1]]'), resolver({ 'entity:1': resolved('Baz', 1) }))
    expect(labelOf(preview.xml)).toBe('Baz')
  })
})

describe('editorXml', () => {
  const rename = resolver({ 'entity:12': resolved('Salesforce CRM', 12) })

  it('writes the current name into the label and into oeaMentions', () => {
    const xml = editorXml(model('CRM-System (Test)', CRM), rename)
    expect(labelOf(xml)).toBe('Salesforce CRM (Test)')
    expect(mentionsOf(xml)).toBe('[[Salesforce CRM#entity:12]]')
  })

  it('writes a name with markup as text into a label without html=1, and escaped into one with', () => {
    const known = resolver({ 'entity:12': resolved('<b>A & B</b>', 12) })
    expect(labelOf(editorXml(model('CRM-System', CRM, { html: false }), known))).toBe('<b>A & B</b>')
    expect(labelOf(editorXml(model('CRM-System', CRM), known))).toBe('&lt;b&gt;A &amp; B&lt;/b&gt;')
  })

  it('keeps the stored name of a deleted entity, unmarked, and its mention', () => {
    const xml = model('CRM-System', CRM)
    expect(editorXml(xml, resolver({ 'entity:12': { status: 'deleted' } }))).toBe(xml)
  })

  it('keeps the names while they are not resolved', () => {
    const xml = model('CRM-System', CRM)
    expect(editorXml(xml, resolver({}))).toBe(xml)
  })

  it('leaves the attribute of a mention whose name is no longer in the label as it is', () => {
    const xml = editorXml(model('CRM', `${CRM}[[ERP#entity:1]]`), resolver({ 'entity:12': resolved('X', 12), 'entity:1': resolved('SAP', 1) }))
    expect(mentionsOf(xml)).toBe(`${CRM}[[ERP#entity:1]]`)
  })

  it('returns XML without oeaMentions as the same string', () => {
    const xml = model('CRM-System', undefined)
    expect(editorXml(xml, rename)).toBe(xml)
  })

  it('opens with the current name, and saving as it is keeps the mention', () => {
    const opened = editorXml(model('CRM-System', CRM), rename)
    expect(mentionsOf(savedXml(opened))).toBe('[[Salesforce CRM#entity:12]]')
  })
})

describe('savedXml', () => {
  it.each([
    ['text before and after', 'old CRM-System (Test)'],
    ['the name alone', 'CRM-System'],
    ['a line break after', 'CRM-System<br>x'],
  ])('keeps the mention when the label holds the name with %s', (_name, label) => {
    const xml = model(label, CRM)
    expect(savedXml(xml)).toBe(xml)
  })

  it.each([
    ['a shortened name', 'CRM'],
    ['a letter after', 'CRM-Systeme'],
    ['a digit after', 'CRM-System2'],
    ['another name', 'Salesforce'],
    ['an empty label', ''],
  ])('removes the mention and the attribute when the label holds %s', (_name, label) => {
    const xml = savedXml(model(label, CRM))
    expect(mentionsOf(xml)).toBeNull()
    expect(labelOf(xml)).toBe(label)
  })

  it('removes only the mention whose name is gone', () => {
    const xml = savedXml(model('ERP and CRM', `${CRM}[[ERP#entity:1]]`))
    expect(mentionsOf(xml)).toBe('[[ERP#entity:1]]')
  })

  it('keeps the entity chosen last when another one of the same name was chosen in its place', () => {
    const saved = savedXml(model('CRM-System', `${CRM}[[CRM-System#entity:99]]`))
    expect(mentionsOf(saved)).toBe('[[CRM-System#entity:99]]')
    expect(labelOf(previewModel(saved, resolver({ 'entity:12': { status: 'deleted' }, 'entity:99': resolved('Salesforce CRM', 99) })).xml)).toBe('Salesforce CRM')
  })

  it('removes a mention in a label without html=1 too', () => {
    expect(mentionsOf(savedXml(model('CRM', CRM, { html: false })))).toBeNull()
  })

  it('returns XML without oeaMentions as the same string', () => {
    const xml = model('CRM', undefined)
    expect(savedXml(xml)).toBe(xml)
  })
})

describe('the color of a deleted name', () => {
  function luminance(hex: string): number {
    const channel = (offset: number) => {
      const value = parseInt(hex.slice(offset, offset + 2), 16) / 255
      return value <= 0.03928 ? value / 12.92 : ((value + 0.055) / 1.055) ** 2.4
    }
    return 0.2126 * channel(1) + 0.7152 * channel(3) + 0.0722 * channel(5)
  }

  it('has a contrast of at least 4.5:1 on the white ground of the preview', () => {
    const ratio = (luminance('#ffffff') + 0.05) / (luminance(DELETED_COLOR) + 0.05)
    expect(ratio).toBeGreaterThanOrEqual(4.5)
  })
})
