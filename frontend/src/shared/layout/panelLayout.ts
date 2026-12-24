import { computed, reactive, ref } from 'vue'

// The layout of the main window (US-170, design D2 of us-170-main-window): the widths and the collapsed state of the
// explorer and the properties panel, kept per device. The chosen width is stored; the width shown follows from the window,
// so that the work area never becomes narrower than its minimum. Pure functions below, the state at the end.

export type PanelName = 'explorer' | 'properties'

/** Widths in px: default, minimum and maximum of each panel, the minimum of the work area and the strip of a collapsed panel. */
export const PANEL_LIMITS = {
  explorer: { default: 288, min: 200, max: 480 },
  properties: { default: 320, min: 260, max: 560 },
} as const
export const WORK_AREA_MIN = 480
export const STRIP_WIDTH = 40
/** The window width from which the panels stand beside the work area (the `lg` breakpoint of Tailwind, 64 rem). */
export const WIDE_WINDOW = 1024
/** The step of the arrow keys on the edge of a panel. */
export const KEY_STEP = 16
export const STORAGE_KEY = 'oea.layout.v1'

export interface PanelPrefs {
  width: number
  collapsed: boolean
}
export type LayoutPrefs = Record<PanelName, PanelPrefs>

export const defaultPrefs = (): LayoutPrefs => ({
  explorer: { width: PANEL_LIMITS.explorer.default, collapsed: false },
  properties: { width: PANEL_LIMITS.properties.default, collapsed: false },
})

/** Takes a width into the limits of the panel; a value that is no number gives the default. */
export function clampWidth(panel: PanelName, width: unknown): number {
  const limits = PANEL_LIMITS[panel]
  if (typeof width !== 'number' || !Number.isFinite(width) || width < 0) return limits.default
  return Math.min(limits.max, Math.max(limits.min, Math.round(width)))
}

/** Reads the stored layout; damaged JSON, missing keys, text and negative values fall back to the default. */
export function parsePrefs(raw: string | null | undefined): LayoutPrefs {
  const prefs = defaultPrefs()
  if (!raw) return prefs
  let data: unknown
  try {
    data = JSON.parse(raw)
  } catch {
    return prefs
  }
  if (typeof data !== 'object' || data === null) return prefs
  for (const panel of ['explorer', 'properties'] as const) {
    const entry = (data as Record<string, unknown>)[panel]
    if (typeof entry !== 'object' || entry === null) continue
    const { width, collapsed } = entry as Record<string, unknown>
    prefs[panel] = { width: clampWidth(panel, width), collapsed: collapsed === true }
  }
  return prefs
}

/** The width of a panel in the window: the strip when it is collapsed, else the chosen width or what the work area leaves. */
export interface ShownWidths {
  explorer: number
  properties: number
  workArea: number
}

/**
 * The widths shown at a window width (design D2): when the work area would be narrower than its minimum, first the
 * properties panel shrinks down to its minimum, then the explorer. A wider window shows the chosen widths again.
 */
export function shownWidths(windowWidth: number, prefs: LayoutPrefs): ShownWidths {
  let explorer = prefs.explorer.collapsed ? STRIP_WIDTH : prefs.explorer.width
  let properties = prefs.properties.collapsed ? STRIP_WIDTH : prefs.properties.width
  let excess = explorer + properties + WORK_AREA_MIN - windowWidth
  if (excess > 0 && !prefs.properties.collapsed) {
    const give = Math.min(excess, properties - PANEL_LIMITS.properties.min)
    properties -= give
    excess -= give
  }
  if (excess > 0 && !prefs.explorer.collapsed) {
    const give = Math.min(excess, explorer - PANEL_LIMITS.explorer.min)
    explorer -= give
  }
  return { explorer, properties, workArea: windowWidth - explorer - properties }
}

/** The widest a panel may become now: its maximum, and what keeps the work area at its minimum beside the other panel as shown. */
export function widthLimit(panel: PanelName, windowWidth: number, prefs: LayoutPrefs): number {
  const other = panel === 'explorer' ? 'properties' : 'explorer'
  const shown = shownWidths(windowWidth, prefs)
  const room = windowWidth - WORK_AREA_MIN - shown[other]
  return Math.max(PANEL_LIMITS[panel].min, Math.min(PANEL_LIMITS[panel].max, room))
}

/** The width after a drag or a key, taken into the limits of the panel and of the window. */
export function limitedWidth(panel: PanelName, wanted: number, windowWidth: number, prefs: LayoutPrefs): number {
  return Math.min(widthLimit(panel, windowWidth, prefs), Math.max(PANEL_LIMITS[panel].min, Math.round(wanted)))
}

// ---- the state of the window ----

function storage(): Storage | undefined {
  try {
    return typeof localStorage === 'undefined' ? undefined : localStorage
  } catch {
    return undefined
  }
}

function readStored(): LayoutPrefs {
  try {
    return parsePrefs(storage()?.getItem(STORAGE_KEY))
  } catch {
    return defaultPrefs()
  }
}

/** The layout of this device; read from the storage on first use. */
export const layout = reactive<LayoutPrefs>(readStored())

function persist(): void {
  try {
    storage()?.setItem(STORAGE_KEY, JSON.stringify({ explorer: layout.explorer, properties: layout.properties }))
  } catch {
    // without storage the layout works for the page
  }
}

/** Reads the storage again, for the tests and for a window that was open while another tab changed the layout. */
export function reloadLayout(): void {
  Object.assign(layout, readStored())
}

export function setWidth(panel: PanelName, width: number): void {
  layout[panel].width = clampWidth(panel, width)
  persist()
}

export function setCollapsed(panel: PanelName, collapsed: boolean): void {
  layout[panel].collapsed = collapsed
  persist()
}

export const windowWidth = ref(typeof window === 'undefined' ? WIDE_WINDOW : window.innerWidth)

function measure(): void {
  windowWidth.value = window.innerWidth
}

if (typeof window !== 'undefined') {
  window.addEventListener('resize', measure)
}

/** Whether the panels stand beside the work area (from 1,024 px) or lie over it (below). */
export const wide = computed(() => windowWidth.value >= WIDE_WINDOW)

/** The widths the panels show now. */
export const shown = computed(() => shownWidths(windowWidth.value, layout))

/** Tells the layout the window changed, for the tests. */
export function measureWindow(): void {
  measure()
}

// ---- below 1,024 px: the panels lie over the work area, at most one at a time (design D2) ----

/** The panel that lies over the work area; it does not change the stored state. */
export const overlay = ref<PanelName | undefined>()

export function openOverlay(panel: PanelName): void {
  overlay.value = panel
}

export function closeOverlay(): void {
  overlay.value = undefined
}

export function toggleOverlay(panel: PanelName): void {
  overlay.value = overlay.value === panel ? undefined : panel
}

/** Whether a panel can be seen: expanded beside the work area, or open over it. */
export function panelVisible(panel: PanelName): boolean {
  return wide.value ? !layout[panel].collapsed : overlay.value === panel
}

/** Shows the properties panel for what the person needs there: expands it, or opens it over the work area. */
export function revealProperties(): void {
  if (wide.value) setCollapsed('properties', false)
  else openOverlay('properties')
}
