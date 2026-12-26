<script setup lang="ts">
import { computed } from 'vue'
import { acceptBlock, conflictBlocks } from '../state/merge'

// The merge text of the two merge windows: the block bar ("Accept own", "Accept other", "Accept both" per conflict block, as on GitHub),
// the text field with the markers and the previous merge. SCR-070 "Resolve documentation conflicts" (solution against repository) and
// SCR-073 "Texts not applied" (own text against the current text; US-179, design D5 of us-179-offline-document-text) use it; the pages keep
// the rules of what may be saved. The markers carry the labels of the two sides.
const content = defineModel<string>({ required: true })
const props = defineProps<{
  /** The label in the markers of the other side (`>>>>>>> label`) and of the own side (`<<<<<<< label`). */
  otherLabel: string
  ownLabel: string
  /** The texts of the buttons and the field. */
  blockText: (n: number, total: number) => string
  acceptOwnText: string
  acceptOtherText: string
  acceptBothText: string
  fieldLabel: string
  previousLabel: string
  previous?: string
}>()

const blocks = computed(() => conflictBlocks(content.value, props.otherLabel, props.ownLabel))

function accept(index: number, side: 'solution' | 'repository' | 'both') {
  content.value = acceptBlock(content.value, index, side, props.otherLabel, props.ownLabel)
}
</script>

<template>
  <div class="flex flex-col gap-3">
    <div v-for="(block, index) in blocks" :key="block.start" class="flex flex-wrap items-center gap-2 rounded-md bg-elevated px-3 py-2" :data-testid="`conflict-block-${index}`">
      <span class="text-sm font-medium">{{ blockText(index + 1, blocks.length) }}</span>
      <UButton size="xs" color="neutral" variant="outline" :label="acceptOwnText" data-testid="accept-solution" @click="accept(index, 'solution')" />
      <UButton size="xs" color="neutral" variant="outline" :label="acceptOtherText" data-testid="accept-repository" @click="accept(index, 'repository')" />
      <UButton size="xs" color="neutral" variant="outline" :label="acceptBothText" data-testid="accept-both" @click="accept(index, 'both')" />
    </div>

    <UFormField :label="fieldLabel">
      <textarea v-model="content" class="min-h-72 w-full rounded-md border border-default bg-default p-3 font-mono text-sm" spellcheck="false" :aria-label="fieldLabel" data-testid="conflict-content" />
    </UFormField>
    <slot />
    <details v-if="previous !== undefined" open class="rounded-md border border-default p-2" data-testid="conflict-previous">
      <summary class="cursor-pointer text-sm font-medium">{{ previousLabel }}</summary>
      <pre class="mt-2 whitespace-pre-wrap font-mono text-xs">{{ previous }}</pre>
    </details>
  </div>
</template>
