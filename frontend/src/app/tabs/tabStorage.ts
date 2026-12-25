// The tabs kept for a reload (US-173 AC6, design D4 of us-173-work-area-tabs): `sessionStorage` under `oea.tabs.v1`, one entry
// per browser tab. Written at most every 250 ms and on `pagehide`; without storage the tabs work until the reload.
import { DEFAULT_RATIO, normalize, type Side, type Tab, type TabsState } from './tabs'

export const TABS_STORAGE_KEY = 'oea.tabs.v1'
/** Two changes less than this apart are written once. */
export const WRITE_DELAY_MS = 250

interface StoredTab {
  address: string
  title: string
  side: Side
}

interface Stored {
  person: string
  tabs: StoredTab[]
  activeSide: Side
  active: [number | null, number | null]
  ratio: number
}

function storage(): Storage | undefined {
  try {
    return typeof sessionStorage === 'undefined' ? undefined : sessionStorage
  } catch {
    return undefined
  }
}

export function serialize(state: TabsState, person: string): string {
  const index = (id: string | undefined) => {
    const at = state.tabs.findIndex((tab) => tab.id === id)
    return at < 0 ? null : at
  }
  const stored: Stored = {
    person,
    tabs: state.tabs.map((tab) => ({ address: tab.address, title: tab.title, side: tab.side })),
    activeSide: state.activeSide,
    active: [index(state.active[0]), index(state.active[1])],
    ratio: state.ratio,
  }
  return JSON.stringify(stored)
}

/** What a stored tab may be turned into: the key of its address, or undefined for an address that names no page of the frame. */
export type KeyOf = (address: string) => string | undefined

/** The address a stored address is replaced by, e.g. the portal page for a page of the work area; the stored title is dropped then. */
export type Rewrite = (address: string) => string

/**
 * Reads the stored tabs. Damaged JSON, another person, an address without a route and one that leads to a page without the
 * frame are dropped (design D4); a state without a valid tab is `undefined`.
 */
export function parse(raw: string | null | undefined, person: string, keyOf: KeyOf, rewrite: Rewrite = (address) => address): TabsState | undefined {
  if (!raw) return undefined
  let data: unknown
  try {
    data = JSON.parse(raw)
  } catch {
    return undefined
  }
  if (typeof data !== 'object' || data === null) return undefined
  const stored = data as Partial<Stored>
  if (stored.person !== person || !Array.isArray(stored.tabs)) return undefined
  const tabs: Tab[] = []
  const survivors = new Map<number, string>()
  const keys = new Set<string>()
  stored.tabs.forEach((entry, at) => {
    if (typeof entry !== 'object' || entry === null || typeof entry.address !== 'string') return
    const address = rewrite(entry.address)
    const key = keyOf(address)
    if (key === undefined || keys.has(key)) return
    keys.add(key)
    const id = `t${tabs.length + 1}`
    survivors.set(at, id)
    const title = address === entry.address && typeof entry.title === 'string' ? entry.title : ''
    tabs.push({ id, key, address, title, side: entry.side === 1 ? 1 : 0, usedAt: 0 })
  })
  if (tabs.length === 0) return undefined
  const pick = (value: unknown) => (typeof value === 'number' ? survivors.get(value) : undefined)
  const ratio = typeof stored.ratio === 'number' && Number.isFinite(stored.ratio) && stored.ratio > 0 && stored.ratio < 1 ? stored.ratio : DEFAULT_RATIO
  const state: TabsState = {
    tabs,
    activeSide: stored.activeSide === 1 ? 1 : 0,
    active: [pick(stored.active?.[0]), pick(stored.active?.[1])],
    ratio,
    seq: tabs.length,
  }
  return normalize(state)
}

export function read(person: string, keyOf: KeyOf, rewrite?: Rewrite): TabsState | undefined {
  try {
    return parse(storage()?.getItem(TABS_STORAGE_KEY), person, keyOf, rewrite)
  } catch {
    return undefined
  }
}

export function write(state: TabsState, person: string): void {
  try {
    storage()?.setItem(TABS_STORAGE_KEY, serialize(state, person))
  } catch {
    // without storage the tabs work until the reload
  }
}

export function clear(): void {
  try {
    storage()?.removeItem(TABS_STORAGE_KEY)
  } catch {
    // nothing to delete
  }
}

