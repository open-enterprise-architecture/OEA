import { reactive } from 'vue'

// Whether the canvas shows its grid (US-121, design D2 of us-121-canvas-grid): one entry per device that all canvases of the page
// share. Snapping does not depend on it. Damaged or blocked storage gives the default and never an error.

export const GRID_STORAGE_KEY = 'oea.canvas-grid.v1'

export interface GridPrefs {
  shown: boolean
}

export const defaultGridPrefs = (): GridPrefs => ({ shown: true })

/** Reads the stored entry; damaged JSON, a missing key and a value that is no boolean give the default. */
export function parseGridPrefs(raw: string | null | undefined): GridPrefs {
  if (!raw) return defaultGridPrefs()
  try {
    const data: unknown = JSON.parse(raw)
    if (typeof data === 'object' && data !== null && typeof (data as Record<string, unknown>).shown === 'boolean') {
      return { shown: (data as { shown: boolean }).shown }
    }
  } catch {
    // damaged: the default
  }
  return defaultGridPrefs()
}

function storage(): Storage | undefined {
  try {
    return typeof localStorage === 'undefined' ? undefined : localStorage
  } catch {
    return undefined
  }
}

function readStored(): GridPrefs {
  try {
    return parseGridPrefs(storage()?.getItem(GRID_STORAGE_KEY))
  } catch {
    return defaultGridPrefs()
  }
}

/** The entry of this device; read from the storage on first use. */
export const gridPrefs = reactive<GridPrefs>(readStored())

/** Reads the storage again, for the specs. */
export function reloadGridPrefs(): void {
  Object.assign(gridPrefs, readStored())
}

export function setGridShown(shown: boolean): void {
  gridPrefs.shown = shown
  try {
    storage()?.setItem(GRID_STORAGE_KEY, JSON.stringify({ shown }))
  } catch {
    // without storage the entry works for the page
  }
}
