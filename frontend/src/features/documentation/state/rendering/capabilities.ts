import { reactive } from 'vue'
import { fetchRenderingCapabilities } from '../../api/diagramRendering'

// What the diagram rendering offers (design D4 and D7 of us-078-plantuml-drawio): read once per document load and shared
// by the PlantUML and the Draw.io blocks. The page reads `getRenderingCapabilities` when it loads a document, so that the
// editor it offers always matches the `frame-src` of the page it came with. Without an answer nothing is offered.
// `spellChecking` (us-082-spell-checking D3) tells whether a LanguageTool server is configured.

export const capabilities = reactive<{ loaded: boolean; plantuml: boolean; drawioEditorUrl: string | null; drawioEntitySearch: boolean; spellChecking: boolean; documentCollaboration: boolean | null }>({
  loaded: false,
  plantuml: false,
  drawioEditorUrl: null,
  drawioEntitySearch: false,
  spellChecking: false,
  // `false` is the only answer that switches the page to "Save" (design D11); unknown stays in the mode of the session
  documentCollaboration: null,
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
      capabilities.spellChecking = outcome.ok && outcome.value.spellChecking === true
      capabilities.documentCollaboration = outcome.ok ? outcome.value.documentCollaboration : null
    } catch {
      capabilities.plantuml = false
      capabilities.drawioEditorUrl = null
      capabilities.drawioEntitySearch = false
      capabilities.spellChecking = false
      capabilities.documentCollaboration = null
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
  capabilities.spellChecking = false
  capabilities.documentCollaboration = null
}
