<script setup lang="ts">
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'
import { colourVar, initials, MAX_AVATARS, PARTICIPANT_LIMIT, statusKey } from '../collab/presence'
import type { Participant, SessionStatus } from '../collab/session'

// The participants of the diagram in its header and the state of the session (US-161, design D8 of us-161-collaboration-presence;
// SCR-067): up to five avatars with the initials on the participant's color, "+N" with the list of all names, and the status
// in a polite live region. Joins and leaves are not announced, to keep the region quiet.
// An editor who lost the connection keeps editing: the region says "Offline" for them (US-164, display of presence); readers keep "Reconnecting…".
const props = defineProps<{ participants: Participant[]; status: SessionStatus; offline?: boolean }>()
const { t } = useI18n()

/** The own participant is the first one of the list (the welcome of the server). */
function name(participant: Participant, index: number): string {
  return index === 0 ? `${participant.displayName} ${t('diagrams.collaboration.you')}` : participant.displayName
}

const shown = computed(() => props.participants.slice(0, MAX_AVATARS))
const rest = computed(() => props.participants.length - shown.value.length)
const text = computed(() => {
  if (props.offline && ['reconnecting', 'unavailable', 'full'].includes(props.status)) return t('diagrams.offline.statusRegion')
  const key = statusKey(props.status)
  return key ? t(key, { count: PARTICIPANT_LIMIT }) : ''
})
</script>

<template>
  <div class="flex flex-wrap items-center gap-3" data-testid="diagram-presence">
    <ul
      v-if="participants.length > 0"
      role="list"
      class="flex items-center gap-1"
      :aria-label="t('diagrams.collaboration.participants', { count: participants.length })"
      data-testid="diagram-participants"
    >
      <li v-for="(participant, index) in shown" :key="participant.participantId" class="flex">
        <span
          role="img"
          :aria-label="name(participant, index)"
          :title="name(participant, index)"
          class="flex size-7 items-center justify-center rounded-full text-xs font-semibold text-inverted"
          :style="{ backgroundColor: colourVar(participant.colour) }"
          :data-testid="`participant-${participant.participantId}`"
        >
          {{ initials(participant.displayName) }}
        </span>
      </li>
      <li v-if="rest > 0" class="flex">
        <UPopover>
          <UButton
            color="neutral"
            variant="outline"
            size="xs"
            :label="t('diagrams.collaboration.more', { count: rest })"
            :aria-label="t('diagrams.collaboration.moreLabel', { count: rest })"
            data-testid="participants-more"
          />
          <template #content>
            <ul role="list" class="flex max-h-72 flex-col gap-2 overflow-y-auto p-3 text-sm" data-testid="participants-all">
              <li v-for="(participant, index) in participants" :key="participant.participantId" class="flex items-center gap-2">
                <span
                  aria-hidden="true"
                  class="flex size-6 shrink-0 items-center justify-center rounded-full text-xs font-semibold text-inverted"
                  :style="{ backgroundColor: colourVar(participant.colour) }"
                >
                  {{ initials(participant.displayName) }}
                </span>
                <span>{{ name(participant, index) }}</span>
              </li>
            </ul>
          </template>
        </UPopover>
      </li>
    </ul>
    <p role="status" class="text-sm text-toned" data-testid="collaboration-status">{{ text }}</p>
  </div>
</template>
