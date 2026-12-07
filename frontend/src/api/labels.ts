import { api, type ContractLocale } from './client'
import { readRejection, RequestRejected } from './problem'
import type { components } from './generated/schema'

export type LabelBundle = components['schemas']['I18nBundle']

/** Result of reading a label bundle: unchanged (304) or a new bundle with its ETag. */
export type BundleResult = { changed: false } | { changed: true; labels: LabelBundle; etag: string | undefined }

/**
 * GET /i18n/{locale}: the translated metamodel labels (REQ-152); with the known ETag the backend
 * answers 304 when nothing changed (ADR-025).
 */
export async function fetchLabels(
  locale: string,
  etag: string | undefined,
  fetchFn: typeof fetch = fetch,
): Promise<BundleResult> {
  const response = await api(fetchFn).raw('get', '/i18n/{locale}', {
    path: { locale: locale as ContractLocale },
    // the store keeps the bundle itself; the browser cache must not answer instead of the backend
    cache: 'no-store',
    headers: etag ? { 'If-None-Match': etag } : undefined,
  })
  if (response.status === 304) {
    return { changed: false }
  }
  if (!response.ok) {
    throw new RequestRejected(await readRejection(response))
  }
  return { changed: true, labels: (await response.json()) as LabelBundle, etag: response.headers.get('ETag') ?? undefined }
}
