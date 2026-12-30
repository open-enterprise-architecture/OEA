// Whether a rendered screen image shows something else than the committed one (ADR-031 §3).
// Chromium does not render every pixel the same way in each run: a run differs in a few pixels at rounded corners and icons
// (at most 21 pixels, 3 of them by more than 8 levels, in the images committed until 2026-12-30). A commit of such an image
// shows nothing new and makes pull requests conflict. The smallest real change in that time had 498 pixels.
import { PNG } from 'pngjs'

/** The most pixels of any difference that still count as rendering noise. */
export const MAX_NOISE_PIXELS = 50
/** The most pixels with a clear difference that still count as noise; a single changed digit has more. */
export const MAX_CLEAR_PIXELS = 5
/** A pixel differs clearly when one of its channels (0 to 255) differs by more than this. */
export const CLEAR_LEVELS = 8

/**
 * @param {Buffer} before the committed PNG
 * @param {Buffer} after the rendered PNG
 * @returns {boolean} true when the size differs or more pixels differ than rendering noise explains
 */
export function visiblyDifferent(before, after) {
  if (before.equals(after)) {
    return false
  }
  const a = PNG.sync.read(before)
  const b = PNG.sync.read(after)
  if (a.width !== b.width || a.height !== b.height) {
    return true
  }
  let different = 0
  let clear = 0
  for (let i = 0; i < a.data.length; i += 4) {
    let levels = 0
    for (let channel = 0; channel < 4; channel++) {
      levels = Math.max(levels, Math.abs(a.data[i + channel] - b.data[i + channel]))
    }
    if (levels > 0) different++
    if (levels > CLEAR_LEVELS) clear++
    if (different > MAX_NOISE_PIXELS || clear > MAX_CLEAR_PIXELS) {
      return true
    }
  }
  return false
}
