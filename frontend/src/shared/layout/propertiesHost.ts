import type { InjectionKey, ShallowRef } from 'vue'

/**
 * The element of the properties panel that takes the panels of a diagram canvas (US-170, design D7 of us-170-main-window).
 * The main window provides the ref, the properties panel sets it, the canvas of the diagram page teleports its panels into
 * it. It exists while the panel is collapsed or closed over the work area, because the panel stays mounted.
 */
export const PROPERTIES_HOST: InjectionKey<ShallowRef<HTMLElement | null>> = Symbol('properties-host')
