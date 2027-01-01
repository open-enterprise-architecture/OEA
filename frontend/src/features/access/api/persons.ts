import type { components } from '../../../shared/api/generated/schema'
import { api, orThrow, type Outcome } from '../../../shared/api/client'

// The persons of SCR-075 (US-185, design D8 of us-185-export-personal-data): the accounts and the persons who exist only in the
// architecture.

export type Person = components['schemas']['Person']
export type PersonElementList = components['schemas']['PersonElementList']

/** GET /admin/persons: the accounts of people, without service accounts, by name. */
export async function fetchPersons(fetchFn: typeof fetch = fetch): Promise<Person[]> {
  const persons = await orThrow(await api(fetchFn).get('/admin/persons'))
  return persons.filter((person) => person.personType === 'human').sort((a, b) => a.name.localeCompare(b.name) || a.id - b.id)
}

/** GET /admin/person-elements: up to 50 persons without an account whose name contains the text (2 to 100 characters). */
export function searchPersonElements(q: string, fetchFn: typeof fetch = fetch): Promise<Outcome<PersonElementList>> {
  return api(fetchFn).get('/admin/person-elements', { query: { q } })
}
