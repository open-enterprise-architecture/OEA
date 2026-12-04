import { DOCUMENT_CHAPTER_ID_MAX } from '../../api/metamodel'

/** The kebab-case ID of a chapter title: lower case letters and digits separated by hyphens, at most 60 characters. */
export function chapterIdFromTitle(title: string): string {
  return title
    .normalize('NFD')
    .replace(/[̀-ͯ]/g, '')
    .toLowerCase()
    .replace(/[^a-z0-9]+/g, '-')
    .replace(/^-+|-+$/g, '')
    .slice(0, DOCUMENT_CHAPTER_ID_MAX)
    .replace(/-+$/g, '')
}
