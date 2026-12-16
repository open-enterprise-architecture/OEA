import { api, type Outcome } from '../../../shared/api/client'
import { currentCsrfToken } from '../../../shared/api/csrf'
import type { components } from '../../../shared/api/generated/schema'
import { readRejection } from '../../../shared/api/problem'

// The content packages of the Enterprise Continuum (UC-17, US-112 to US-114; SCR-035; change us-112-continuum-content-import): the
// shipped packages, the preview and the import of a shipped package and of an uploaded file.

export type ContinuumPackageSummary = components['schemas']['ContinuumPackageSummary']
export type ContinuumPackagePreview = components['schemas']['ContinuumPackagePreview']
export type ContinuumPackageConflict = components['schemas']['ContinuumPackageConflict']
export type ContinuumPackageImportLog = components['schemas']['ContinuumPackageImportLog']
export type ContinuumPackageKindCounts = components['schemas']['ContinuumPackageKindCounts']
export type ContinuumPackageError = components['schemas']['ContinuumPackageError']

/** The limits of the contract. */
export const PACKAGE_LIMITS = {
  /** the IDs of the `update` list */
  update: 25000,
  /** the errors listed of a rejected package */
  errors: 100,
  /** the accepted file types of an upload */
  extensions: ['.json', '.yaml', '.yml'] as const,
} as const

/** GET /continuum/packages: the shipped packages with the version of their latest import. */
export function listContinuumPackages(fetchFn: typeof fetch = fetch): Promise<Outcome<ContinuumPackageSummary[]>> {
  return api(fetchFn).get('/continuum/packages')
}

/** GET /continuum/packages/{packageId}/preview: 404 for an unknown package; nothing is stored. */
export function previewShippedPackage(packageId: string, fetchFn: typeof fetch = fetch): Promise<Outcome<ContinuumPackagePreview>> {
  return api(fetchFn).get('/continuum/packages/{packageId}/preview', { path: { packageId } })
}

/** POST /continuum/packages/{packageId}/import: imports the shipped package; `update` names the conflicts to update. */
export function importShippedPackage(packageId: string, update: string[], fetchFn: typeof fetch = fetch): Promise<Outcome<ContinuumPackageImportLog>> {
  return api(fetchFn).post('/continuum/packages/{packageId}/import', { path: { packageId }, body: { update } })
}

async function upload<T>(path: string, file: File, update: string[] | undefined, fetchFn: typeof fetch): Promise<Outcome<T>> {
  const form = new FormData()
  form.append('file', file, file.name)
  if (update !== undefined) {
    form.append('update', new Blob([JSON.stringify(update)], { type: 'application/json' }))
  }
  const headers: Record<string, string> = { Accept: 'application/json, application/problem+json' }
  const csrf = currentCsrfToken()
  if (csrf) {
    headers['X-XSRF-TOKEN'] = csrf
  }
  // no Content-Type: the browser sets the multipart boundary
  const call = fetchFn
  const response = await call(`/api/v1${path}`, { method: 'POST', credentials: 'same-origin', headers, body: form })
  if (response.status < 200 || response.status > 299) {
    return { ok: false, rejection: await readRejection(response) }
  }
  return { ok: true, value: (await response.json()) as T }
}

/** POST /continuum/packages/preview (multipart): 413 `package-too-large`, 422 `invalid-package` with the errors; nothing is stored. */
export function previewUploadedPackage(file: File, fetchFn: typeof fetch = fetch): Promise<Outcome<ContinuumPackagePreview>> {
  return upload('/continuum/packages/preview', file, undefined, fetchFn)
}

/** POST /continuum/packages/import (multipart): 409 `conflict` after a write of its own, 413, 422 `invalid-package`. */
export function importUploadedPackage(file: File, update: string[], fetchFn: typeof fetch = fetch): Promise<Outcome<ContinuumPackageImportLog>> {
  return upload('/continuum/packages/import', file, update, fetchFn)
}

/** Whether the file name has an accepted extension (case-insensitive). */
export function hasPackageExtension(name: string): boolean {
  const lower = name.toLowerCase()
  return PACKAGE_LIMITS.extensions.some((extension) => lower.endsWith(extension))
}
