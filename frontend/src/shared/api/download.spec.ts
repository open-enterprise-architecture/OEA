import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import { filenameOf, saveFile } from './download'

// the file name of an attachment and the temporary link of a download (the exports of SCR-030 and SCR-036)

describe('filenameOf', () => {
  it.each([
    ['attachment; filename="oea-metamodel-acme-corp-2026-12-29.yaml"', 'oea-metamodel-acme-corp-2026-12-29.yaml'],
    ['attachment; filename="conformance-report-2026-12-16.pdf"', 'conformance-report-2026-12-16.pdf'],
    ['attachment;filename="a b.json"', 'a b.json'],
  ])('reads the quoted name of %s', (header, name) => {
    expect(filenameOf(header, 'fallback.txt')).toBe(name)
  })

  it.each([[null], [''], ['attachment'], ['attachment; filename=plain.txt'], ['attachment; filename=""']])(
    'gives the fallback for the header %s',
    (header) => {
      expect(filenameOf(header, 'fallback.txt')).toBe('fallback.txt')
    },
  )
})

describe('saveFile', () => {
  const clicked: { download: string; href: string; attached: boolean }[] = []
  const revoked: string[] = []
  const original = { create: URL.createObjectURL, revoke: URL.revokeObjectURL, click: HTMLAnchorElement.prototype.click }

  beforeEach(() => {
    clicked.length = 0
    revoked.length = 0
    URL.createObjectURL = () => 'blob:file'
    URL.revokeObjectURL = (url: string) => {
      revoked.push(url)
    }
    HTMLAnchorElement.prototype.click = function (this: HTMLAnchorElement) {
      clicked.push({ download: this.download, href: this.href, attached: document.body.contains(this) })
    }
  })

  afterEach(() => {
    URL.createObjectURL = original.create
    URL.revokeObjectURL = original.revoke
    HTMLAnchorElement.prototype.click = original.click
  })

  it('clicks a temporary link with the name, removes it and frees the address', () => {
    saveFile({ blob: new Blob(['x']), filename: 'oea-metamodel-acme-corp-2026-12-29.yaml' })
    expect(clicked).toEqual([{ download: 'oea-metamodel-acme-corp-2026-12-29.yaml', href: 'blob:file', attached: true }])
    expect(document.body.querySelector('a[download]')).toBeNull()
    expect(revoked).toEqual(['blob:file'])
  })
})
