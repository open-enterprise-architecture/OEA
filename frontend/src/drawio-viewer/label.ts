// The label of a shape in the Draw.io preview (design D4 of us-180-drawio-label-names; REQ-078 AC8, REQ-180 AC2): a shape that
// holds custom data is stored as an `object` or `UserObject` element, whose `label` attribute is the label. maxGraph keeps that
// element as the value of the cell and then shows its node name; here the label is shown, and the caller sanitizes it as any other.

/** The label of a cell value that is an XML element (`label` or empty); `undefined` for any other value. */
export function elementLabel(value: unknown): string | undefined {
  if (typeof value !== 'object' || value === null) return undefined
  const element = value as { nodeType?: unknown; getAttribute?: unknown }
  if (element.nodeType !== 1 || typeof element.getAttribute !== 'function') return undefined
  return (value as Element).getAttribute('label') ?? ''
}
