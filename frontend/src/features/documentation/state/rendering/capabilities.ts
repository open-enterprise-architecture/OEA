import { reactive } from 'vue'
import { fetchRenderingCapabilities } from '../../api/diagramRendering'

// What the diagram rendering offers (design D4 and D7 of us-078-plantuml-drawio): read once per document load and shared
// by the PlantUML and the Draw.io blocks. The page reads `getRenderingCapabilities` when it loads a document, so that the
// editor it offers always matches the `frame-src` of the page it came with. Without an answer nothing is offered.

export const capabilities = reactive<{ loaded: boolean; plantuml: boolean; drawioEditorUrl: string | null; drawioEntitySearch: boolean }>({
  loaded: false,
  plantuml: false,
  drawioEditorUrl: null,
  drawioEntitySearch: false,
})

let loading: Promise<void> | undefined

/** Reads the capabilities once; every block that calls it in the same document load shares the request. */
export function ensureCapabilities(fetchFn: typeof fetch = fetch): Promise<void> {
  loading ??= (async () => {
    try {
      const outcome = await fetchRenderingCapabilities(fetchFn)
      capabilities.plantuml = outcome.ok && outcome.value.plantuml
      capabilities.drawioEditorUrl = outcome.ok ? (outcome.value.drawioEditorUrl ?? null) : null
      capabilities.drawioEntitySearch = outcome.ok && outcome.value.drawioEntitySearch === true && capabilities.drawioEditorUrl !== null
    } catch {
      capabilities.plantuml = false
      capabilities.drawioEditorUrl = null
      capabilities.drawioEntitySearch = false
    }
    capabilities.loaded = true
  })()
  return loading
}

/** Forgets the answer: the next block reads the capabilities again (a new document load). */
export function resetCapabilities(): void {
  loading = undefined
  capabilities.loaded = false
  capabilities.plantuml = false
  capabilities.drawioEditorUrl = null
  capabilities.drawioEntitySearch = false
}
