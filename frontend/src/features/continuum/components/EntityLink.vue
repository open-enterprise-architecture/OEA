<script setup lang="ts">
import { useEntityDetails } from '../../../shared/state/entityDetails'
import EntityName from '../../../shared/components/EntityName.vue'

// The name of an entity as a link to its details (SCR-012), with the context menu of every entity name; used in the
// tables and the panel of the conformance analysis (SCR-036; US-118 AC2, US-119 AC3).
const props = defineProps<{ entityId: number; name: string }>()
const { open } = useEntityDetails()

function show(event: Event) {
  open({ entityId: props.entityId, name: props.name }, { opener: event.currentTarget as HTMLElement })
}
</script>

<template>
  <EntityName :entity-id="entityId" :name="name" :focusable="false">
    <button type="button" class="text-start font-medium text-primary underline-offset-2 hover:underline" data-testid="entity-link" @click="show">
      {{ name }}
    </button>
  </EntityName>
</template>
