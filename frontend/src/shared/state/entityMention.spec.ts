import { describe, expect, it } from 'vitest'
import {
  collectMentionKeys,
  entityMentionAtStart,
  entityMentionText,
  isEntityId,
  matchEntityMention,
  mentionKey,
  mentionName,
} from './entityMention'

// spec repository/documentation-rendering "Entity mentions" (design D1 of us-073-entity-mentions)
const DELTA = '0b9f1a52-6d2e-4c1e-9a53-5b6f3c2d7e81'
const mention = (name: string, target = 'entity:7') => `[[${name}#${target}]]`

describe('matchEntityMention', () => {
  it.each([
    ['a name of 1 character', 'A', true],
    ['a name of 255 characters', 'n'.repeat(255), true],
    ['a name of 0 characters', '', false],
    ['a name of 256 characters', 'n'.repeat(256), false],
    ['a name with a #', 'Part #2', true],
    ['a name with a [', 'a[b', false],
    ['a name with a ]', 'a]b', false],
    ['a name with a |', 'a|b', false],
    ['a name with a line break', 'a\nb', false],
    ['a name with a carriage return', 'a\rb', false],
    ['a name with markup', '<script>x</script>', true],
  ])('%s: %s', (_label, name, recognized) => {
    expect(matchEntityMention(mention(name), 0)?.name).toBe(recognized ? name : undefined)
  })

  it.each([
    ['1', true],
    ['7', true],
    ['2147483647', true],
    ['0', false],
    ['01', false],
    ['2147483648', false],
    ['9999999999', false],
    ['12345678901', false],
    ['-1', false],
    ['1a', false],
  ])('the entity ID %s: %s', (id, recognized) => {
    expect(matchEntityMention(mention('A', `entity:${id}`), 0)?.entityId ?? undefined).toBe(recognized ? Number(id) : undefined)
  })

  it.each([
    ['a lower-case UUID', DELTA, true],
    ['an upper-case UUID', DELTA.toUpperCase(), true],
    ['an ID of 35 characters', DELTA.slice(0, -1), false],
    ['an ID of 37 characters', `${DELTA}0`, false],
    ['an ID that is not hexadecimal', DELTA.replace('0b9f', '0bzf'), false],
  ])('the delta: %s', (_label, id, recognized) => {
    expect(matchEntityMention(mention('A', `delta:${id}`), 0)?.deltaId ?? undefined).toBe(recognized ? id : undefined)
  })

  it('takes the last #entity: or #delta: as the end of the name', () => {
    expect(matchEntityMention('[[A#entity:3 and #entity:5]]', 0)).toMatchObject({ name: 'A#entity:3 and ', entityId: 5 })
    expect(matchEntityMention('[[A #delta:x#entity:5]]', 0)).toMatchObject({ name: 'A #delta:x', entityId: 5 })
  })

  it('matches at the position only', () => {
    const text = `see ${mention('A')} here`
    expect(matchEntityMention(text, 0)).toBeUndefined()
    expect(matchEntityMention(text, 4)?.raw).toBe(mention('A'))
  })

  it('anchors the editor pattern at the start', () => {
    expect(entityMentionAtStart(mention('A'))?.entityId).toBe(7)
    expect(entityMentionAtStart(` ${mention('A')}`)).toBeUndefined()
    expect(entityMentionAtStart(mention('A', 'entity:2147483648'))).toBeUndefined()
  })
})

describe('the source of a mention', () => {
  it('replaces [, ], | and line breaks of a name by a space and keeps 255 characters', () => {
    expect(mentionName('A[B]C|D\nE\rF')).toBe('A B C D E F')
    expect(mentionName('n'.repeat(255))).toHaveLength(255)
    expect(mentionName('n'.repeat(256))).toHaveLength(255)
  })

  it('writes and keys the two forms', () => {
    expect(entityMentionText('CRM', { entityId: 5 })).toBe('[[CRM#entity:5]]')
    expect(entityMentionText('Portal', { deltaId: DELTA })).toBe(`[[Portal#delta:${DELTA}]]`)
    expect(mentionKey({ entityId: 5 })).toBe('entity:5')
    expect(mentionKey({ deltaId: DELTA.toUpperCase() })).toBe(`delta:${DELTA}`)
  })

  it('accepts an entity ID from 1 to 2147483647 only', () => {
    expect(['1', '2147483647'].every(isEntityId)).toBe(true)
    expect(['0', '01', '2147483648', 'a', ''].some(isEntityId)).toBe(false)
  })

  it('collects the distinct keys of the texts in the order of their first appearance', () => {
    const texts = [`${mention('A', 'entity:3')} ${mention('B', `delta:${DELTA.toUpperCase()}`)} ${mention('A', 'entity:3')}`, `x ${mention('C', 'entity:1')} [[bad#entity:0]]`, 'no mention']
    expect(collectMentionKeys(texts)).toEqual(['entity:3', `delta:${DELTA}`, 'entity:1'])
  })
})
