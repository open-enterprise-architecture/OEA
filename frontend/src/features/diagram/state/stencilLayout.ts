import { computed, reactive, type Ref } from 'vue'

// The width and the collapsed state of the stencil list beside the canvas (US-171, design D3 of us-171-stencil-list), one entry
// per device that all diagrams share. The chosen width is stored; the width shown follows from the space the canvas column has, so
// that the canvas keeps its minimum. Pure functions first, the state at the end.

/** Widths in px. */
export const STENCIL_LIMITS = { default: 200, min: 160, max: 360 } as const
/** The canvas beside the list is at least this wide. */
export const CANVAS_MIN = 280
/** The collapsed strip with the button to expand the list. */
export const STENCIL_STRIP = 40
/** Below this space for list and canvas the list lies over the canvas. */
export const STENCIL_OVER_BELOW = STENCIL_LIMITS.min + CANVAS_MIN
/** The step of an arrow key on the edge. */
export const STENCIL_KEY_STEP = 16
export const STENCIL_STORAGE_KEY = 'oea.stencils.v1'

export interface StencilPrefs {
  width: number
  collapsed: boolean
}

export const defaultStencilPrefs = (): StencilPrefs => ({ width: STENCIL_LIMITS.default, collapsed: false })

/** Takes a width into the limits; a value that is no number gives the default. */
export function clampStencilWidth(width: unknown): number {
  if (typeof width !== 'number' || !Number.isFinite(width) || width < 0) return STENCIL_LIMITS.default
  return Math.min(STENCIL_LIMITS.max, Math.max(STENCIL_LIMITS.min, Math.round(width)))
}

/** Reads the stored entry; damaged JSON, missing keys, text and negative values fall back to the default. */
export function parseStencilPrefs(raw: string | null | undefined): StencilPrefs {
  const prefs = defaultStencilPrefs()
  if (!raw) return prefs
  let data: unknown
  try {
    data = JSON.parse(raw)
  } catch {
    return prefs
  }
  if (typeof data !== 'object' || data === null) return prefs
  const { width, collapsed } = data as Record<string, unknown>
  return { width: clampStencilWidth(width), collapsed: collapsed === true }
}

/** Whether the list stands beside the canvas; `undefined` (not measured yet) counts as beside. */
export function stencilsBeside(space: number | undefined): boolean {
  return space === undefined || space >= STENCIL_OVER_BELOW
}

/** The widest the list may be now: its maximum, and what keeps the canvas at 280 px. */
export function stencilWidthLimit(space: number | undefined): number {
  if (space === undefined) return STENCIL_LIMITS.max
  return Math.max(STENCIL_LIMITS.min, Math.min(STENCIL_LIMITS.max, Math.floor(space - CANVAS_MIN)))
}

/** The width shown beside the canvas: the chosen width within what the space leaves. */
export function shownStencilWidth(space: number | undefined, chosen: number): number {
  return Math.min(chosen, stencilWidthLimit(space))
}

/** The width of the list over the canvas: the chosen width, and room for the strip beside it. */
export function overStencilWidth(space: number | undefined, chosen: number): number {
  if (space === undefined) return chosen
  return Math.max(0, Math.min(chosen, space - STENCIL_STRIP - 8))
}

// ---- the state of the device ----

function storage(): Storage | undefined {
  try {
    return typeof localStorage === 'undefined' ? undefined : localStorage
  } catch {
    return undefined
  }
}

function readStored(): StencilPrefs {
  try {
    return parseStencilPrefs(storage()?.getItem(STENCIL_STORAGE_KEY))
  } catch {
    return defaultStencilPrefs()
  }
}

/** The entry of this device; read from the storage on first use. */
export const stencilPrefs = reactive<StencilPrefs>(readStored())

function persist(): void {
  try {
    storage()?.setItem(STENCIL_STORAGE_KEY, JSON.stringify({ width: stencilPrefs.width, collapsed: stencilPrefs.collapsed }))
  } catch {
    // without storage the entry works for the page
  }
}

/** Reads the storage again, for the specs and for a window that was open while another tab changed the entry. */
export function reloadStencilPrefs(): void {
  Object.assign(stencilPrefs, readStored())
}

export function setStencilWidth(width: number): void {
  stencilPrefs.width = clampStencilWidth(width)
  persist()
}

export function setStencilsCollapsed(collapsed: boolean): void {
  stencilPrefs.collapsed = collapsed
  persist()
}

/** The layout of the list for the space of one canvas column. */
export function useStencilLayout(space: Ref<number | undefined>) {
  const beside = computed(() => stencilsBeside(space.value))
  const width = computed(() => shownStencilWidth(space.value, stencilPrefs.width))
  const limit = computed(() => stencilWidthLimit(space.value))
  return { beside, width, limit }
}
