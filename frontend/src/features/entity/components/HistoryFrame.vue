<script setup lang="ts">
// The two-column frame of the change history (SCR-026; design D6 of us-170-main-window): the timeline (default slot) and the
// state at the chosen version (slot `state`). Side by side from a work area of 768 px (`@3xl`) with the state on the left; below
// the columns stack, the timeline first. The document order is timeline, then state; CSS orders the columns. The state region has a
// name with the version and is a polite live region, so that a change of the version is announced. Without `split` only the
// default slot shows, as the portal tab "History" lays it out.
defineProps<{ split: boolean; stateLabel?: string }>()
</script>

<template>
  <div v-if="split" class="@container min-w-0" data-testid="history-frame">
    <div class="flex flex-col gap-6 @3xl:flex-row @3xl:items-start">
      <div class="flex min-w-0 flex-1 flex-col gap-6 @3xl:order-2" data-testid="history-timeline">
        <slot />
      </div>
      <section
        class="flex min-w-0 flex-col gap-3 @3xl:order-1 @3xl:flex-1"
        role="region"
        aria-live="polite"
        :aria-label="stateLabel"
        data-testid="history-state-region"
      >
        <slot name="state" />
      </section>
    </div>
  </div>
  <slot v-else />
</template>
