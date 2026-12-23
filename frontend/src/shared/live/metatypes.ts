// Which entity types a view lists (design D7 of us-167-live-views): a hint names the concrete type of the changed
// entity, a catalog of a base type lists the entities of its derived types too.

/** The IDs of the roots and of every metatype derived from one of them, directly or indirectly. */
export function familyOf(roots: Iterable<string>, metatypes: Array<{ id: string; baseMetatypeId?: string | null }>): Set<string> {
  const family = new Set<string>(roots)
  let grown = true
  while (grown) {
    grown = false
    for (const metatype of metatypes) {
      if (!family.has(metatype.id) && metatype.baseMetatypeId && family.has(metatype.baseMetatypeId)) {
        family.add(metatype.id)
        grown = true
      }
    }
  }
  return family
}
