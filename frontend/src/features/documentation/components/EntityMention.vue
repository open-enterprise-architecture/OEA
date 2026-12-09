<script setup lang="ts">
import { useI18n } from 'vue-i18n'
import type { MentionResolution } from '../../../shared/state/entityMention'
import { useEntityDetails, type SolutionContext } from '../../../shared/state/entityDetails'

// An entity mention in the read view (design D3 of us-073-entity-mentions; US-073 AC3, AC4 and AC6): the current name of
// the entity as a button that opens its details (SCR-012), in a solution document the name and the details in the state of
// the solution; "[deleted]" in red without an action when the target is deleted, unknown or removed; the name of the source
// in muted style, without an action, while the name is not resolved (or its resolution failed). Every name is set as text,
// the button opens the details modal and never an address from the Markdown.
const props = defineProps<{ resolution: MentionResolution; storedName: string; context?: SolutionContext }>()
const { t } = useI18n()
const { open } = useEntityDetails()

function show(event: MouseEvent) {
  const resolution = props.resolution
  if (resolution.status !== 'resolved') return
  const subject = resolution.entityId !== null ? { entityId: resolution.entityId } : { deltaId: resolution.deltaId! }
  open({ ...subject, name: resolution.name }, { solution: props.context, opener: event.currentTarget as HTMLElement })
}
</script>

<template>
  <button v-if="resolution.status === 'resolved'" type="button" class="rounded bg-elevated px-1 text-primary underline" data-testid="entity-mention" @click="show">{{ resolution.name }}</button>
  <span v-else-if="resolution.status === 'deleted'" class="text-error" data-testid="entity-mention-deleted">{{ t('documentation.mention.deleted') }}</span>
  <span v-else class="text-muted" data-testid="entity-mention-pending">{{ storedName }}</span>
</template>
