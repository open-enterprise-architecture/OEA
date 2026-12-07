// The version round trip of the writes of shared resources (ADR-052): every write sends the version it read as
// `If-Match`; a stale version is answered with 412 `stale-version`, a missing header with 428.

/** The `If-Match` value of a version: one strong ETag. */
export function ifMatch(version: number): string {
  return `"${version}"`
}

/** The version in the `ETag` header of an answer, for the resources that are returned as arrays; undefined without one. */
export function etagVersion(response: Response): number | undefined {
  const match = /^"([1-9][0-9]*)"$/.exec(response.headers.get('ETag') ?? '')
  return match ? Number(match[1]) : undefined
}

/** Whether the rejection says that someone else changed the resource meanwhile (412). */
export function isStale(rejection: { status: number } | undefined): boolean {
  return rejection?.status === 412
}
