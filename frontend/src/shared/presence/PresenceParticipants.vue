<script setup lang="ts">
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'
import { colourVar, initials, MAX_AVATARS } from './palette'
import type { PresencePerson } from './presenceClient'

// The participants of an object in its header (US-168, design D8; SCR-012, SCR-020, SCR-024, SCR-050, SCR-051, SCR-053,
// SCR-061): up to five avatars with the initials on the color of the person, "+N" with the list of all names. Alone, nothing is
// shown, so an empty list does not change the layout of the view. The names are in the accessible name of each avatar, so color
// is not the only carrier.
const props = defineProps<{ people: PresencePerson[] }>()
const { t } = useI18n()

const others = computed(() => props.people.filter((person) => !person.self))
const shown = computed(() => others.value.slice(0, MAX_AVATARS))
const rest = computed(() => others.value.length - shown.value.length)
</script>

<template>
  <ul
    v-if="others.length > 0"
    role="list"
    class="flex items-center gap-1"
    :aria-label="t('presence.participants', { count: others.length })"
    data-testid="presence-participants"
  >
    <li v-for="person in shown" :key="person.key" class="flex">
      <span
        role="img"
        :aria-label="person.displayName"
        :title="person.displayName"
        class="flex size-7 items-center justify-center rounded-full text-xs font-semibold text-inverted"
        :style="{ backgroundColor: colourVar(person.colour) }"
        :data-testid="`presence-${person.key}`"
      >
        {{ initials(person.displayName) }}
      </span>
    </li>
    <li v-if="rest > 0" class="flex">
      <UPopover>
        <UButton
          color="neutral"
          variant="outline"
          size="xs"
          :label="t('presence.more', { count: rest })"
          :aria-label="t('presence.moreLabel', { count: rest })"
          data-testid="presence-more"
        />
        <template #content>
          <ul role="list" class="flex max-h-72 flex-col gap-2 overflow-y-auto p-3 text-sm" data-testid="presence-all">
            <li v-for="person in others" :key="person.key" class="flex items-center gap-2">
              <span
                aria-hidden="true"
                class="flex size-6 shrink-0 items-center justify-center rounded-full text-xs font-semibold text-inverted"
                :style="{ backgroundColor: colourVar(person.colour) }"
              >
                {{ initials(person.displayName) }}
              </span>
              <span>{{ person.displayName }}</span>
            </li>
          </ul>
        </template>
      </UPopover>
    </li>
  </ul>
</template>
