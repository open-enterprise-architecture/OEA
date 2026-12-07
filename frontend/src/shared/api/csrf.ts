// The session itself is the HttpOnly cookie; only the CSRF token derived from it is known to scripts (REQ-187)
let csrfToken: string | undefined

/** The CSRF token of the current session, undefined without a session. */
export function currentCsrfToken(): string | undefined {
  return csrfToken
}

/** Keeps the token of the login or of `GET /me`; `undefined` forgets it. */
export function rememberCsrfToken(token: string | null | undefined): void {
  csrfToken = token ?? undefined
}
