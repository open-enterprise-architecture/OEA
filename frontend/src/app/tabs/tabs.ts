// The state of the tabs and the pure functions that change it (US-173, design D1, D2 and D5 of us-173-work-area-tabs).
// No router, no component: the controller (`tabController.ts`) holds one state and calls these functions.

export type Side = 0 | 1

export interface Tab {
  id: string
  /** the identity of the page: what makes two addresses the same tab (see `tabKey`) */
  key: string
  /** the address of the tab with its view state */
  address: string
  /** the title the page gave, else the stored one; empty until one is known */
  title: string
  side: Side
  /** the time of the last use; the tab used last on a side follows after closing */
  usedAt: number
}

export interface TabsState {
  tabs: Tab[]
  activeSide: Side
  /** the active tab of each side */
  active: [string | undefined, string | undefined]
  /** the share of the left side of the work area while two sides show */
  ratio: number
  /** the counter of the IDs */
  seq: number
}

export const START_KEY = '/'
export const DEFAULT_RATIO = 0.5
/** Each side is at least this wide (design D5); two sides show from twice this width. */
export const SIDE_MIN = 360
/** From this number of tabs the list of open pages has a search field (design D3). */
export const SEARCH_FROM = 10

export function emptyState(): TabsState {
  return { tabs: [], activeSide: 0, active: [undefined, undefined], ratio: DEFAULT_RATIO, seq: 0 }
}

// ---- identity ----

/** The part of a route the key depends on. */
export interface KeyedRoute {
  path: string
  query?: Record<string, unknown>
}

const ONE_PAGE = /^\/(metamodel|continuum)(\/|$)/

function normalizePath(path: string): string {
  let decoded = path
  try {
    decoded = decodeURI(path)
  } catch {
    // an address that does not decode stays as it is
  }
  return decoded.length > 1 ? decoded.replace(/\/+$/, '') || '/' : decoded
}

/**
 * The key of a page (design D1): the normalized path without query and trailing slash. The metamodel and the four pages of
 * the continuum are sections of one page and have one key each; the lineage includes its parameter `start`.
 */
export function tabKey(route: KeyedRoute): string {
  const path = normalizePath(route.path)
  const one = ONE_PAGE.exec(path)
  if (one) return `/${one[1]}`
  if (path === '/lineage') {
    const start = route.query?.start
    return typeof start === 'string' && start !== '' ? `/lineage?start=${start}` : '/lineage'
  }
  return path
}

/** Whether the address of a navigation names nothing beyond its key (design D2): no query except `from`, and the entry path of a one-page key. */
export function namesOnlyKey(route: KeyedRoute): boolean {
  const query = route.query ?? {}
  const extra = Object.keys(query).filter((name) => name !== 'from' && !(name === 'start' && tabKey(route).startsWith('/lineage?')))
  if (extra.length > 0) return false
  const path = normalizePath(route.path)
  return !ONE_PAGE.test(path) || path === tabKey(route)
}

// ---- reading ----

export const tabsOf = (state: TabsState, side: Side): Tab[] => state.tabs.filter((tab) => tab.side === side)
export const findTab = (state: TabsState, id: string | undefined): Tab | undefined => state.tabs.find((tab) => tab.id === id)
export const tabOfKey = (state: TabsState, key: string): Tab | undefined => state.tabs.find((tab) => tab.key === key)
export const hasSecondSide = (state: TabsState): boolean => state.tabs.some((tab) => tab.side === 1)

export function activeTab(state: TabsState): Tab | undefined {
  return findTab(state, state.active[state.activeSide])
}

/** Whether the start page, with the key `startKey`, is the only tab: it does not close then (design D3). */
export function isLastStart(state: TabsState, id: string, startKey: string = START_KEY): boolean {
  return state.tabs.length === 1 && state.tabs[0]!.id === id && state.tabs[0]!.key === startKey
}

// ---- changing ----

function copy(state: TabsState): TabsState {
  return { ...state, tabs: state.tabs.map((tab) => ({ ...tab })), active: [...state.active] as TabsState['active'] }
}

/** A state without an empty second side and with an active tab on every side that has tabs. */
export function normalize(input: TabsState): TabsState {
  const state = copy(input)
  if (!state.tabs.some((tab) => tab.side === 0) && state.tabs.length > 0) {
    state.tabs.forEach((tab) => (tab.side = 0))
    state.active = [state.active[1] ?? state.active[0], undefined]
  }
  for (const side of [0, 1] as const) {
    const own = tabsOf(state, side)
    if (own.length === 0) {
      state.active[side] = undefined
    } else if (!own.some((tab) => tab.id === state.active[side])) {
      state.active[side] = [...own].sort((a, b) => b.usedAt - a.usedAt)[0]!.id
    }
  }
  if (!hasSecondSide(state)) state.activeSide = 0
  return state
}

export interface OpenInput {
  key: string
  address: string
  title?: string
}

/**
 * Opens the page on the active side after the active tab, or activates the tab of its key as it is; the address of the
 * page is the one given. With `activate: false` the active tab stays.
 */
export function openTab(input: TabsState, page: OpenInput, now: number, options: { activate?: boolean; side?: Side; after?: string } = {}): TabsState {
  const state = copy(input)
  const existing = tabOfKey(state, page.key)
  const activate = options.activate ?? true
  if (existing) {
    existing.address = page.address
    if (page.title) existing.title = page.title
    if (activate) {
      existing.usedAt = now
      state.active[existing.side] = existing.id
      state.activeSide = existing.side
    }
    return normalize(state)
  }
  const side = options.side ?? (hasSecondSide(state) ? state.activeSide : 0)
  state.seq += 1
  const tab: Tab = { id: `t${state.seq}`, key: page.key, address: page.address, title: page.title ?? '', side, usedAt: activate ? now : 0 }
  const anchor = options.after ?? state.active[side]
  const at = anchor ? state.tabs.findIndex((other) => other.id === anchor) : -1
  state.tabs.splice(at >= 0 ? at + 1 : state.tabs.length, 0, tab)
  if (activate || !state.active[side]) {
    state.active[side] = tab.id
  }
  if (activate) state.activeSide = side
  return normalize(state)
}

export function activateTab(input: TabsState, id: string, now: number): TabsState {
  const tab = findTab(input, id)
  if (!tab) return input
  const state = copy(input)
  const own = findTab(state, id)!
  own.usedAt = now
  state.active[own.side] = id
  state.activeSide = own.side
  return state
}

/** Closes a tab; the tab used last on its side follows, and closing the last tab opens the start page. The start page alone stays. */
export function closeTab(input: TabsState, id: string, now: number, start: OpenInput): TabsState {
  if (!findTab(input, id) || isLastStart(input, id, start.key)) return input
  const state = copy(input)
  const closed = findTab(state, id)!
  state.tabs = state.tabs.filter((tab) => tab.id !== id)
  if (state.tabs.length === 0) {
    state.active = [undefined, undefined]
    return openTab(state, start, now)
  }
  if (state.active[closed.side] === id) state.active[closed.side] = undefined
  const next = normalize(state)
  if (!hasSecondSide(next)) next.activeSide = 0
  else if (!tabsOf(next, state.activeSide).length) next.activeSide = 0
  return next
}

/** Closes the given tabs (all but `id`); the caller names those whose inputs are clean or discarded. */
export function closeTabs(input: TabsState, ids: ReadonlySet<string>, keep: string): TabsState {
  const kept = findTab(input, keep)
  if (!kept) return input
  const state = copy(input)
  state.tabs = state.tabs.filter((tab) => tab.id === keep || !ids.has(tab.id))
  for (const side of [0, 1] as const) {
    if (state.active[side] && !findTab(state, state.active[side])) state.active[side] = undefined
  }
  state.active[kept.side] = keep
  state.activeSide = kept.side
  return normalize(state)
}

/** Moves a tab to a side (and to an index among that side's tabs) without any change to its page. With one tab in all nothing moves. */
export function moveTab(input: TabsState, id: string, side: Side, index?: number, now = 0): TabsState {
  const tab = findTab(input, id)
  if (!tab || input.tabs.length < 2) return input
  const state = copy(input)
  const moved = findTab(state, id)!
  const from = moved.side
  // the index counts the bar as it was shown, with the dragged tab in it: "before C" stays before C after the tab left its place
  const shown = input.tabs.filter((other) => other.side === side)
  const oldPosition = shown.findIndex((other) => other.id === id)
  const target = index !== undefined && oldPosition !== -1 && oldPosition < index ? index - 1 : index
  state.tabs = state.tabs.filter((other) => other.id !== id)
  moved.side = side
  const own = state.tabs.filter((other) => other.side === side)
  const anchor = target === undefined ? undefined : own[Math.min(target, own.length)]
  const at = anchor ? state.tabs.indexOf(anchor) : own.length ? state.tabs.indexOf(own[own.length - 1]!) + 1 : state.tabs.length
  state.tabs.splice(at, 0, moved)
  moved.usedAt = Math.max(moved.usedAt, now)
  state.active[side] = id
  if (state.active[from] === id) state.active[from] = undefined
  state.activeSide = side
  const result = normalize(state)
  // a side without tabs disappears and the other one takes its place
  if (!result.tabs.some((other) => other.side === side) && side === 1) result.activeSide = 0
  return result
}

/** The order of the tabs as one bar (narrow work area): first those of the left side, then those of the right. */
export function mergedOrder(state: TabsState): Tab[] {
  return [...tabsOf(state, 0), ...tabsOf(state, 1)]
}

/** The tab that has to be active when only one bar shows: the one of the active side. */
export function shownTabIds(state: TabsState, split: boolean): string[] {
  const ids = split ? [state.active[0], state.active[1]] : [state.active[state.activeSide]]
  return ids.filter((id): id is string => id !== undefined)
}

/** Sets a title; an empty one keeps the former. */
export function setTitle(input: TabsState, id: string, title: string): TabsState {
  const tab = findTab(input, id)
  if (!tab || !title || tab.title === title) return input
  const state = copy(input)
  findTab(state, id)!.title = title
  return state
}

/** The tab becomes another page (`replace` to another key, design D2). */
export function becomePage(input: TabsState, id: string, page: OpenInput): TabsState {
  const tab = findTab(input, id)
  if (!tab) return input
  const state = copy(input)
  const own = findTab(state, id)!
  own.key = page.key
  own.address = page.address
  own.title = page.title ?? ''
  return state
}

export function setAddress(input: TabsState, id: string, address: string): TabsState {
  const tab = findTab(input, id)
  if (!tab || tab.address === address) return input
  const state = copy(input)
  findTab(state, id)!.address = address
  return state
}

export function setRatio(input: TabsState, ratio: number): TabsState {
  return { ...input, ratio }
}

// ---- the ratio of two sides ----

/** The share of the left side that keeps both sides at least `SIDE_MIN` wide in a work area of the given width. */
export function clampRatio(ratio: number, width: number): number {
  if (!Number.isFinite(ratio) || width < 2 * SIDE_MIN) return DEFAULT_RATIO
  const min = SIDE_MIN / width
  return Math.min(1 - min, Math.max(min, ratio))
}

/** Whether two sides show: from 720 px of work area on (design D5). */
export const canSplit = (width: number): boolean => width >= 2 * SIDE_MIN
