import { reactive } from 'vue'
import type { ContractLocale } from '../shared/api/client'
import { backgroundFetch } from '../shared/live/backgroundFetch'
import { fetchLabels, type LabelBundle } from '../shared/api/labels'

/** How often the portal checks the bundle again (US-140 AC2, `Cache-Control: max-age=300`). */
export const REFRESH_INTERVAL_MS = 5 * 60 * 1000

/**
 * Translated metamodel labels of the effective language (ADR-025 layer 2, design D7 of
 * us-140-dynamic-labels): loaded after login, checked every five minutes with `If-None-Match`.
 */
export const labels = reactive<{ locale?: string; etag?: string; bundle: LabelBundle }>({ bundle: {} })

let timer: ReturnType<typeof setInterval> | undefined

let timerLocale: string | undefined

/** Loads the bundle of the locale; on 304 the known bundle stays. Failures keep the shown labels. */
export async function loadLabels(locale: ContractLocale, fetchFn: typeof fetch = fetch): Promise<void> {
  await loadBundle(locale, fetchFn)
}

/** Loads the bundle of the locale for an event or a timer, not for a person: no activity of the session (US-167). */
export async function reloadLabelsInBackground(locale: ContractLocale, fetchFn: typeof fetch = fetch): Promise<void> {
  await loadBundle(locale, backgroundFetch(fetchFn))
}

async function loadBundle(locale: ContractLocale, fetchFn: typeof fetch): Promise<void> {
  const etag = labels.locale === locale ? labels.etag : undefined
  try {
    const result = await fetchLabels(locale, etag, fetchFn)
    if (result.changed) {
      labels.locale = locale
      labels.etag = result.etag
      labels.bundle = result.labels
    }
  } catch {
    // the next check tries again; names in the corporate language remain visible meanwhile
  }
}

/** Loads the bundle now and checks it again every five minutes until {@link stopLabels}. */
export async function startLabels(locale: ContractLocale, fetchFn: typeof fetch = fetch): Promise<void> {
  if (timer === undefined || timerLocale !== locale) {
    stopLabels()
    timerLocale = locale
    timer = setInterval(() => void reloadLabelsInBackground(locale, fetchFn), REFRESH_INTERVAL_MS)
  }
  await loadLabels(locale, fetchFn)
}

/** Stops the periodic check. */
export function stopLabels(): void {
  if (timer !== undefined) {
    clearInterval(timer)
    timer = undefined
    timerLocale = undefined
  }
}

/** Forgets the bundle, e.g. after logout. */
export function clearLabels(): void {
  stopLabels()
  labels.locale = undefined
  labels.etag = undefined
  labels.bundle = {}
}

/** The label of the key, or the fallback (the name in the corporate language) while none is known. */
export function label(key: string, fallback: string): string {
  return labels.bundle[key] ?? fallback
}

/**
 * The text of a value of an enumeration in the language of the person (US-172, issue #475, design D9 of us-172-message-log): the key
 * `property-def.{id}.value.{stored value}` holds it. Without a key (a value removed from the metamodel, the bundle not read yet) the
 * stored value is shown. The stored value is never changed: inputs, requests and comparisons keep using it.
 */
export function enumLabel(propertyDefId: string | null | undefined, value: string): string {
  return propertyDefId ? (labels.bundle[labelKeys.enumValueOf(propertyDefId, value)] ?? value) : value
}

/** Keys of the label bundle (ADR-025, design D1). */
export const labelKeys = {
  enumValueOf: (propertyDefId: string, value: string) => `property-def.${propertyDefId}.value.${value}`,
  metatype: (id: string) => `metatype.${id}.name`,
  enumValue: (id: string) => `enum-value.${id}.label`,
  property: (id: string) => `property-def.${id}.label`,
  architectureLayer: (id: string) => `architecture-layer.${id}.name`,
}
