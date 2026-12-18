<script setup lang="ts">
import { computed, nextTick, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { renderMarkdown } from '../../../shared/state/markdown'
import { PX_PER_PT } from '../state/canvasModel'
import { codePoints, NOTE_COLORS, NOTE_LIMITS, nameOf, validText, type NoteColor, type NoteModel } from '../notes/noteModel'

// The sticky notes on the canvas (US-165, design D7 of us-165-diagram-notes-and-threads; SCR-021): each note is a box at its
// position with its Markdown text (raw HTML shown as text, sanitized), dashed links to the shapes it is linked to, and for editors
// the actions "Edit", the colours, "Hide in exports", "Link to shape", "Remove link" and "Remove from diagram". Readers see the
// notes and get no actions. The layer follows pan and zoom of the viewport; the boxes are reached with Tab and carry an `aria-label`.
const props = defineProps<{
  notes: NoteModel[]
  viewport: { x: number; y: number; zoom: number }
  /** the box of a shape in pt, or undefined for a shape that is not on the canvas */
  bounds: (shapeId: string) => { x: number; y: number; width: number; height: number } | undefined
  /** whether the person may change notes (they may edit the diagram and the session is connected) */
  editable: boolean
  /** the note waiting for the shape to link to */
  linking?: string
  /** whether the text of a note may not be sent now (the session is not open) */
  busy?: boolean
}>()
const emit = defineEmits<{
  change: [id: string, patch: Record<string, unknown>]
  remove: [id: string]
  'link-start': [id: string]
  'link-cancel': []
  unlink: [id: string, shapeId: string]
}>()
const { t } = useI18n()

const editing = ref<string>()
const draft = ref('')
const menuFor = ref<string>()
const field = ref<HTMLTextAreaElement[]>()

const length = computed(() => codePoints(draft.value))
const draftValid = computed(() => validText(draft.value))

function screen(pt: number, offset: number): number {
  return pt * PX_PER_PT * props.viewport.zoom + offset
}

const ordered = computed(() => [...props.notes].sort((a, b) => a.z - b.z))

/** The dashed lines from the note to each linked shape that is on the canvas, from centre to centre. */
const lines = computed(() =>
  props.notes.flatMap((note) =>
    note.links.flatMap((shapeId) => {
      const box = props.bounds(shapeId)
      if (!box) return []
      return [
        {
          key: `${note.id}-${shapeId}`,
          x1: screen(note.x + note.width / 2, props.viewport.x),
          y1: screen(note.y + note.height / 2, props.viewport.y),
          x2: screen(box.x + box.width / 2, props.viewport.x),
          y2: screen(box.y + box.height / 2, props.viewport.y),
        },
      ]
    }),
  ),
)

function startEdit(note: NoteModel) {
  if (!props.editable) return
  editing.value = note.id
  draft.value = note.text
  menuFor.value = undefined
  void nextTick(() => field.value?.[0]?.focus())
}

function commit(note: NoteModel) {
  if (!draftValid.value) return
  if (draft.value !== note.text) emit('change', note.id, { text: draft.value })
  editing.value = undefined
}

function cancel() {
  editing.value = undefined
}

function keydown(event: KeyboardEvent, note: NoteModel) {
  if (editing.value === note.id) {
    if (event.key === 'Escape') {
      event.preventDefault()
      event.stopPropagation()
      cancel()
    } else if (event.key === 'Enter' && (event.ctrlKey || event.metaKey)) {
      event.preventDefault()
      commit(note)
    }
    return
  }
  if (event.key === 'Enter' && props.editable) {
    event.preventDefault()
    startEdit(note)
  } else if (event.key === 'Escape' && props.linking === note.id) {
    event.preventDefault()
    emit('link-cancel')
  } else if (event.key === 'Delete' && props.editable && event.target === event.currentTarget) {
    emit('remove', note.id)
  }
}

function setColor(note: NoteModel, color: NoteColor) {
  menuFor.value = undefined
  if (color !== note.color) emit('change', note.id, { color })
}

function toggleExport(note: NoteModel) {
  menuFor.value = undefined
  emit('change', note.id, { hiddenInExport: !note.hiddenInExport })
}

function beginLink(note: NoteModel) {
  menuFor.value = undefined
  emit('link-start', note.id)
}

const html = (text: string) => renderMarkdown(text)

// moving a note with the pointer: the position is sent when the pointer is released
const dragging = ref<{ id: string; startX: number; startY: number; x: number; y: number; moved: boolean }>()
/** The position of a note: the dragged one follows the pointer. */
const at = (note: NoteModel) => (dragging.value?.id === note.id ? dragging.value : note)

function pointerDown(event: PointerEvent, note: NoteModel) {
  if (!props.editable || editing.value === note.id || (event.target as HTMLElement).closest('button, textarea, a')) return
  dragging.value = { id: note.id, startX: event.clientX, startY: event.clientY, x: note.x, y: note.y, moved: false }
  ;(event.currentTarget as HTMLElement).setPointerCapture?.(event.pointerId)
}

function pointerMove(event: PointerEvent, note: NoteModel) {
  const drag = dragging.value
  if (!drag || drag.id !== note.id) return
  const scale = PX_PER_PT * props.viewport.zoom
  dragging.value = { ...drag, moved: true, x: clamp(note.x + (event.clientX - drag.startX) / scale), y: clamp(note.y + (event.clientY - drag.startY) / scale) }
}

function pointerUp(note: NoteModel) {
  const drag = dragging.value
  dragging.value = undefined
  if (!drag || drag.id !== note.id || !drag.moved) return
  emit('change', note.id, { x: drag.x, y: drag.y })
}

function clamp(value: number): number {
  return Math.round(Math.max(-NOTE_LIMITS.position, Math.min(NOTE_LIMITS.position, value)) * 100) / 100
}

const COLOURS: Record<NoteColor, string> = {
  yellow: 'bg-yellow-100 text-yellow-950 border-yellow-400',
  blue: 'bg-sky-100 text-sky-950 border-sky-400',
  green: 'bg-green-100 text-green-950 border-green-400',
  pink: 'bg-pink-100 text-pink-950 border-pink-400',
  grey: 'bg-neutral-200 text-neutral-950 border-neutral-400',
}
</script>

<template>
  <div class="pointer-events-none absolute inset-0 z-10 overflow-hidden" data-testid="note-layer">
    <svg class="pointer-events-none absolute inset-0 h-full w-full" aria-hidden="true">
      <line v-for="line in lines" :key="line.key" :x1="line.x1" :y1="line.y1" :x2="line.x2" :y2="line.y2" stroke="currentColor" stroke-width="1.5" stroke-dasharray="6 4" class="text-muted" :data-testid="`note-link-${line.key}`" />
    </svg>
    <div
      v-for="note in ordered"
      :key="note.id"
      class="pointer-events-auto absolute flex origin-top-left flex-col overflow-hidden rounded-sm border text-sm shadow-sm focus-visible:outline-2 focus-visible:outline-offset-2"
      :class="[COLOURS[note.color], linking === note.id ? 'ring-2 ring-primary' : '']"
      :style="{
        left: `${screen(at(note).x, viewport.x)}px`,
        top: `${screen(at(note).y, viewport.y)}px`,
        width: `${note.width * PX_PER_PT}px`,
        height: `${note.height * PX_PER_PT}px`,
        transform: `scale(${viewport.zoom})`,
      }"
      tabindex="0"
      role="group"
      :aria-label="t('diagrams.notes.label', { text: nameOf(note.text) })"
      :data-testid="`note-${note.id}`"
      @keydown="keydown($event, note)"
      @dblclick="startEdit(note)"
      @pointerdown="pointerDown($event, note)"
      @pointermove="pointerMove($event, note)"
      @pointerup="pointerUp(note)"
      @contextmenu.prevent="editable && (menuFor = menuFor === note.id ? undefined : note.id)"
    >
      <template v-if="editing === note.id">
        <textarea
          ref="field"
          v-model="draft"
          class="min-h-0 flex-1 resize-none border-0 bg-transparent p-1 text-sm outline-none"
          :aria-label="t('diagrams.notes.text')"
          :aria-invalid="!draftValid"
          :data-testid="`note-input-${note.id}`"
        />
        <div class="flex items-center gap-1 border-t border-black/10 px-1 py-0.5 text-xs">
          <span :class="length > NOTE_LIMITS.text ? 'font-semibold text-error' : ''" role="status" :data-testid="`note-counter-${note.id}`">{{ length }} / {{ NOTE_LIMITS.text }}</span>
          <button type="button" class="ms-auto rounded-sm px-1 hover:bg-black/10 disabled:opacity-50" :disabled="!draftValid || busy" :data-testid="`note-save-${note.id}`" @click="commit(note)">{{ t('diagrams.notes.save') }}</button>
          <button type="button" class="rounded-sm px-1 hover:bg-black/10" :data-testid="`note-cancel-${note.id}`" @click="cancel">{{ t('diagrams.notes.cancel') }}</button>
        </div>
      </template>
      <template v-else>
        <div class="min-h-0 flex-1 overflow-auto p-1 [&_a]:underline [&_p]:my-0.5 [&_ul]:list-disc [&_ul]:ps-4" :data-testid="`note-text-${note.id}`" v-html="html(note.text)" />
        <div v-if="note.hiddenInExport || editable" class="flex items-center gap-1 px-1 pb-0.5 text-xs">
          <span v-if="note.hiddenInExport" :data-testid="`note-hidden-${note.id}`">{{ t('diagrams.notes.hiddenInExport') }}</span>
          <button v-if="editable" type="button" class="ms-auto rounded-sm px-1 hover:bg-black/10" :aria-label="t('diagrams.notes.actions')" :aria-expanded="menuFor === note.id" :data-testid="`note-actions-${note.id}`" @click.stop="menuFor = menuFor === note.id ? undefined : note.id">⋯</button>
        </div>
      </template>
      <div v-if="editable && menuFor === note.id" role="menu" class="absolute end-1 bottom-6 z-20 flex min-w-44 flex-col rounded-md border border-accented bg-default p-1 text-default shadow-lg" :data-testid="`note-menu-${note.id}`" @keydown.escape.stop="menuFor = undefined">
        <button type="button" role="menuitem" class="rounded-sm px-2 py-1 text-start hover:bg-elevated" :data-testid="`note-edit-${note.id}`" @click="startEdit(note)">{{ t('diagrams.notes.edit') }}</button>
        <div class="flex gap-1 px-2 py-1" role="group" :aria-label="t('diagrams.notes.colour')">
          <button v-for="color in NOTE_COLORS" :key="color" type="button" role="menuitemradio" :aria-checked="note.color === color" class="size-5 rounded-full border" :class="[COLOURS[color], note.color === color ? 'ring-2 ring-primary' : '']" :aria-label="t(`diagrams.notes.colours.${color}`)" :data-testid="`note-colour-${note.id}-${color}`" @click="setColor(note, color)" />
        </div>
        <button type="button" role="menuitemcheckbox" :aria-checked="note.hiddenInExport" class="rounded-sm px-2 py-1 text-start hover:bg-elevated" :data-testid="`note-export-${note.id}`" @click="toggleExport(note)">{{ t('diagrams.notes.hideInExports') }}</button>
        <button type="button" role="menuitem" class="rounded-sm px-2 py-1 text-start hover:bg-elevated" :data-testid="`note-link-start-${note.id}`" @click="beginLink(note)">{{ t('diagrams.notes.linkToShape') }}</button>
        <button v-for="shapeId in note.links" :key="shapeId" type="button" role="menuitem" class="rounded-sm px-2 py-1 text-start hover:bg-elevated" :data-testid="`note-unlink-${note.id}-${shapeId}`" @click="emit('unlink', note.id, shapeId); menuFor = undefined">{{ t('diagrams.notes.removeLink') }} ({{ shapeId.slice(0, 4) }})</button>
        <button type="button" role="menuitem" class="rounded-sm px-2 py-1 text-start text-error hover:bg-elevated" :data-testid="`note-remove-${note.id}`" @click="emit('remove', note.id); menuFor = undefined">{{ t('diagrams.notes.remove') }}</button>
      </div>
    </div>
  </div>
</template>
