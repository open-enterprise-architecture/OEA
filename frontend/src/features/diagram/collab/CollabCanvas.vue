<script setup lang="ts">
import '@vue-flow/core/dist/style.css'
import { VueFlow, useVueFlow, type NodeDragEvent } from '@vue-flow/core'
import { computed, onBeforeUnmount, ref, useId, watch } from 'vue'
import { CanvasAdapter } from './vueFlowAdapter'
import type { SimulatedServer } from './simulatedServer'

// The canvas of the collaboration spike (US-160, design D4 of us-160-collaboration-spike): Vue Flow with the adapter, fed by the
// displayed state of one participant. It is not a screen; the story CollabCanvas.stories.ts drags in it with real pointer events.
const props = defineProps<{ server: SimulatedServer; clientId: string }>()

const flowId = `collab-canvas-${useId()}`
const { setNodes } = useVueFlow(flowId)
const participant = props.server.participants.get(props.clientId)!
const adapter = new CanvasAdapter()
// the adapter and the participant are not reactive: a counter tells the computed list to read them again
const version = ref(0)
const nodes = computed(() => {
  void version.value
  return adapter.nodes(participant.displayed)
})
const stop = props.server.onChange(() => {
  adapter.sync(participant.displayed)
  version.value++
})
onBeforeUnmount(stop)
// Vue Flow pauses its watcher of the nodes prop while it writes its own changes back; the store is set from our nodes (as DiagramCanvas does)
watch(nodes, (list) => setNodes(list), { flush: 'post' })

function dragStart(event: NodeDragEvent) {
  adapter.dragStart(event.node.id, event.node.position)
}

function drag(event: NodeDragEvent) {
  adapter.dragMove(event.node.id, event.node.position)
}

function dragStop(event: NodeDragEvent) {
  const draft = adapter.dragStop(event.node.id, event.node.position)
  if (draft) props.server.submit(props.clientId, draft)
  version.value++
}
</script>

<template>
  <div class="h-[420px] w-[720px]" role="region" aria-label="Collaboration canvas" data-testid="collab-canvas">
    <VueFlow
      :id="flowId"
      :nodes="nodes"
      :nodes-connectable="false"
      :nodes-focusable="false"
      :elements-selectable="false"
      :zoom-on-scroll="false"
      :pan-on-drag="false"
      :zoom-on-double-click="false"
      :default-viewport="{ x: 0, y: 0, zoom: 1 }"
      disable-keyboard-a11y
      @node-drag-start="dragStart"
      @node-drag="drag"
      @node-drag-stop="dragStop"
    >
      <template #node-collab="{ id, data }">
        <div class="size-full rounded border border-default bg-default px-1 text-xs" :data-testid="`shape-${id}`">{{ data.name }}</div>
      </template>
    </VueFlow>
  </div>
</template>
