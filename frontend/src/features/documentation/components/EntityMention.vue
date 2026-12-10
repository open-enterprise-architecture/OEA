<script setup lang="ts">
import { computed, inject } from 'vue'
import { useI18n } from 'vue-i18n'
import { PORTAL_ENTITY_LINK } from '../../../shared/components/EntityName.vue'
import type { MentionResolution } from '../../../shared/state/entityMention'
import { useEntityDetails, type SolutionContext } from '../../../shared/state/entityDetails'

// An entity mention in the read view (design D3 of us-073-entity-mentions; US-073 AC3, AC4 and AC6): the current name of
// the entity as a button that opens its details (SCR-012), in a solution document the name and the details in the state of
// the solution; "[deleted]" in red without an action when the target is deleted, unknown or removed; the name of the source
// in muted style, without an action, while the name is not resolved (or its resolution failed). Every name is set as text,
// the button opens the details modal and never an address from the Markdown. In the web portal (`PORTAL_ENTITY_LINK`, design D3 of
// us-071-portal-entity-documentation) the name is a link to the portal view of the entity, a proposed entity without an entity has
// no target and shows its name as text.
const props = defineProps<{ resolution: MentionResolution; storedName: string; context?: SolutionContext }>()
const { t } = useI18n()
const { open } = useEntityDetails()
const portalLink = inject(PORTAL_ENTITY_LINK, false)
const portalTarget = computed(() =>
  portalLink && props.resolution.status === 'resolved' && props.resolution.entityId !== null ? `/portal/entities/${props.resolution.entityId}` : undefined,
)

function show(event: MouseEvent) {
  const resolution = props.resolution
  if (resolution.status !== 'resolved') return
  const subject = resolution.entityId !== null ? { entityId: resolution.entityId } : { deltaId: resolution.deltaId! }
  open({ ...subject, name: resolution.name }, { solution: props.context, opener: event.currentTarget as HTMLElement })
}
</script>

<template>
  <RouterLink v-if="portalTarget && resolution.status === 'resolved'" :to="portalTarget" class="rounded bg-elevated px-1 text-primary underline" data-testid="entity-mention">{{ resolution.name }}</RouterLink>
  <span v-else-if="portalLink && resolution.status === 'resolved'" class="rounded bg-elevated px-1" data-testid="entity-mention-text">{{ resolution.name }}</span>
  <button v-else-if="resolution.status === 'resolved'" type="button" class="rounded bg-elevated px-1 text-primary underline" data-testid="entity-mention" @click="show">{{ resolution.name }}</button>
  <span v-else-if="resolution.status === 'deleted'" class="text-error" data-testid="entity-mention-deleted">{{ t('documentation.mention.deleted') }}</span>
  <span v-else class="text-muted" data-testid="entity-mention-pending">{{ storedName }}</span>
</template>
