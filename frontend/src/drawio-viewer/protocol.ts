// The protocol between the application and the Draw.io viewer frame (design D5 of us-078-plantuml-drawio): the
// application posts `{ xml }`, the frame answers with `{ height }`, a number only. Both sides check who sent a message.

/** The smallest and the largest height of the viewer frame in pixels. */
export const MIN_HEIGHT = 40
export const MAX_HEIGHT = 2000

/** The height of a message of the frame clamped to the range, or `undefined` for anything but a number. */
export function frameHeight(data: unknown): number | undefined {
  if (typeof data !== 'object' || data === null) return undefined
  const height = (data as { height?: unknown }).height
  if (typeof height !== 'number' || !Number.isFinite(height)) return undefined
  return Math.min(MAX_HEIGHT, Math.max(MIN_HEIGHT, Math.round(height)))
}

/** The XML of a message of the application, or `undefined` for anything else. */
export function messageXml(data: unknown): string | undefined {
  if (typeof data !== 'object' || data === null) return undefined
  const xml = (data as { xml?: unknown }).xml
  return typeof xml === 'string' ? xml : undefined
}
