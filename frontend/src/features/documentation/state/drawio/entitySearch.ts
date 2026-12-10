import type { InjectionKey } from 'vue'
import type { MentionSearch } from '../../../../shared/state/entityMention'

// The search that the entity search in Draw.io labels runs (design D4 of us-077-drawio-entity-search): the documentation page
// provides the search of its `[[` list, which is the active entities of the repository, or the state of the solution whose
// document is shown. The editor modal, also inside the preview of a chapter, injects it.
export const entitySearchKey: InjectionKey<MentionSearch> = Symbol('drawioEntitySearch')
