// The download of a file the server sends as an attachment (the exports of SCR-030 and SCR-036): the file name the server
// gave it and the temporary link that hands the file to the browser.

/** A downloaded file with the name the server gave it. */
export interface Download {
  blob: Blob
  filename: string
}

/** The file name of a `Content-Disposition: attachment; filename="..."` header, or the fallback. */
export function filenameOf(disposition: string | null, fallback: string): string {
  const match = /filename="([^"\\]+)"/.exec(disposition ?? '')
  return match?.[1] ?? fallback
}

/** Hands the file to the browser through a temporary link, which is removed again. */
export function saveFile(file: Download): void {
  const url = URL.createObjectURL(file.blob)
  const link = document.createElement('a')
  link.href = url
  link.download = file.filename
  document.body.appendChild(link)
  link.click()
  link.remove()
  URL.revokeObjectURL(url)
}
