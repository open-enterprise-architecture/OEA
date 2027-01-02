<script setup lang="ts">
import { ConnectionMode, VueFlow, useVueFlow, type NodeDragEvent, type NodeMouseEvent } from '@vue-flow/core'
import '@vue-flow/core/dist/style.css'
import '@vue-flow/node-resizer/dist/style.css'
import { computed, inject, nextTick, onBeforeUnmount, onMounted, provide, ref, shallowRef, useId, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRouter } from 'vue-router'
import type { listEntityConnections } from '../../../shared/api/entityDetails'
import { useEntityDetails } from '../../../shared/state/entityDetails'
import { revealProperties } from '../../../shared/layout/panelLayout'
import { PROPERTIES_HOST } from '../../../shared/layout/propertiesHost'
import { registerCanvas } from '../../../shared/state/jump'
import { ownsSelection, releaseCanvas, select as selectSubject } from '../../../shared/state/selection'
import { usePageActive, usePageInView } from '../../../shared/workspace/inView'
import { PAGE_IN_VIEW } from '../../../shared/workspace/tabContext'
import {
  CANVAS_LIMITS,
  fetchAllowedConnections,
  fetchDiagramEntityChildren,
  fetchDiagramView,
  findDiagramConnections,
  type AllowedConnectionResult,
  type DiagramEntity,
  type DiagramEntityDetails,
  type DiagramView,
  type DiagramViewWrite,
} from '../api/diagramView'
import { fetchMetatypes } from '../../metamodel/api/metamodel'
import { fetchOrganizationModel } from '../../metamodel/api/organization'
import { uploadCollaborationValue } from '../api/collaborationValues'
import { inBatches, INLINE_VALUE_BYTES, operationsBetween, utf8Bytes } from '../collab/diffOperations'
import { createUndoStack } from '../collab/undo'

/** The most bytes of a message the server takes (262,144) with room for the envelope. */
const MAX_FRAME_BYTES = 250_000
/** A change typed into a field is sent after this pause in the typing. */
const TYPING_PAUSE_MS = 400
import type { AppliedOperation, DragShape, RestoredMessage, SubmitResult, WireOperation } from '../collab/session'
import { useOfflineEditing, type OfflineSession } from '../offline/useOfflineEditing'
import { applyInverse, removeEntity } from '../offline/localChanges'
import { applyPlan, MAX_KEPT_OPERATIONS, type KeptDeletion, type NotAppliedEntry, type ShownState } from '../offline/offlineContent'
import type { UndoEntry } from '../collab/undo'
import { fetchEntityHistory, fetchEntityVersion } from '../../entity/api/history'
import type { EntityDeletionPreview } from '../../entity/api/entityDeletion'
import { isDeletionPending } from '../../../shared/state/pendingDeletion'
import { session as appSession } from '../../../shared/state/session'
import ChangesNotAppliedPanel from './ChangesNotAppliedPanel.vue'
import AddExistingDialog from './AddExistingDialog.vue'
import StencilList from './StencilList.vue'
import StencilPopup from './StencilPopup.vue'
import AssignmentDialog from './AssignmentDialog.vue'
import ConnectedElementDialog from './ConnectedElementDialog.vue'
import ConnectionEdges, { type EdgeDraw } from './ConnectionEdges.vue'
import ConnectionOfferDialog, { type OfferedConnection } from './ConnectionOfferDialog.vue'
import ChildrenQuestionDialog from './ChildrenQuestionDialog.vue'
import ConflictsPanel, { type ConflictItem } from './ConflictsPanel.vue'
import ConnectionTypeDialog from './ConnectionTypeDialog.vue'
import DeleteFromRepositoryDialog from './DeleteFromRepositoryDialog.vue'
import EntityDetailsPanel from './EntityDetailsPanel.vue'
import NConnectionPanel from './NConnectionPanel.vue'
import NoteLayer from './NoteLayer.vue'
import ThreadMarkers from '../threads/ThreadMarkers.vue'
import type { ThreadAnchor, ThreadSummary } from '../threads/threadApi'
import type { ThreadState } from '../threads/threadState'
import { addOperation, applyOperation, fromView as noteFromView, NOTE_DEFAULT_SIZE, NOTE_LIMITS, touchesNotes, type NoteModel } from '../notes/noteModel'
import NewParentDialog from './NewParentDialog.vue'
import RemoveContainerDialog from './RemoveContainerDialog.vue'
import ViewpointChangeDialog from './ViewpointChangeDialog.vue'
import {
  addNConnection,
  dropAddedNConnection,
  keepNConnection,
  NO_N_EDITS,
  nConnectionsEdited,
  pruneNConnections,
  removeNConnection,
  shownCount,
  type AddedNConnection,
  type NConnectionEdits,
  type RemovedNConnection,
} from '../state/nConnections'
import {
  addAssignment,
  addCreated,
  assignmentBlock,
  assignmentLanesAbove,
  containmentChange,
  forgetShape,
  hasPendingAssignments,
  markContained,
  NO_ASSIGNMENT_EDITS,
  assignmentsEdited,
  organizationContext,
  parentContainer,
  pruneAssignments,
  removalBlocked,
  removalNeeded,
  removeAssignment,
  replaceOrgUnit,
  savedAssignments,
  severalPersons,
  shownAssignments,
  TASK_ELEMENTS,
  type AssignmentEdits,
  type AssignmentField,
  type OrganizationContext,
  type Part,
  type SavedAssignment,
  type ShownAssignment,
} from '../state/assignments'
import { bpmnSymbol, flowStyle } from '../state/bpmnSymbols'
import { stencilGroups } from '../state/stencils'
import { collectionOf, DATA_STORE, isDataKey, withoutParent } from '../state/dataObjects'
import {
  abbreviation,
  applyEdit,
  bpmnFlowWarnings,
  canContain,
  applyNewEntityEdit,
  containerAt,
  descendantsOf,
  drawnShapes,
  editBlocked,
  expandAncestors,
  hiddenShapes,
  COLLAPSED_SIZE,
  laneDrop,
  laneVertical,
  laneRoles,
  lanesIn,
  layoutLanes,
  placeLane,
  resizeAcross,
  resizeAlongOnGrid,
  setOrientation,
  effectiveParent,
  fromView,
  fromViewLine,
  growContainers,
  hasUnsavedChanges,
  isEdgeUnsaved,
  isBpmnView,
  isUnsaved,
  nextLineMove,
  cornerOn,
  layoutChildren,
  levelOf,
  limitPosition,
  limitSize,
  moveTree,
  nestBlock,
  notationElementOf,
  nestShape,
  parentOfShape,
  sameParent,
  withoutShapeLines,
  placeExisting,
  placeNew,
  placementBlock,
  ptToPx,
  pxToPt,
  PX_PER_PT,
  defaultSize,
  visualHint,
  writeRequest,
  type CanvasLine,
  type CanvasShape,
  type EntityEdits,
  type FieldChange,
  type ParentChanges,
  type ParentTarget,
  type ShapeAssignments,
  type ShapeData,
} from '../state/canvasModel'
import {
  addBendPoint,
  applyNewConnectionEdit,
  connectedCenter,
  connectedOptions,
  connectionLength,
  connectionOptions,
  edgeBlock,
  edgeBends,
  edgeLabel,
  edgeRoute,
  labelPointOf,
  routeBounds,
  edgeSubject,
  fromViewEdge,
  nConnectionCountOf,
  hierarchyRoute,
  moveBendPoint,
  newEdge,
  nudgeBendPoint,
  removeBendPoint,
  withRouting,
  withoutShapeEdges,
  type CanvasEdge,
  type ConnectedOption,
  type ConnectionOption,
  type Point,
  type Routing,
} from '../state/edgeModel'
import { GRID, snap, snapBox } from '../state/grid'
import { gridPrefs, setGridShown } from '../state/gridPrefs'
import CanvasGrid from './CanvasGrid.vue'
import EntityShape from './EntityShape.vue'
import CollabPresenceLayer from './CollabPresenceLayer.vue'
import type { PresenceSource } from '../collab/session'

// The canvas editor of a diagram (SCR-021, US-074; design D6 of us-074-diagram-canvas): pan and
// zoom, the stencil list of the viewpoint, "Add existing", moving, resizing and removing shapes, and
// "Save" of the whole layout. A reader sees the canvas read-only. Positions and sizes are kept in
// pt (canvasModel.ts); the canvas draws them in px. The details panel (design D3 of
// us-074-diagram-entity-details) opens on the selected shape; its changes of the entity are kept
// here with the unsaved changes and saved with the layout. The edges (design D5 of
// us-074-diagram-connections) are lines between shapes: drawn from a handle to another shape, shown on
// request when an existing entity is placed, or added with a connected new element. A holder of
// entity:delete may delete the entity of a shape or edge from the repository (design D6 of
// s17-entity-delete): after the confirmation it is deleted at once, outside the explicit save, and the
// shapes and edges of everything deleted leave the canvas.
// `interactive` (default `true`) is `false` where a page only shows the diagram, as the OEA diagrams embedded in the documentation of the
// web portal (design D4 of us-071-portal-entity-documentation): the shapes, edges, containers, hierarchy lines and assignments are
// drawn as stored, with pan, zoom and "Fit" only. There is no selection, focus ring, context menu, details panel, panel of the
// n-connections, "Show children", keyboard move or marker for incomplete, conflicting or warned items, and the canvas reads nothing.
// `reader` (only with `interactive` false) is the page of a diagram in the web portal (SCR-052, design D3 of us-187-portal-diagrams): a shape
// or an edge is selected with a click or the focus and published as a plain entity for the panel of the portal, a double click or Enter
// emits `open`, and the indicator of the n-connections opens their panel read-only; its list comes from `reader.connections`.
// `showNotes` draws the sticky notes of the view read-only on a canvas without interaction (the notes of a released diagram, US-186).
// `panelsInProperties` (set by the page of a diagram, US-170 design D7 of us-170-main-window) shows the details panel and the panel of the
// n-connections in the properties panel of the main window, through the host element that the window provides: they stay in the
// component tree of the canvas and are teleported. The canvas publishes its subject on every click. Without the host, and in a canvas
// embedded in documentation, the panels stand beside the canvas.
// `presence` is the collaboration session of the page (US-161, design D8 of us-161-collaboration-presence): the canvas shows the pointers and
// selections of the others and tells the session about the own pointer and selection; without it the canvas works alone.
const props = withDefaults(defineProps<{ view: DiagramView; version: number; editable: boolean; canDelete?: boolean; fetchFn?: typeof fetch; interactive?: boolean; reader?: DiagramReader; showNotes?: boolean; presence?: EditingSource; threads?: ThreadState; openThreadId?: string; panelsInProperties?: boolean; stencils?: boolean }>(), { interactive: true, stencils: undefined })
/** What a canvas of a reader calls: the connections of an edge, by the operation the reader may call. */
interface DiagramReader {
  connections: typeof listEntityConnections
}
/** Whether shapes and edges are selected by click and focus. */
const selectable = computed(() => props.interactive || props.reader !== undefined)
/** The session as the canvas uses it: presence, and the editing part (absent in a canvas without a live session). */
type EditingSource = PresenceSource & {
  submit?: (ops: WireOperation[]) => Promise<SubmitResult>
  replay?: (baseSeq: number, groups: WireOperation[][]) => ReturnType<NonNullable<OfflineSession['replay']>>
  viewRead?: (operationSeq: number) => void
  handlers?: { applied?: (operation: AppliedOperation) => void; resync?: () => void; restored?: (message: RestoredMessage) => void }
}
const emit = defineEmits<{ saved: [view: DiagramView]; reload: []; pending: [count: number, entries: string[]]; 'comment-at': [anchor: ThreadAnchor]; 'open-thread': [threadId: string]; open: [entityId: number, name: string] }>()
const { t } = useI18n()
const router = useRouter()
const entityDetails = useEntityDetails()

const flowId = `diagram-canvas-${useId()}`
/** The type of the data a stencil carries when it is dragged onto the canvas: it names this canvas, so that the diagram on the other side of the work area refuses it (US-171, design D2). */
const STENCIL_TYPE = `application/x-oea-stencil-${flowId.toLowerCase()}`
const { screenToFlowCoordinate, zoomIn, zoomOut, fitView, setNodes, setCenter, viewport, snapToGrid, snapGrid } = useVueFlow(flowId)
// The library snaps in px; 5 pt are 20/3 px. It snaps only during the own drag of a shape (`dragStart` to `dragStop`): as a permanent setting it
// would also snap every node when it is mounted and every converted point (stencil drop, bend point, comment place); US-121, design D3.
snapGrid.value = [ptToPx(GRID), ptToPx(GRID)]

/** The shapes of a view, with the lanes stacked: the restacked shapes are the baseline, so that loading is no unsaved change (design D1 of us-074-bpmn-pools-and-lanes). */
function laidOut(view: DiagramView): CanvasShape[] {
  const list = view.shapes.map(fromView)
  return isBpmnView(view) ? layoutLanes(list, view.viewpoint.effectiveMappings) : list
}

// the sticky notes (US-165, design D1 and D7 of us-165-diagram-notes-and-threads): changed by operations of the session only
const notes = ref<NoteModel[]>((props.view.notes ?? []).map(noteFromView))
/** the confirmed notes: the state the server last confirmed, the base of the changes made offline */
const savedNotes = ref<NoteModel[]>((props.view.notes ?? []).map(noteFromView))
const linkingNote = ref<string>()
const commentMode = ref(false)

const shapes = ref<CanvasShape[]>(laidOut(props.view))
const saved = ref<CanvasShape[]>(laidOut(props.view))
const edges = ref<CanvasEdge[]>(props.view.edges.map(fromViewEdge))
const savedEdges = ref<CanvasEdge[]>(props.view.edges.map(fromViewEdge))
// nesting (design D4 of us-074-diagram-nesting): the hierarchy lines, the unsaved parent changes of saved
// entities, and the questions of the editor
const lines = ref<CanvasLine[]>(props.view.hierarchyLines.map(fromViewLine))
const savedLines = ref<CanvasLine[]>(props.view.hierarchyLines.map(fromViewLine))
const parents = ref<ParentChanges>({})
const childrenAsk = ref<string>()
const childrenOpen = ref(false)
// BPMN (design D3 to D6 of us-074-bpmn-process-diagrams): the descriptions the details panel read (shown by text annotations)
const descriptions = ref<Record<number, string>>({})
const parentAsk = ref<{ shapeId: string; target: ParentTarget; parentName?: string }>()
const parentOpen = ref(false)
const removeAsk = ref<{ ids: string[]; name: string; count: number; all?: boolean }>()
const removeOpen = ref(false)
// viewpoint conflicts (design D5 of us-074-diagram-viewpoint-change): the dialog "Change viewpoint", the shapes and
// edges a save named as conflicts although the view did not mark them, and the notice that the save is blocked
const changeOpen = ref(false)
const flagged = ref(new Set<string>())
const blockedByConflicts = ref(false)
// assignments of lanes, pools and tasks (us-075-lane-assignments): the organization model of the instance, the unsaved
// changes, and the open search
const organization = ref<OrganizationContext>()
const assignmentEdits = ref<AssignmentEdits>(NO_ASSIGNMENT_EDITS)
// the n-connections of the edges (us-066-lineage-view): the unsaved changes and the edge whose panel is open
const nEdits = ref<NConnectionEdits>(NO_N_EDITS)
const nPanel = ref<string>()
const assigning = ref<{ shapeId: string; part: Part; title: string }>()
const assignOpen = ref(false)
const selectedId = ref<string>()
const selectedEdgeId = ref<string>()
const surface = ref<HTMLElement>()
const adding = ref(false)
const failure = ref<string>()
const rejected = ref(false)
const notice = ref<string>()
/** `bend` names the bend point of a menu opened on a handle, `at` the place in pt of a menu opened on a line (design D4 of us-123-bend-points) */
const menu = ref<{ x: number; y: number; edge: boolean; bend?: number; at?: Point }>()
// drawing connections: the type choice, "Add connected element" and the offer of existing connections
const typeChoice = ref<{ source: CanvasShape; target: CanvasShape; options: ConnectionOption[] }>()
const typeOpen = ref(false)
const connectedOpen = ref(false)
const connectedList = ref<ConnectedOption[]>([])
const connectedLoading = ref(false)
const connectedFailed = ref(false)
const offer = ref<{ source: CanvasShape; target: CanvasShape; id: number; name: string; metatypeId: string }[]>([])
const offerOpen = ref(false)
// "Delete from repository": the entity to delete and its confirmation
const deleting = ref<number>()
const deleteOpen = ref(false)
/** the answers of the metamodel for pairs of metatypes, for the session of the editor */
const allowedCache = new Map<string, AllowedConnectionResult>()
// the details panel: the changes of the saved entities, the messages of a rejected save, and what a save answered 409
const edits = ref<EntityEdits>({})
/** A short outline in the colour of the author on a shape that someone else changed (UC-24 step 4). */
const outlines = ref<Record<string, number>>({})
const panelOpen = ref(false)
// the properties panel of the main window (US-170, design D7): the host of the teleported panels and the selection of this canvas
const propertiesHost = inject(PROPERTIES_HOST, undefined)
const inFrame = computed(() => props.panelsInProperties === true && !!propertiesHost?.value)
/** the panels show where they stand: beside the canvas always, in the properties panel while this canvas holds the selection */
const panelsShown = computed(() => !inFrame.value || ownsSelection(flowId))
// In the background of the work area the canvas reacts to no key and closes its menu (US-173, design D7). The panels it teleports into the
// properties panel are children of the hidden page, but shown there: they get "in view" while they show.
const pageInView = usePageInView()
const pageActive = usePageActive()
provide(PAGE_IN_VIEW, computed(() => pageInView.value || (inFrame.value && panelsShown.value)))
watch(pageInView, (shownNow) => {
  if (!shownNow) closeMenu()
})
const reloadToken = ref(0)
const fieldErrors = ref(new Map<string, string>())

// ---- editing without a connection (US-164, design D1 to D10 of us-164-offline-diagram-editing) ----
// While the session is lost an editor keeps editing: `flush` counts the changes instead of sending them and the record is written encrypted
// to the device. On the next `welcome` the changes are replayed as groups per element, the view is read as the new confirmed state, and
// what the server did not apply is listed in "Changes not applied". The logic is in `useOfflineEditing`; the canvas supplies its state.

/** The person who keeps changes on this device: a person holding `entity:write`. */
function personId(): number | undefined {
  const principal = appSession.me?.principal
  return principal?.principalType === 'person' && typeof principal.id === 'number' ? principal.id : undefined
}
const mayKeepOffline = computed(() => personId() !== undefined && (appSession.me?.permissions ?? []).some((entry) => entry.permission === 'entity:write'))
/** Whether the canvas takes changes: the page allows it, and no replay or read of the record is running. */
const canEdit = computed(() => props.editable && !offline.merging.value && !offline.restoring.value)

function shownState(): ShownState {
  return { shapes: shapes.value, edges: edges.value, lines: lines.value, edits: edits.value, parents: parents.value, assignmentEdits: assignmentEdits.value, nEdits: nEdits.value, incomplete: incomplete.value, kept: [], notes: notes.value }
}

function setShownState(state: ShownState) {
  shapes.value = state.shapes
  edges.value = state.edges
  lines.value = state.lines
  edits.value = state.edits
  parents.value = state.parents
  assignmentEdits.value = state.assignmentEdits
  nEdits.value = state.nEdits
  incomplete.value = state.incomplete
  notes.value = state.notes ?? notes.value
  if (selectedId.value && !shapes.value.some((shape) => shape.id === selectedId.value)) selectedId.value = undefined
  if (selectedEdgeId.value && !edges.value.some((edge) => edge.id === selectedEdgeId.value) && !lines.value.some((line) => line.id === selectedEdgeId.value)) selectedEdgeId.value = undefined
  reloadToken.value += 1
}

/** The request of a shown state, for the records of other tabs. */
function requestOfState(state: ShownState): DiagramViewWrite {
  return heldBack(writeRequest(state.shapes, state.edits, state.edges, state.lines, state.parents, state.assignmentEdits, organization.value?.ids ?? {}, state.nEdits), state.incomplete)
}

/** The confirmed state as a request, without what the kept deletions took from the shown state (they count once, as the deletion). */
function confirmedWithout(base: { shapes: CanvasShape[]; edges: CanvasEdge[]; lines: CanvasLine[] }, kept: KeptDeletion[]): DiagramViewWrite {
  const shapeIds = new Set(kept.flatMap((entry) => entry.shapes.map((shape) => shape.id)))
  const edgeIds = new Set(kept.flatMap((entry) => entry.edges.map((edge) => edge.id)))
  const lineIds = new Set(kept.flatMap((entry) => entry.lines.map((line) => line.id)))
  return writeRequest(
    base.shapes.filter((shape) => !shapeIds.has(shape.id)),
    {},
    base.edges.filter((edge) => !edgeIds.has(edge.id) && !shapeIds.has(edge.sourceShapeId) && !shapeIds.has(edge.targetShapeId)),
    base.lines.filter((line) => !lineIds.has(line.id) && !shapeIds.has(line.parentShapeId) && !shapeIds.has(line.childShapeId)),
    {},
    NO_ASSIGNMENT_EDITS,
    {},
    NO_N_EDITS,
  )
}

/** The view read after a replay is the new confirmed state; the pending inputs of incomplete entities stay on the page (D4). */
function takeView(view: DiagramView, held: ShownState) {
  adopt(view)
  liveVersion.value = view.diagram.version
  incomplete.value = {}
  const keys = new Set(Object.entries(held.incomplete).filter(([, entry]) => entry.missing.length > 0).map(([key]) => key))
  if (keys.size === 0) return
  const heldShapes = held.shapes.filter((shape) => (shape.newEntity && keys.has(shape.newEntity.key)) || (shape.entityId !== undefined && keys.has(String(shape.entityId)) && !shapes.value.some((entry) => entry.id === shape.id)))
  shapes.value = [...shapes.value.map((shape) => (shape.entityId !== undefined && keys.has(String(shape.entityId)) ? (held.shapes.find((entry) => entry.id === shape.id) ?? shape) : shape)), ...heldShapes.filter((shape) => shape.newEntity)]
  const present = new Set(shapes.value.map((shape) => shape.id))
  edges.value = [...edges.value, ...held.edges.filter((edge) => edge.newConnection && keys.has(edge.newConnection.key) && present.has(edge.sourceShapeId) && present.has(edge.targetShapeId))]
  edits.value = Object.fromEntries(Object.entries(held.edits).filter(([id]) => keys.has(id)))
  incomplete.value = Object.fromEntries(Object.entries(held.incomplete).filter(([key]) => keys.has(key)))
}

function hideKept(list: KeptDeletion[]) {
  const shapeIds = new Set(list.flatMap((entry) => entry.shapes.map((shape) => shape.id)))
  const edgeIds = new Set(list.flatMap((entry) => entry.edges.map((edge) => edge.id)))
  const lineIds = new Set(list.flatMap((entry) => entry.lines.map((line) => line.id)))
  if (shapeIds.size === 0 && edgeIds.size === 0 && lineIds.size === 0) return
  shapes.value = shapes.value.filter((shape) => !shapeIds.has(shape.id)).map((shape) => (shape.parentShapeId && shapeIds.has(shape.parentShapeId) ? { ...shape, parentShapeId: undefined } : shape))
  edges.value = edges.value.filter((edge) => !edgeIds.has(edge.id) && !shapeIds.has(edge.sourceShapeId) && !shapeIds.has(edge.targetShapeId))
  lines.value = lines.value.filter((line) => !lineIds.has(line.id) && !shapeIds.has(line.parentShapeId) && !shapeIds.has(line.childShapeId))
}

/** The shapes, edges and lines of a deletion that ended without being applied come back from the confirmed state (D10). */
function showAgain(entry: KeptDeletion) {
  const have = new Set(shapes.value.map((shape) => shape.id))
  const want = new Set(entry.shapes.map((shape) => shape.id))
  const back = saved.value.filter((shape) => want.has(shape.id) && !have.has(shape.id))
  const fallback = back.length === 0 ? entry.shapes.filter((shape) => !have.has(shape.id)) : []
  shapes.value = parentsFirst([...shapes.value, ...back, ...fallback])
  const present = new Set(shapes.value.map((shape) => shape.id))
  const haveEdges = new Set(edges.value.map((edge) => edge.id))
  const wantEdges = new Set(entry.edges.map((edge) => edge.id))
  const edgesBack = (savedEdges.value.some((edge) => wantEdges.has(edge.id)) ? savedEdges.value : entry.edges).filter((edge) => wantEdges.has(edge.id) && !haveEdges.has(edge.id) && present.has(edge.sourceShapeId) && present.has(edge.targetShapeId))
  edges.value = [...edges.value, ...edgesBack]
  const haveLines = new Set(lines.value.map((line) => line.id))
  lines.value = [...lines.value, ...entry.lines.filter((line) => !haveLines.has(line.id) && present.has(line.parentShapeId) && present.has(line.childShapeId))]
  if (entry.edit) edits.value = { ...edits.value, [entry.entityId]: entry.edit }
}

const offlineLabel = computed(() => {
  const count = offline.count.value
  if (offline.sessionEnded.value) return t('diagrams.offline.sessionEnded', { count }, count)
  return count > 0 ? t('diagrams.offline.status', { count }, count) : t('diagrams.offline.statusEmpty')
})

const offlineLostText = computed(() => {
  const lost = offline.lost.value
  if (!lost) return ''
  const reason = lost.reason === 'withdrawn' ? t('diagrams.collaboration.status.withdrawn') : lost.reason === 'deleted' ? t('diagrams.collaboration.status.deleted') : t('diagrams.collab.noAccess')
  return `${t('diagrams.offline.lost', { count: lost.count }, lost.count)} ${reason}`
})

/** "Log in again": the pending write of the record is waited for, then the login opens with this page as the return address (D1). */
async function loginAgain() {
  await offline.flushed()
  await router.push({ path: '/login', query: { returnTo: `/diagrams/${props.view.diagram.id}` } })
}

function showNotApplied() {
  // the title has an ID of its own per page (design D7 of us-173-work-area-tabs): found in the page of the canvas or in the properties panel
  const selector = '[data-testid="not-applied-title"]'
  const title = surface.value?.closest('[data-tab-page]')?.querySelector<HTMLElement>(selector) ?? propertiesHost?.value?.querySelector<HTMLElement>(selector) ?? document.querySelector<HTMLElement>(selector)
  title?.setAttribute('tabindex', '-1')
  title?.focus()
}

/** The entities this page knows, for "Add existing" without a network: those the view shows. */
const knownEntities = computed<DiagramEntity[]>(() => {
  const seen = new Map<number, DiagramEntity>()
  for (const shape of [...saved.value, ...shapes.value]) {
    if (shape.entityId === undefined || seen.has(shape.entityId)) continue
    const type = props.view.viewpoint.allowedMetatypes.find((entry) => entry.id === shape.metatypeId)
    seen.set(shape.entityId, {
      id: shape.entityId,
      name: shape.name,
      metatype: { id: shape.metatypeId, name: type?.name ?? '', abbreviation: abbreviation(props.view, shape.metatypeId) ?? '' },
      childCount: shape.childCount ?? 0,
      parentEntityId: shape.parentEntityId ?? null,
      imported: shape.imported === true,
    } as unknown as DiagramEntity)
  }
  return [...seen.values()]
})

const offline = useOfflineEditing({
  diagramId: props.view.diagram.id,
  fetchFn: props.fetchFn,
  personId,
  session: () => props.presence as OfflineSession | undefined,
  shown: shownState,
  setShown: setShownState,
  confirmed: () => ({ shapes: saved.value, edges: savedEdges.value, lines: savedLines.value, notes: savedNotes.value }),
  setConfirmed: (state) => {
    saved.value = state.shapes
    savedEdges.value = state.edges
    savedLines.value = state.lines
    savedNotes.value = state.notes ?? savedNotes.value
  },
  candidate: () => candidate(),
  confirmedRequest: (kept) => confirmedWithout({ shapes: saved.value, edges: savedEdges.value, lines: savedLines.value }, kept),
  requestsOf: (content) => ({ base: confirmedWithout(content.base!, content.shown?.kept ?? []), candidate: requestOfState(content.shown!) }),
  readView: async () => {
    try {
      return await fetchDiagramView(props.view.diagram.id, props.fetchFn)
    } catch {
      return undefined
    }
  },
  takeView,
  hideKept,
  showAgain,
  deliver: (operation) => appliedOperation(operation),
  withUploads: (ops) => withUploads(ops),
  reload: () => emit('reload'),
  tell: (key, params) => {
    notice.value = key ? t(key, params ?? {}) : undefined
  },
  recordUndo: (state) => {
    undoStack.recordOffline(state)
    undoCount.value = undoStack.size()
  },
  dropUndo: () => {
    undoStack.dropOffline()
    undoCount.value = undoStack.size()
  },
})

const selectedShape = computed(() => shapes.value.find((shape) => shape.id === selectedId.value))
const selectedEdge = computed(() => edges.value.find((edge) => edge.id === selectedEdgeId.value))
const selectedSymbol = computed(() => (selectedShape.value ? bpmnSymbol(notation.value, notationElementOf(props.view, selectedShape.value.metatypeId))?.kind : undefined))
const subject = computed(() => selectedShape.value ?? (selectedEdge.value ? edgeSubject(selectedEdge.value, shapes.value) : undefined))
/** Own changes are not confirmed yet: the viewpoint cannot change meanwhile (design D11). */
const dirty = computed(() => inflight.value || hasUnsavedChanges(shapes.value, saved.value, edits.value, edges.value, savedEdges.value, lines.value, savedLines.value, parents.value, assignmentEdits.value, nEdits.value))
watch([selectedId, selectedEdgeId], ([shape, edge]) => {
  panelOpen.value = shape !== undefined || edge !== undefined
})
watch(selectedId, (id) => props.presence?.selectionChanged(id ? [id] : []))

/** The own pointer in pt on the canvas, for the other participants. */
function presencePointer(event: PointerEvent) {
  if (!props.presence) {
    return
  }
  const point = screenToFlowCoordinate({ x: event.clientX, y: event.clientY })
  props.presence.pointerMoved(pxToPt(point.x), pxToPt(point.y))
}

/** The box of a shape in pt for the outline of a selection of another participant. */
function presenceBounds(shapeId: string) {
  const shape = drawnShapes(shownShapes.value).find((entry) => entry.id === shapeId)
  return shape && !hiddenIds.value.has(shape.id) ? { x: shape.x, y: shape.y, width: shape.width, height: shape.height } : undefined
}

watch(
  () => props.view,
  (view) => adopt(view),
)

function adopt(view: DiagramView) {
  notes.value = (view.notes ?? []).map(noteFromView)
  savedNotes.value = (view.notes ?? []).map(noteFromView)
  linkingNote.value = undefined
  savedByShape.value = assignmentsOf(view)
  shapes.value = laidOut(view)
  saved.value = laidOut(view)
  edges.value = view.edges.map(fromViewEdge)
  savedEdges.value = view.edges.map(fromViewEdge)
  lines.value = view.hierarchyLines.map(fromViewLine)
  savedLines.value = view.hierarchyLines.map(fromViewLine)
  parents.value = {}
  assignmentEdits.value = NO_ASSIGNMENT_EDITS
  nEdits.value = NO_N_EDITS
  // a reader keeps the open panel: the view changed through others, and the panel closes with its edge
  if (!props.reader) nPanel.value = undefined
  descriptions.value = {}
  selectedId.value = shapes.value.some((shape) => shape.id === selectedId.value) ? selectedId.value : undefined
  selectedEdgeId.value = edges.value.some((edge) => edge.id === selectedEdgeId.value) ? selectedEdgeId.value : undefined
  offer.value = []
  failure.value = undefined
  rejected.value = false
  flagged.value = new Set()
  blockedByConflicts.value = false
  edits.value = {}
  fieldErrors.value = new Map()
  attempted = ''
  liveVersion.value = props.version
  // an open panel reads its entity again: it has a new version after a save
  reloadToken.value += 1
}

// the assignments of the shapes (us-075-lane-assignments D3, D6, D8)
/** The saved assignments by shape, as the last view read or saved them. */
const assignmentsOf = (view: DiagramView) => new Map(view.shapes.map((shape) => [shape.id, savedAssignments(shape)]))
const savedByShape = ref(assignmentsOf(props.view))
const noSaved: SavedAssignment[] = []
const savedOf = (shapeId: string): SavedAssignment[] => savedByShape.value.get(shapeId) ?? noSaved
/** The part a lane or pool of the diagram stands for: its entity is an organizational unit or a role (design D8); none for another shape. */
function lanePart(shape: CanvasShape): 'orgUnit' | 'role' | undefined {
  if (!organization.value) return undefined
  const element = notationElementOf(props.view, shape.metatypeId)
  if (element !== 'bpmn:Lane' && element !== 'bpmn:Pool') return undefined
  const part = organization.value.partOf(shape.metatypeId)
  return part === 'orgUnit' || part === 'role' ? part : undefined
}
const shapeIndex = computed(() => new Map(shapes.value.map((shape) => [shape.id, shape])))
/** Whether the shape is drawn as data object or data store: it lies in a container for the layout only and gets no assignment from a lane (design D4 of us-083-bpmn-data-objects). */
const isDataShape = (shape: CanvasShape): boolean => bpmn.value && isDataKey(notationElementOf(props.view, shape.metatypeId))
const isStoreShape = (shape: CanvasShape): boolean => bpmn.value && notationElementOf(props.view, shape.metatypeId) === DATA_STORE
function lanesAbove(shapeId: string, list?: CanvasShape[]) {
  if (!organization.value) return []
  const own = list ? list.find((shape) => shape.id === shapeId) : shapeIndex.value.get(shapeId)
  if (own && isDataShape(own)) return []
  return assignmentLanesAbove(list ?? shapes.value, shapeId, lanePart, list ? undefined : shapeIndex.value)
}
/** Whether the shape shows assignments: a lane, pool or task, a shape in an assignment lane, or a data store with its realizing elements. */
function carriesAssignments(shape: CanvasShape): boolean {
  if (isDataShape(shape)) return isStoreShape(shape)
  const element = notationElementOf(props.view, shape.metatypeId)
  return element === 'bpmn:Lane' || element === 'bpmn:Pool' || (element !== undefined && TASK_ELEMENTS.includes(element)) || lanesAbove(shape.id).length > 0
}
const shownOf = (shape: CanvasShape): ShownAssignment[] => markContained(shownAssignments(savedOf(shape.id), assignmentEdits.value, shape.id), lanesAbove(shape.id))
/** "×" is offered to an editor: for a saved assignment only with `entity:delete`, never for one that the lane of the shape stands for. */
const removable = (assignment: ShownAssignment): boolean =>
  canEdit.value && assignment.contained !== true && !shownByEdge(assignment) && (assignment.pending || props.canDelete === true)
/** A "Realized By" that an edge of the diagram shows is removed with its edge, not with "×" (design D8 of us-083-bpmn-data-objects). */
const shownByEdge = (assignment: ShownAssignment): boolean =>
  assignment.part === 'realizer' && assignment.connectionId !== undefined && edges.value.some((edge) => edge.connectionId === assignment.connectionId)
function shapeAssignments(shape: CanvasShape): ShapeAssignments {
  const shown = shownOf(shape)
  return {
    orgUnit: shown.find((entry) => entry.part === 'orgUnit'),
    roles: shown.filter((entry) => entry.part === 'role'),
    persons: shown.filter((entry) => entry.part === 'person'),
    realizers: shown.filter((entry) => entry.part === 'realizer'),
    removable,
    remove: (assignment) => unassign(shape.id, assignment),
  }
}
/** What the request already holds: the new connections of edges and the new entities of shapes. */
function heldCounts(): { connections: number; entities: number } {
  return {
    connections: new Set(edges.value.flatMap((edge) => (edge.newConnection ? [edge.newConnection.key] : []))).size,
    entities: shapes.value.filter((shape) => shape.newEntity).length,
  }
}

const metatypeNames = computed(() => new Map(props.view.viewpoint.allowedMetatypes.map((type) => [type.id, type.name])))
const bpmn = computed(() => isBpmnView(props.view))
/** Whether a shape takes nested shapes: every shape, but in a `bpmn2` diagram only pool, lane and sub-process (design D5). */
const mayContain = computed(() => canContain(props.view))
const notation = computed(() => props.view.viewpoint.notation)
const mappings = computed(() => props.view.viewpoint.effectiveMappings)
/** Sets the shapes; in a `bpmn2` diagram the containers grow and the lanes are stacked on every change (design D1 of us-074-bpmn-pools-and-lanes). */
function commit(list: CanvasShape[]) {
  shapes.value = bpmn.value ? layoutLanes(list, mappings.value) : growContainers(list)
}
/** Whether a shape is a drop container: it takes nested shapes, is not collapsed and not hidden by a collapsed sub-process. */
function droppable(list: CanvasShape[]): (shape: CanvasShape) => boolean {
  const hidden = hiddenShapes(list)
  return (shape) => mayContain.value(shape) && !shape.collapsed && !hidden.has(shape.id)
}
const isLaneShape = (shape: CanvasShape) => bpmn.value && notationElementOf(props.view, shape.metatypeId) === 'bpmn:Lane'
const hiddenIds = computed(() => hiddenShapes(shapes.value))
const visibleEdges = computed(() => edges.value.filter((edge) => !hiddenIds.value.has(edge.sourceShapeId) && !hiddenIds.value.has(edge.targetShapeId)))

/** The warnings of the pool rules of the flows for the layout as it is now (design D6); never stored, never sent. */
const flowWarnings = computed(() => (props.interactive && bpmn.value ? bpmnFlowWarnings(shapes.value, visibleEdges.value, props.view.viewpoint.effectiveMappings) : new Map()))
const warningText = (kind: 'sequence-crosses-pool' | 'message-within-pool') =>
  kind === 'sequence-crosses-pool' ? t('diagrams.bpmn.sequenceCrossesPool') : t('diagrams.bpmn.messageWithinPool')
function selectFirstWarning() {
  const first = visibleEdges.value.find((edge) => flowWarnings.value.has(edge.id))
  if (first) {
    selectEdge(first.id)
  }
}

function update(id: string, change: (shape: CanvasShape) => CanvasShape) {
  shapes.value = shapes.value.map((shape) => (shape.id === id ? change(shape) : shape))
}

function rename(id: string, name: string) {
  const shape = shapes.value.find((entry) => entry.id === id)
  if (!shape?.editing) {
    return
  }
  const trimmed = name.trim()
  if (trimmed.length === 0) {
    // a new shape without a name is not kept, nor are its edges
    dropShape(id)
    return
  }
  update(id, (entry) => ({ ...entry, name: trimmed, editing: false, error: undefined }))
}

/** The absolute box in pt of a resize event: the position of a nested shape is relative to its container, the model keeps it absolute. */
function resizeBox(id: string, params: { x: number; y: number; width: number; height: number }) {
  const shape = shapes.value.find((entry) => entry.id === id)
  const container = shape?.parentShapeId ? shapes.value.find((entry) => entry.id === shape.parentShapeId) : undefined
  return {
    x: limitPosition(pxToPt(params.x) + (container?.x ?? 0)),
    y: limitPosition(pxToPt(params.y) + (container?.y ?? 0)),
    width: limitSize(pxToPt(params.width)),
    height: limitSize(pxToPt(params.height)),
  }
}

/** The handle of a resize moves: the others see the new box while the handle is dragged (US-163, D1). */
function resizing(id: string, params: { x: number; y: number; width: number; height: number }) {
  const gesture = ownDrag.value
  if (gesture?.id === id) gesture.resized = true
  if (!props.presence || !gesture || gesture.cancelled || gesture.id !== id) return
  gesture.sent = true
  props.presence.dragMoved([{ id, ...resizeGeometry(id, resizeBox(id, params)) }])
}

/** The box of a resize on the grid: all four edges of a shape; a pool or lane is snapped when the lanes are stacked (design D4). */
function resizeGeometry(id: string, box: { x: number; y: number; width: number; height: number }) {
  return bpmn.value && laneRoles(shapes.value, mappings.value).has(id) ? box : snapBox(box)
}

function resized(id: string, params: { x: number; y: number; width: number; height: number }) {
  const gesture = ownDrag.value?.id === id ? ownDrag.value : undefined
  if (gesture?.cancelled) {
    // a resize that was cancelled (Escape, lost focus): the shape returns to its confirmed box
    ownDrag.value = undefined
    setNodes(nodes.value)
    return
  }
  if (gesture && !gesture.resized) {
    // a press on a handle without a movement changes nothing, off the grid as well (design D4)
    finishGesture()
    return
  }
  const box = resizeGeometry(id, resizeBox(id, params))
  if (gesture?.sent) props.presence?.dragMoved([{ id, ...box }], true)
  resizeTo(id, box)
  if (gesture) finishGesture()
}

function resizeTo(id: string, box: { x: number; y: number; width: number; height: number }) {
  const role = bpmn.value ? laneRoles(shapes.value, mappings.value).get(id) : undefined
  if (role) {
    // a lane changes its extent along the lanes only; a pool or lane with lanes also its extent across them (design D1, D5)
    let list = shapes.value
    if (role.role === 'host') {
      list = resizeAcross(list, id, role.vertical ? { start: box.y, extent: box.height } : { start: box.x, extent: box.width }, mappings.value)
    }
    commit(resizeAlongOnGrid(list, id, role.vertical ? box.width : box.height, role.vertical, mappings.value))
    return
  }
  update(id, (entry) => ({ ...entry, ...box, error: undefined }))
  // a container keeps its children and grows with its own container
  commit(growContainers(fitAround(shapes.value, id)))
}

/** A container resized smaller than what is nested in it keeps the room of its nested shapes. */
function fitAround(list: CanvasShape[], id: string): CanvasShape[] {
  const inside = descendantsOf(list, id)
  const shape = list.find((entry) => entry.id === id)
  if (!shape || inside.length === 0) {
    return list
  }
  const left = Math.min(shape.x, ...inside.map((entry) => entry.x))
  const top = Math.min(shape.y, ...inside.map((entry) => entry.y))
  const right = Math.max(shape.x + shape.width, ...inside.map((entry) => entry.x + entry.width))
  const bottom = Math.max(shape.y + shape.height, ...inside.map((entry) => entry.y + entry.height))
  return list.map((entry) =>
    entry.id === id ? { ...entry, x: left, y: top, width: limitSize(right - left), height: limitSize(bottom - top) } : entry,
  )
}

/**
 * Removes a shape with what is nested in it and their edges and lines; the changes of an entity or
 * connection that nothing shows any more are discarded.
 */
function dropShape(id: string) {
  const gone = new Set([id, ...descendantsOf(shapes.value, id).map((shape) => shape.id)])
  // the assignments that the lanes around a shape stand for go with it: the connection is removed (design D8)
  let next = assignmentEdits.value
  for (const goneId of gone) {
    const left = lanesAbove(goneId).filter((lane) => !gone.has(lane.shapeId))
    const outcome = containmentChange(next, savedOf(goneId), goneId, left, [], true)
    if (!('blocked' in outcome)) next = outcome.edits
    next = forgetShape(next, goneId)
  }
  assignmentEdits.value = next
  commit(shapes.value.filter((shape) => !gone.has(shape.id)))
  edges.value = [...gone].reduce((rest, shapeId) => withoutShapeEdges(rest, shapeId), edges.value)
  lines.value = withoutShapeLines(lines.value, gone)
  pruneEdits()
}

function pruneEdits() {
  const shown = new Set<number>()
  shapes.value.forEach((shape) => shape.entityId !== undefined && shown.add(shape.entityId))
  edges.value.forEach((edge) => edge.connectionId !== undefined && shown.add(edge.connectionId))
  const kept = Object.fromEntries(Object.entries(edits.value).filter(([id]) => shown.has(Number(id))))
  if (Object.keys(kept).length !== Object.keys(edits.value).length) {
    edits.value = kept
  }
  assignmentEdits.value = pruneAssignments(assignmentEdits.value, new Set(shapes.value.map((shape) => shape.id)))
  const keptParents = Object.fromEntries(Object.entries(parents.value).filter(([id]) => shown.has(Number(id))))
  if (Object.keys(keptParents).length !== Object.keys(parents.value).length) {
    parents.value = keptParents
  }
}

/** Tells the main window what the canvas shows: the entity of the shape or edge, or the diagram when nothing is selected. */
function publishSubject() {
  if (!props.reader && (!props.interactive || props.panelsInProperties !== true)) return
  const shown = selectedShape.value ?? (selectedEdge.value ? edgeSubject(selectedEdge.value, shapes.value) : undefined)
  const diagram = { kind: 'diagram' as const, id: props.view.diagram.id, name: props.view.diagram.name }
  if (!shown) {
    selectSubject(diagram)
    return
  }
  const entity = shown.entityId !== undefined ? { kind: 'entity' as const, entityId: shown.entityId, name: shown.name, ...(selectedEdgeId.value !== undefined ? { connection: true } : {}) } : diagram
  selectSubject(props.reader ? entity : { kind: 'canvas', owner: flowId, fallback: entity })
}

// the subject changes without a click too: a new entity gets its ID, someone renames or removes it; the selection follows as long as
// this canvas holds it, so that the panel is never empty and the entity stays selected when the page is left
watch(
  () => [selectedId.value, selectedEdgeId.value, subject.value?.entityId, subject.value?.name],
  () => {
    if (ownsSelection(flowId)) publishSubject()
  },
)

function selectShape(id: string | undefined) {
  if (!selectable.value) return
  // a hidden shape is reached by expanding the collapsed sub-process around it (design D3)
  if (id && hiddenIds.value.has(id)) {
    commit(expandAncestors(shapes.value, id))
  }
  selectedId.value = id
  selectedEdgeId.value = undefined
  // every click publishes, also on the shape that is selected already
  publishSubject()
}

/** A double click or Enter of a reader: the entity of the shape or the connection of the edge (never of a hierarchy line). */
function openSelected() {
  const shown = selectedShape.value ?? (selectedEdge.value ? edgeSubject(selectedEdge.value, shapes.value) : undefined)
  if (props.reader && shown?.entityId !== undefined) emit('open', shown.entityId, shown.name)
}

function openShape(event: NodeMouseEvent) {
  if (!props.reader) return
  selectShape(event.node.id)
  openSelected()
}

function openEdge(id: string) {
  if (!props.reader) return
  selectEdge(id)
  openSelected()
}

function selectEdge(id: string | undefined) {
  if (!selectable.value) return
  if (commentMode.value && id) {
    const place = edgePlace(id)
    commentAt({ kind: 'edge', targetId: id, x: place?.x ?? 0, y: place?.y ?? 0 })
    return
  }
  selectedEdgeId.value = id
  selectedId.value = undefined
  menu.value = undefined
  publishSubject()
}

// ---- drags of others and the own drag (US-163, design D1, D3, D4 of us-163-live-shape-movement) ----

/** A drag without a message for this long has ended: the shape shows its confirmed geometry again (D3). */
const REMOTE_DRAG_MS = 2000
/** The gesture of the person: the shape and what is nested in it, until the drop; `live` is the place Vue Flow reported last (px). */
const ownDrag = shallowRef<{ id: string; ids: Set<string>; cancelled: boolean; sent: boolean; live?: { x: number; y: number }; resized?: boolean }>()
// without an own drag the library does not snap, also when the drag ended because another person removed the shape (US-121, design D3)
watch(ownDrag, (gesture) => { if (!gesture) snapToGrid.value = false }, { flush: 'sync' })
/** whether the end of the drag is still to be sent: after the operations of the drop */
let dropPending = false
const reducedMotion = ref(false)
/** the time of the last message of a drag that timed out, by participant */
const timedOut = ref<Record<string, number>>({})
const dragTimers = new Map<string, { at: number; timer: ReturnType<typeof setTimeout> }>()

/** The drags of the others that count: not timed out, of a shape this canvas shows, not of the own gesture; the last message wins. */
const remoteDrags = computed(() => {
  const out = new Map<string, { geometry: DragShape; participantId: string }>()
  const drags = props.presence?.state.drags
  if (!drags) return out
  const own = ownDrag.value?.ids
  const known = new Set(shapes.value.map((shape) => shape.id))
  const live = Object.entries(drags)
    .filter(([id, drag]) => timedOut.value[id] !== drag.at)
    .sort((a, b) => a[1].at - b[1].at)
  for (const [participantId, drag] of live) {
    for (const geometry of drag.shapes) {
      if (known.has(geometry.id) && !hiddenIds.value.has(geometry.id) && !own?.has(geometry.id)) out.set(geometry.id, { geometry, participantId })
    }
  }
  return out
})

/** The shapes with the geometry of the remote drags: for drawing only, never the shown, confirmed or candidate state. */
const shownShapes = computed(() => {
  if (remoteDrags.value.size === 0) return shapes.value
  let list = shapes.value
  for (const [id, { geometry }] of remoteDrags.value) {
    const current = list.find((shape) => shape.id === id)
    if (!current) continue
    list = moveTree(list, id, round(geometry.x - current.x), round(geometry.y - current.y)).map((shape) =>
      shape.id === id ? { ...shape, width: geometry.width, height: geometry.height } : shape,
    )
  }
  return list
})

const dragColour = (participantId: string): number => props.presence?.state.participants.find((participant) => participant.participantId === participantId)?.colour ?? 1

function syncDragTimers() {
  const drags = props.presence?.state.drags ?? {}
  for (const [id, entry] of dragTimers) {
    if (!drags[id]) {
      clearTimeout(entry.timer)
      dragTimers.delete(id)
    }
  }
  for (const id of Object.keys(timedOut.value)) {
    if (!drags[id]) {
      const { [id]: _gone, ...rest } = timedOut.value
      timedOut.value = rest
    }
  }
  for (const [id, drag] of Object.entries(drags)) {
    if (dragTimers.get(id)?.at === drag.at) continue
    clearTimeout(dragTimers.get(id)?.timer)
    const wait = Math.max(0, REMOTE_DRAG_MS - (Date.now() - drag.at))
    dragTimers.set(id, { at: drag.at, timer: setTimeout(() => (timedOut.value = { ...timedOut.value, [id]: drag.at }), wait) })
  }
}
watch(() => Object.entries(props.presence?.state.drags ?? {}).map(([id, drag]) => `${id}@${drag.at}`).join('|'), syncDragTimers, { immediate: true })

/** The shape the person starts to drag or resize, with what is nested in it: remote geometry does not move it (D4). */
function beginGesture(id: string) {
  if (!canEdit.value) return
  ownDrag.value = { id, ids: new Set([id, ...descendantsOf(shapes.value, id).map((shape) => shape.id)]), cancelled: false, sent: false }
}

function dragStart(event: NodeDragEvent) {
  beginGesture(event.node.id)
  // the library snaps this drag only: the event comes before its first move (design D3)
  snapToGrid.value = canEdit.value
}

/** The shape follows the pointer: the others get its absolute geometry (D1). */
function dragging(event: NodeDragEvent) {
  const gesture = ownDrag.value
  if (!gesture || gesture.id !== event.node.id) return
  gesture.live = { x: event.node.computedPosition.x, y: event.node.computedPosition.y }
  if (!props.presence || gesture.cancelled) return
  const box = drawnShapes(shapes.value).find((shape) => shape.id === gesture.id)
  if (!box) return
  gesture.sent = true
  props.presence.dragMoved([{ id: gesture.id, x: limitPosition(snap(pxToPt(event.node.computedPosition.x))), y: limitPosition(snap(pxToPt(event.node.computedPosition.y))), width: box.width, height: box.height }])
}

/** The end of the drag goes out once the operations of the drop have been sent (or at once, when there are none). */
function finishDrop() {
  if (!dropPending) return
  dropPending = false
  props.presence?.dragEnded()
}

/** The drop is made: the end follows the operations that the next flush sends; where nothing will be sent it follows at once. */
function finishGesture() {
  const sentGeometry = ownDrag.value?.sent === true
  ownDrag.value = undefined
  // a press that never moved told the others nothing: it has no end either
  dropPending = sentGeometry
  if (parentOpen.value || !submitFn.value) {
    finishDrop()
    return
  }
  void nextTick().then(() => schedule())
}

/** Escape, a lost focus or lost edit access: the drag ends for the others at once and the drop sends nothing (D1). */
function cancelGesture() {
  bendDraft.value = undefined
  const gesture = ownDrag.value
  if (!gesture || gesture.cancelled) return
  snapToGrid.value = false
  gesture.cancelled = true
  dropPending = false
  props.presence?.dragEnded()
}

function gestureKey(event: KeyboardEvent) {
  if (!pageInView.value) return
  if (event.key === 'Escape') cancelGesture()
}

const nodes = computed(() => {
  // the geometry of a shape under a remote drag is drawn at the relayed place; the shapes themselves stay as they are (US-163, D3)
  const byId = new Map(shownShapes.value.map((shape) => [shape.id, shape]))
  const drawn = new Map(drawnShapes(shownShapes.value).map((shape) => [shape.id, shape]))
  const live = ownDrag.value?.live
  const roles = bpmn.value ? laneRoles(shapes.value, mappings.value) : new Map()
  return shapes.value.flatMap((shape, index) => {
    if (hiddenIds.value.has(shape.id)) {
      return []
    }
    // the canvas takes the position of a nested shape relative to its container
    const container = shape.parentShapeId ? byId.get(shape.parentShapeId) : undefined
    const box = drawn.get(shape.id)!
    const shownAt = byId.get(shape.id) ?? shape
    const dragged = remoteDrags.value.get(shape.id)
    const symbol = bpmnSymbol(notation.value, notationElementOf(props.view, shape.metatypeId))
    const role = roles.get(shape.id)
    const data: ShapeData = {
      name: shape.name,
      abbreviation: abbreviation(props.view, shape.metatypeId),
      hint: visualHint(props.view, shape.metatypeId),
      editable: canEdit.value,
      connectable: canEdit.value,
      editing: shape.editing === true,
      unsaved: isUnsaved(shape, saved.value, edits.value, parents.value) || hasPendingAssignments(assignmentEdits.value, shape.id),
      remoteColour: dragged ? dragColour(dragged.participantId) : outlines.value[shape.id],
      remoteDrag: dragged !== undefined,
      missingMandatory: props.interactive ? shape.missingMandatory : [],
      error: props.interactive ? shape.error : undefined,
      conflict: props.interactive && isConflict(shape),
      metatypeName: metatypeNames.value.get(shape.metatypeId) ?? '',
      container: shapes.value.some((entry) => entry.parentShapeId === shape.id),
      collapsed: shape.collapsed === true,
      collapsible: canEdit.value && symbol?.kind === 'sub-process',
      toggle: () => toggleCollapsed(shape.id),
      resizeEdges: shape.collapsed ? [] : role ? resizeEdges(role) : 'all',
      vertical: role ? role.vertical : symbol?.kind === 'pool' && shape.orientation === 'vertical',
      ...(canEdit.value && role?.role === 'lane' && shape.id === selectedId.value && !shape.editing
        ? { insertLane: { vertical: role.vertical, insert: (side: 'before' | 'after') => insertLane(shape.id, side) } }
        : {}),
      symbol,
      ...(symbol?.kind === 'data-object' ? { collection: collectionOf(shape, edits.value) } : {}),
      ...(carriesAssignments(shape) ? { assignments: shapeAssignments(shape) } : {}),
      description:
        shape.newEntity?.description ?? (shape.entityId !== undefined ? (edits.value[shape.entityId]?.description ?? descriptions.value[shape.entityId]) : undefined),
      rename: (name) => rename(shape.id, name),
      resized: (params) => resized(shape.id, params),
      resizeStart: () => beginGesture(shape.id),
      resizing: (params) => resizing(shape.id, params),
    }
    return [
      {
        id: shape.id,
        type: 'entity',
        // an own drag keeps the place Vue Flow reported, whatever else makes the nodes new (US-163, D4)
        position: live && ownDrag.value?.id === shape.id ? { x: live.x - ptToPx(container?.x ?? 0), y: live.y - ptToPx(container?.y ?? 0) } : { x: ptToPx(shownAt.x - (container?.x ?? 0)), y: ptToPx(shownAt.y - (container?.y ?? 0)) },
        ...(container ? { parentNode: container.id } : {}),
        ...(dragged && !reducedMotion.value ? { class: 'oea-remote-drag' } : {}),
        style: { width: `${ptToPx(box.width)}px`, height: `${ptToPx(box.height)}px` },
        draggable: canEdit.value,
        selected: shape.id === selectedId.value,
        zIndex: index,
        data,
      },
    ]
  })
})

/** The edges a resize drags: a lane its far edge along the lanes; a pool or lane with lanes also the two edges across them. */
function resizeEdges(role: { role: 'lane' | 'host'; vertical: boolean }): ('top' | 'bottom' | 'left' | 'right')[] {
  const along = role.vertical ? 'right' : 'bottom'
  if (role.role === 'lane') return [along]
  return role.vertical ? ['top', 'bottom', 'right'] : ['left', 'right', 'bottom']
}

/** A shape or edge the viewpoint does not allow, as the view marked it or a rejected save named it. */
function isConflict(item: { id: string; conflict?: boolean }): boolean {
  return item.conflict === true || flagged.value.has(item.id)
}

const conflictItems = computed<ConflictItem[]>(() => !props.interactive ? [] : [
  ...shapes.value.filter(isConflict).map((shape): ConflictItem => ({ id: shape.id, kind: 'shape', name: shape.name, entityId: shape.entityId })),
  ...edges.value.filter(isConflict).map((edge): ConflictItem => ({ id: edge.id, kind: 'edge', name: edgeLabel(edge, shapes.value), entityId: edge.connectionId })),
])

// Vue Flow pauses its watcher of the `nodes` prop while it writes its own changes (selection, measured sizes) back in the
// same tick, so that an update of ours in that tick is lost: after a real click on the toggle of a shape the shape kept
// its old data. The store is therefore set from our nodes after every change, which merges them into the graph nodes.
watch(nodes, (list) => setNodes(list), { flush: 'post' })

const lineDraws = computed<EdgeDraw[]>(() =>
  lines.value.flatMap((line) => {
    if (hiddenIds.value.has(line.parentShapeId) || hiddenIds.value.has(line.childShapeId)) {
      return []
    }
    const path = hierarchyRoute(line, drawnShapes(shownShapes.value))
    const parent = shapes.value.find((shape) => shape.id === line.parentShapeId)
    const child = shapes.value.find((shape) => shape.id === line.childShapeId)
    return path
      ? [
          {
            id: line.id,
            label: `${parent?.name ?? ''} → ${child?.name ?? ''}`,
            route: path,
            bends: [],
            selected: line.id === selectedEdgeId.value,
            unsaved: !savedLines.value.some((entry) => entry.id === line.id),
            incomplete: [],
            hierarchy: true,
          },
        ]
      : []
  }),
)

const edgeDraws = computed<EdgeDraw[]>(() => [
  ...lineDraws.value,
  ...visibleEdges.value.flatMap((edge) => {
    const shown = draftOf(edge)
    const route = edgeRoute(shown, drawnShapes(shownShapes.value))
    return route
      ? [
          {
            id: edge.id,
            label: edgeLabel(edge, shapes.value),
            hint: visualHint(props.view, edge.metatypeId),
            route,
            bends: shown.points,
            selected: edge.id === selectedEdgeId.value,
            unsaved: isEdgeUnsaved(edge, savedEdges.value, edits.value),
            incomplete: props.interactive ? edge.missingMandatory : [],
            error: props.interactive ? edge.error : undefined,
            conflict: props.interactive && isConflict(edge),
            nCount: selectable.value ? shownCount(nEdits.value, edge.connectionId, nConnectionCountOf(edge)) : 0,
            nUnsaved: nEdits.value.added.some((entry) => entry.edgeConnectionId === edge.connectionId) || nEdits.value.removed.some((entry) => entry.edgeConnectionId === edge.connectionId),
            flow: flowStyle(notation.value, notationElementOf(props.view, edge.metatypeId)),
            ...(flowWarnings.value.has(edge.id) ? { warning: warningText(flowWarnings.value.get(edge.id)!) } : {}),
          },
        ]
      : []
  }),
])

function toFlow(x: number, y: number): Point {
  return screenToFlowCoordinate({ x, y })
}

/** The course of new connections: the default of the viewpoint of the view (design D6 of us-122-connection-routing). */
const defaultRouting = computed<Routing>(() => props.view.viewpoint.defaultRouting)

/** "Right-angled", "Straight" and "Curved" of the menu and the toolbar, in this order. */
const ROUTINGS: { routing: Routing; icon: string }[] = [
  { routing: 'orthogonal', icon: 'i-lucide-corner-down-right' },
  { routing: 'straight', icon: 'i-lucide-slash' },
  { routing: 'curved', icon: 'i-lucide-spline' },
]

/** The edge in another course, with its bend points kept; one step for the undo (design D5). */
function setRouting(routing: Routing) {
  const edge = selectedEdge.value
  menu.value = undefined
  if (!canEdit.value || !edge || edge.routing === routing) return
  updateEdge(edge.id, (entry) => withRouting(entry, routing))
}

function updateEdge(id: string, change: (edge: CanvasEdge) => CanvasEdge) {
  edges.value = edges.value.map((edge) => (edge.id === id ? change(edge) : edge))
}

/**
 * The place of a dragged bend point (design D3 of us-123-bend-points): a draft of the canvas that only the drawing applies, so that the
 * model changes once, on the release. `start` are the points of the edge when the drag began.
 */
const bendDraft = shallowRef<{ id: string; index: number; point: Point; start: Point[] }>()

function draftOf(edge: CanvasEdge): CanvasEdge {
  const draft = bendDraft.value
  return draft?.id === edge.id ? moveBendPoint(edge, draft.index, draft.point) : edge
}

// the draft ends when the points of its edge are not those of its start (the index would name another point), when the edge is gone, or
// when the person may not edit any more
watch([edges, canEdit], () => {
  const draft = bendDraft.value
  if (!draft) return
  const edge = edges.value.find((entry) => entry.id === draft.id)
  if (!canEdit.value || !edge || !samePoints(edge.points, draft.start)) bendDraft.value = undefined
}, { flush: 'sync' })

function samePoints(a: Point[], b: Point[]): boolean {
  return a.length === b.length && a.every((point, index) => point.x === b[index]!.x && point.y === b[index]!.y)
}

/** A comment is placed or a note linked: a click on a line or a handle changes no point. */
const placing = computed(() => commentMode.value || linkingNote.value !== undefined)

function addBendAt(id: string, point: Point) {
  const edge = edges.value.find((entry) => entry.id === id)
  const route = edge ? edgeRoute(edge, drawnShapes(shapes.value)) : undefined
  if (!canEdit.value || !edge || !route) {
    return
  }
  const added = addBendPoint(edge, route, point, edgeBends(edge, drawnShapes(shapes.value)))
  notice.value = added ? undefined : t('diagrams.canvas.tooManyBendPoints', { count: CANVAS_LIMITS.bendPoints })
  if (added && added !== edge) {
    updateEdge(id, () => added)
  }
}

function bendAdded(id: string, point: Point) {
  if (placing.value) return
  addBendAt(id, point)
}

function bendDragged(id: string, index: number, point: Point) {
  const edge = edges.value.find((entry) => entry.id === id)
  if (!canEdit.value || !edge || !edge.points[index]) return
  const start = bendDraft.value?.id === id ? bendDraft.value.start : edge.points
  bendDraft.value = { id, index, point: snappedPoint(point), start }
}

function snappedPoint(point: Point): Point {
  return { x: snap(point.x), y: snap(point.y) }
}

function bendDropped(id: string, index: number) {
  const draft = bendDraft.value
  bendDraft.value = undefined
  const edge = edges.value.find((entry) => entry.id === id)
  const stored = edge?.points[index]
  if (!draft || draft.id !== id || draft.index !== index || !canEdit.value || !stored) return
  if (draft.point.x !== stored.x || draft.point.y !== stored.y) {
    updateEdge(id, (entry) => moveBendPoint(entry, index, draft.point))
  }
}

function bendNudged(id: string, index: number, key: 'ArrowLeft' | 'ArrowRight' | 'ArrowUp' | 'ArrowDown', major: boolean) {
  if (!canEdit.value) return
  const edge = edges.value.find((entry) => entry.id === id)
  const next = edge ? nudgeBendPoint(edge, index, key, major) : undefined
  if (next && next !== edge) updateEdge(id, () => next)
}

function bendRemoved(id: string, index: number) {
  if (placing.value || !canEdit.value) return
  updateEdge(id, (edge) => (edge.points[index] ? removeBendPoint(edge, index) : edge))
}

/** "Remove bend point" of the menu of a handle: the focus goes to the line, which keeps the edge selected. */
function removeBendFromMenu() {
  const entry = menu.value
  const id = selectedEdgeId.value
  menu.value = undefined
  if (entry?.bend === undefined || !id) return
  bendRemoved(id, entry.bend)
  void nextTick(() => surface.value?.querySelector<HTMLElement>(`[data-testid="edge-hit-${id}"]`)?.focus())
}

/** "Add bend point" of the menu of a line: at the pointer, or from the keyboard in the middle of the longest segment. */
function addBendFromMenu() {
  const entry = menu.value
  const edge = selectedEdge.value
  menu.value = undefined
  if (!edge) return
  const route = edgeRoute(edge, drawnShapes(shapes.value))
  const at = entry?.at ?? (route ? labelPointOf(route) : undefined)
  if (at) addBendAt(edge.id, at)
}

function bendMenu(id: string, index: number, x: number, y: number) {
  if (!props.interactive) return
  selectEdge(id)
  menu.value = { x, y, edge: true, bend: index }
}

/** The center of the visible canvas in pt, moved a little for each shape that already has it. */
function visibleCenter(metatypeId: string): { x: number; y: number } {
  const rect = surface.value?.getBoundingClientRect()
  const point = screenToFlowCoordinate({ x: (rect?.left ?? 0) + (rect?.width ?? 0) / 2, y: (rect?.top ?? 0) + (rect?.height ?? 0) / 2 })
  return freePlace({ x: pxToPt(point.x), y: pxToPt(point.y) }, metatypeId)
}

/** The center for a new shape of the type: where its snapped corner lies, moved by 10 pt for each shape that has the place (design D4). */
function freePlace(center: { x: number; y: number }, metatypeId: string): { x: number; y: number } {
  const size = defaultSize(props.view, metatypeId)
  const at = (place: { x: number; y: number }) => {
    const corner = cornerOn(place, size)
    return { x: corner.x + size.width / 2, y: corner.y + size.height / 2 }
  }
  let place = at(center)
  // each step passes a shape that has the place; at the limit of the canvas the corner cannot move on, so the steps are counted
  for (let step = 0; step < shapes.value.length; step += 1) {
    if (!shapes.value.some((shape) => Math.abs(shape.x + shape.width / 2 - place.x) < 1 && Math.abs(shape.y + shape.height / 2 - place.y) < 1)) break
    place = at({ x: place.x + 10, y: place.y + 10 })
  }
  return place
}

function room(forNew: boolean): boolean {
  const block = placementBlock(shapes.value, forNew)
  notice.value =
    block === 'shapes'
      ? t('diagrams.canvas.tooManyShapes', { count: CANVAS_LIMITS.shapes })
      : block === 'new'
        ? t('diagrams.canvas.tooManyNew', { count: CANVAS_LIMITS.newEntities })
        : undefined
  return block === undefined
}

// ---- the stencil list and its pop-up (US-171, design D2 to D8 of us-171-stencil-list) ----
// A stencil that is dropped, clicked or chosen with Enter opens the pop-up; until the person chooses, no shape, entity or operation exists.
// The pop-up asks for the name, offers existing entities and checks the name; this part places what it hands over.

/** the stencil list is shown while the page grants writing; without the prop it follows `editable` (a canvas that is mounted on its own) */
const stencilsShown = computed(() => props.interactive && (props.stencils ?? props.editable))
const stencilTypes = computed(() => stencilGroups(props.view))
/** the open pop-up: the type, and the place of the drop in pt (none for a click or Enter: the center of the visible canvas) */
const popup = ref<{ typeId: string; at?: { x: number; y: number }; key: number }>()
let popupKey = 0
const stage = ref<HTMLElement>()
const stencilList = ref<InstanceType<typeof StencilList>>()
/** the width of list and canvas, and the size of the surface, in px; unmeasured until the browser reports them */
const stageWidth = ref<number>()
const surfaceSize = ref({ width: 0, height: 0 })
const popupType = computed(() => {
  const type = popup.value ? props.view.viewpoint.allowedMetatypes.find((entry) => entry.id === popup.value!.typeId) : undefined
  return type ? { id: type.id, name: type.name } : undefined
})
const popupAnchor = computed(() => {
  const open = popup.value
  if (!open?.at) return { x: (surfaceSize.value.width - 320) / 2, y: Math.max(8, surfaceSize.value.height / 2 - 80) }
  const view = viewport.value
  return { x: ptToPx(open.at.x) * view.zoom + view.x, y: ptToPx(open.at.y) * view.zoom + view.y }
})
const unconfirmedShapes = computed(() => shapes.value.filter((shape) => shape.newEntity && shape.entityId === undefined).map((shape) => ({ shapeId: shape.id, name: shape.name, metatypeId: shape.metatypeId })))

function openPopup(typeId: string, at?: { x: number; y: number }) {
  if (!canEdit.value || !stencilsShown.value || !metatypeNames.value.has(typeId) || !room(false)) return
  popup.value = { typeId, at, key: ++popupKey }
}

function chooseStencil(typeId: string) {
  stencilList.value?.closeOver(false)
  openPopup(typeId)
}

/** Closes the pop-up and puts the focus where it belongs: on the stencil after a cancel, on the canvas after a placement. */
function closePopup(focus: 'stencil' | 'canvas' | 'none') {
  const typeId = popup.value?.typeId
  popup.value = undefined
  if (focus === 'stencil') void nextTick(() => stencilList.value?.focusType(typeId))
  else if (focus === 'canvas') void nextTick(() => surface.value?.focus())
}

/** A new entity with the name from the pop-up at the place of the drop; in a container it becomes a child of the container's entity (design D6). */
function createNamed(name: string) {
  const open = popup.value
  if (!open || !canEdit.value) return
  if (!room(true)) return closePopup('stencil')
  const fresh = placeNew(props.view, open.typeId, freePlace(open.at ?? visibleCenter(open.typeId), open.typeId))
  const shape: CanvasShape = { ...fresh, name, editing: false }
  shapes.value = [...shapes.value, shape]
  if (open.at) {
    dropInto(shape, { x: shape.x + shape.width / 2, y: shape.y + shape.height / 2 })
  }
  closePopup('canvas')
  selectShape(shape.id)
}

/** An existing entity at the place of the drop, nested in a container like a shape that was moved there (design D6). */
function placeEntity(entity: DiagramEntity) {
  const open = popup.value
  if (!open || !canEdit.value) return
  if (refusePending(entity.id, entity.name)) return closePopup('stencil')
  if (!room(false)) return closePopup('stencil')
  let shape = placeExisting(props.view, entity, freePlace(open.at ?? visibleCenter(entity.metatype.id), entity.metatype.id))
  let list = [...shapes.value, shape]
  if (open.at) {
    const center = { x: shape.x + shape.width / 2, y: shape.y + shape.height / 2 }
    if (isLaneShape(shape)) {
      // a lane that lands in a vertical pool has width and height swapped, as a new one has (see `dropInto`)
      const drop = laneDrop(list, shape.id, center, mappings.value, droppable(list))
      if (drop.container && drop.index !== undefined && laneVertical(list, mappings.value, drop.container.id)) {
        // the shape keeps its center at the drop
        shape = { ...shape, width: shape.height, height: shape.width, x: center.x - shape.height / 2, y: center.y - shape.width / 2 }
        list = [...shapes.value, shape]
      }
    }
    // settle keeps `shapes.value` without the new shape and restores it when an assignment is refused: the whole placement is then taken back
    settle(list, shape.id)
  } else {
    shapes.value = list
  }
  if (!shapes.value.some((entry) => entry.id === shape.id)) return closePopup('stencil')
  closePopup('canvas')
  selectShape(shape.id)
  void offerConnections(shape)
  // "New parent?" first; "Show children?" opens when that question is closed
  if ((shape.childCount ?? 0) > 0 && mayContain.value(shape)) {
    childrenAsk.value = shape.id
    if (parentOpen.value) childrenWaiting = true
    else childrenOpen.value = true
  }
}
let childrenWaiting = false
watch(parentOpen, (open) => {
  if (!open && childrenWaiting) {
    childrenWaiting = false
    childrenOpen.value = true
  }
})

/** "Show": selects the first shape of the entity, or the new shape, and centers it; a shape in a collapsed sub-process expands it (design D7). */
function showFromPopup(target: { entityId: number } | { shapeId: string }) {
  const found = 'shapeId' in target ? shapes.value.find((shape) => shape.id === target.shapeId) : shapes.value.find((shape) => shape.entityId === target.entityId)
  closePopup('canvas')
  if (!found) return
  selectShape(found.id)
  const shown = shapes.value.find((shape) => shape.id === found.id) ?? found
  centreOn(shown)
}

/**
 * A new element dropped onto a container is nested in it and created as a child of the container's entity,
 * whatever the setting says (design D4 of us-074-diagram-nesting).
 */
function dropInto(shape: CanvasShape, center: { x: number; y: number }) {
  const list = shapes.value
  let container: CanvasShape | undefined
  let placed: CanvasShape[] | undefined
  if (isLaneShape(shape)) {
    // a lane lands beside a lane, or on a label band (design D1): it is nested there among the lanes
    const drop = laneDrop(list, shape.id, center, mappings.value, droppable(list))
    container = drop.container
    if (container && drop.index !== undefined && !nestBlock(list, shape.id, container.id)) {
      // a new lane has the default height along the lanes: its width in a vertical pool
      const turned = laneVertical(list, mappings.value, container.id) ? list.map((entry) => (entry.id === shape.id ? { ...entry, width: entry.height, height: entry.width } : entry)) : list
      placed = placeLane(turned, shape.id, container.id, drop.index, mappings.value)
    }
  } else {
    container = containerAt(list, center, new Set([shape.id]), droppable(list))
  }
  if (!container || nestBlock(list, shape.id, container.id)) {
    return
  }
  const nested = placed ?? nestShape(list, shape.id, container.id)
  // the parent is the nearest container that is no lane of an organizational unit or role (design D8)
  const target = parentOfShape(lanePart(container) ? parentContainer(nested, shape.id, lanePart) : container)
  commit(
    nested.map((entry) =>
      entry.id === shape.id && entry.newEntity
        ? {
            ...entry,
            // a data object or data store is created without a parent, also in a container (design D4 of us-083-bpmn-data-objects)
            newEntity: isDataShape(entry)
              ? withoutParent(entry.newEntity)
              : {
                  ...entry.newEntity,
                  parentEntityId: target && 'entityId' in target ? target.entityId : undefined,
                  parentNewEntityKey: target && 'key' in target ? target.key : undefined,
                },
          }
        : entry,
    ),
  )
  reconcileAssignments([shape.id], new Map([[shape.id, []]]))
}

/** An entity whose deletion from the repository is pending cannot be used in the diagram (US-164, design D10). */
function refusePending(entityId: number | undefined, name?: string): boolean {
  if (!isDeletionPending(entityId)) return false
  notice.value = t('diagrams.offline.pendingRefused', { name: name ?? shapes.value.find((shape) => shape.entityId === entityId)?.name ?? String(entityId) })
  return true
}

function addExisting(entity: DiagramEntity) {
  if (!canEdit.value || refusePending(entity.id, entity.name) || !room(false)) {
    return
  }
  const shape = placeExisting(props.view, entity, visibleCenter(entity.metatype.id))
  shapes.value = [...shapes.value, shape]
  selectShape(shape.id)
  void offerConnections(shape)
  if ((shape.childCount ?? 0) > 0 && mayContain.value(shape)) {
    childrenAsk.value = shape.id
    childrenOpen.value = true
  }
}

/**
 * "Show children" (design D4 of us-074-diagram-nesting): the direct children that the viewpoint allows and
 * the diagram does not show yet are nested in the shape in a grid and the shape grows; a child shown
 * elsewhere gets the composition connection of the pair as an edge where the viewpoint allows its type, else
 * a hierarchy line. A notice names the children of a type the viewpoint does not allow and says when the list
 * was cut off.
 */
async function showChildren(shapeId: string | undefined) {
  if (!props.interactive) return
  childrenOpen.value = false
  childrenAsk.value = undefined
  const container = shapes.value.find((shape) => shape.id === shapeId)
  if (!canEdit.value || !container || container.entityId === undefined) {
    return
  }
  try {
    const outcome = await fetchDiagramEntityChildren(props.view.diagram.id, container.entityId, props.fetchFn)
    if (!outcome.ok) {
      notice.value = t('diagrams.nesting.childrenFailed')
      return
    }
    const current = shapes.value.find((shape) => shape.id === container.id)
    if (!current) {
      return
    }
    const messages: string[] = []
    const shown = new Map<number, CanvasShape>()
    shapes.value.forEach((shape) => shape.entityId !== undefined && !shown.has(shape.entityId) && shown.set(shape.entityId, shape))
    const nestedHere = new Set(descendantsOf(shapes.value, current.id).map((shape) => shape.entityId))
    // data objects and data stores do not nest: they are not placed and not connected, and the notice names them (design D4 of us-083-bpmn-data-objects)
    const dataChildren = outcome.value.items.filter((item) => isDataKey(notationElementOf(props.view, item.entity.metatypeId)))
    const dataIds = new Set(dataChildren.map((item) => item.entity.id))
    const fresh = outcome.value.items.filter((item) => item.allowed && !shown.has(item.entity.id) && !dataIds.has(item.entity.id) && !isDeletionPending(item.entity.id))
    const refused = outcome.value.items.filter((item) => !item.allowed && !shown.has(item.entity.id) && !dataIds.has(item.entity.id))
    const room = Math.max(0, CANVAS_LIMITS.shapes - shapes.value.length)
    const placing = fresh.slice(0, room)
    if (levelOf(shapes.value, current.id) + 1 > CANVAS_LIMITS.nesting && placing.length > 0) {
      messages.push(t('diagrams.nesting.tooDeep', { count: CANVAS_LIMITS.nesting }))
    } else {
      if (placing.length < fresh.length) messages.push(t('diagrams.canvas.tooManyShapes', { count: CANVAS_LIMITS.shapes }))
      const layout = layoutChildren(props.view, shapes.value, current, placing.map((item) => item.entity))
      commit(layout.shapes)
    }
    if (refused.length > 0) {
      messages.push(t('diagrams.nesting.notAllowed', { names: refused.map((item) => item.entity.name).join(', ') }))
    }
    if (dataChildren.length > 0) {
      messages.push(t('diagrams.dataObjects.notNested', { names: dataChildren.map((item) => item.entity.name).join(', ') }))
    }
    // children shown elsewhere: the composition connection as an edge, else a hierarchy line
    for (const item of outcome.value.items) {
      const there = shown.get(item.entity.id)
      if (!there || dataIds.has(item.entity.id) || nestedHere.has(item.entity.id) || there.id === current.id) continue
      const connection = item.compositionConnection
      if (connection?.allowed) {
        const exists = edges.value.some((edge) => edge.connectionId === connection.connection.id && edge.sourceShapeId === current.id && edge.targetShapeId === there.id)
        if (!exists && !edgeBlock(edges.value, false)) {
          edges.value = [...edges.value, newEdge(current.id, there.id, { connectionId: connection.connection.id, name: connection.connection.name, metatypeId: connection.connection.metatypeId }, defaultRouting.value)]
        }
      } else if (!lines.value.some((line) => line.parentShapeId === current.id && line.childShapeId === there.id) && lines.value.length < CANVAS_LIMITS.hierarchyLines) {
        lines.value = [...lines.value, { id: crypto.randomUUID(), parentShapeId: current.id, childShapeId: there.id }]
      }
    }
    if (outcome.value.truncated) {
      messages.push(t('diagrams.nesting.truncated', { count: CANVAS_LIMITS.children }))
    }
    notice.value = messages.length > 0 ? messages.join(' ') : undefined
  } catch {
    notice.value = t('common.backendUnreachable')
  }
}

/**
 * The offer "N connections available" (design D5 of us-074-diagram-connections): when a shape of an
 * existing entity is placed, the connections of the viewpoint between it and the entities already
 * shown. Nothing is added without a choice; a connection that already has an edge between the shapes
 * is not offered again.
 */
async function offerConnections(placed: CanvasShape) {
  offer.value = []
  if (placed.entityId === undefined) {
    return
  }
  const others = [...new Set(shapes.value.map((shape) => shape.entityId).filter((id): id is number => id !== undefined && id !== placed.entityId))]
  try {
    const outcome = await findDiagramConnections(props.view.diagram.id, [placed.entityId], others, props.fetchFn)
    if (!outcome.ok) {
      return
    }
    const found: typeof offer.value = []
    for (const item of outcome.value.items) {
      const [sourceId, targetId] = [item.sourceEntityId, item.targetEntityId]
      const ends = (entityId: number) => (entityId === placed.entityId ? placed : shapes.value.find((shape) => shape.entityId === entityId))
      const source = ends(sourceId)
      const target = ends(targetId)
      const shown = edges.value.some((edge) => edge.connectionId === item.connection.id && edge.sourceShapeId === source?.id && edge.targetShapeId === target?.id)
      const twice = found.some((entry) => entry.id === item.connection.id && entry.source.id === source?.id && entry.target.id === target?.id)
      if (source && target && !shown && !twice) {
        found.push({ source, target, id: item.connection.id, name: item.connection.name, metatypeId: item.connection.metatypeId })
      }
    }
    offer.value = found
  } catch {
    // the offer is a convenience: without an answer nothing is offered
  }
}

/** The edges of the chosen offered connections are added, unsaved. */
function showOffered(ids?: number[]) {
  const chosen = offer.value.filter((entry) => ids === undefined || ids.includes(entry.id))
  const block = edgeBlock(edges.value, false, chosen.length)
  if (block) {
    notice.value = t('diagrams.canvas.tooManyEdges', { count: CANVAS_LIMITS.edges })
    return
  }
  notice.value = undefined
  edges.value = [...edges.value, ...chosen.map((entry) => newEdge(entry.source.id, entry.target.id, { connectionId: entry.id, name: entry.name, metatypeId: entry.metatypeId }, defaultRouting.value))]
  offer.value = []
  offerOpen.value = false
}

const offered = computed<OfferedConnection[]>(() =>
  offer.value.map((entry) => ({
    id: entry.id,
    label: `${entry.name}`,
    metatypeName: props.view.viewpoint.allowedRelations.find((type) => type.id === entry.metatypeId)?.name ?? '',
  })),
)

/** Whether another edge may be added; says why not. */
function roomForEdge(forNew: boolean): boolean {
  const block = edgeBlock(edges.value, forNew)
  notice.value =
    block === 'edges'
      ? t('diagrams.canvas.tooManyEdges', { count: CANVAS_LIMITS.edges })
      : block === 'new'
        ? t('diagrams.canvas.tooManyNewConnections', { count: CANVAS_LIMITS.newConnections })
        : undefined
  return block === undefined
}

async function allowedBetween(source: string, target: string): Promise<AllowedConnectionResult | undefined> {
  const key = `${source}|${target}`
  const known = allowedCache.get(key)
  if (known) {
    return known
  }
  const outcome = await fetchAllowedConnections(source, target, props.fetchFn)
  if (!outcome.ok) {
    return undefined
  }
  allowedCache.set(key, outcome.value)
  return outcome.value
}

/** A line was drawn from the handle of one shape to another: the type of the connection is chosen among the allowed ones. */
async function connect(params: { source: string; target: string }) {
  const source = shapes.value.find((shape) => shape.id === params.source)
  const target = shapes.value.find((shape) => shape.id === params.target)
  if (!canEdit.value || !source || !target || source.editing || target.editing || !roomForEdge(true) || refusePending(source.entityId) || refusePending(target.entityId)) {
    return
  }
  try {
    const result = await allowedBetween(source.metatypeId, target.metatypeId)
    if (!result) {
      notice.value = t('diagrams.connections.loadFailed')
      return
    }
    const options = connectionOptions(props.view, result, { source: notationElementOf(props.view, source.metatypeId), target: notationElementOf(props.view, target.metatypeId) })
    if (options.length === 0) {
      notice.value = t('diagrams.canvas.noConnectionAllowed')
    } else if (options.length === 1) {
      drawConnection(source, target, options[0]!)
    } else {
      typeChoice.value = { source, target, options }
      typeOpen.value = true
    }
  } catch {
    notice.value = t('common.backendUnreachable')
  }
}

function drawConnection(source: CanvasShape, target: CanvasShape, option: ConnectionOption) {
  typeOpen.value = false
  typeChoice.value = undefined
  if (!roomForEdge(true)) {
    return
  }
  // a type that runs only from the target to the source is drawn from the shape that was dragged to
  const [from, to] = option.reversed ? [target, source] : [source, target]
  const edge = newEdge(from.id, to.id, { metatypeId: option.metatypeId, newKey: crypto.randomUUID() }, defaultRouting.value)
  edges.value = [...edges.value, edge]
  selectEdge(edge.id)
}

/** "Add connected element": the allowed connection and target types of the selected shape are read, then chosen. */
async function openConnected() {
  const source = selectedShape.value
  if (!canEdit.value || !source || source.editing) {
    return
  }
  connectedOpen.value = true
  connectedLoading.value = true
  connectedFailed.value = false
  connectedList.value = []
  try {
    const results = new Map<string, AllowedConnectionResult>()
    await Promise.all(
      props.view.viewpoint.allowedMetatypes.map(async (target) => {
        const result = await allowedBetween(source.metatypeId, target.id)
        if (!result) throw new Error('not loaded')
        results.set(target.id, result)
      }),
    )
    connectedList.value = connectedOptions(props.view, results, notationElementOf(props.view, source.metatypeId))
  } catch {
    connectedFailed.value = true
  } finally {
    connectedLoading.value = false
  }
}

/** A new element at the default length of the connection type, to the right of the source, with its connection. */
function addConnected(connectionId: string, targetId: string) {
  const source = selectedShape.value
  connectedOpen.value = false
  if (!canEdit.value || !source || !room(true) || !roomForEdge(true)) {
    return
  }
  const center = connectedCenter(source, connectionLength(props.view, connectionId), defaultSize(props.view, targetId))
  const shape = placeNew(props.view, targetId, center)
  shapes.value = [...shapes.value, shape]
  edges.value = [...edges.value, newEdge(source.id, shape.id, { metatypeId: connectionId, newKey: crypto.randomUUID() }, defaultRouting.value)]
  selectShape(shape.id)
}

/** The stored entity or connection of the selected shape or edge; none for a new one that is not saved yet. */
const deletableEntityId = computed(() => {
  // an imported entity or connection is not deleted from the repository (design D7 of us-108-sbb-governance-protection); the server rejects it too
  if (selectedShape.value) return selectedShape.value.imported ? undefined : selectedShape.value.entityId
  return selectedEdge.value?.imported ? undefined : selectedEdge.value?.connectionId
})

function startRepositoryDelete() {
  const entityId = deletableEntityId.value
  if (!props.canDelete || entityId === undefined || selectedShape.value?.editing) {
    return
  }
  menu.value = undefined
  deleting.value = entityId
  deleteOpen.value = true
}

/**
 * The entity and its cascade were deleted: their shapes and edges leave the canvas, with the edges
 * and unsaved connections that end at them and the unsaved changes of those entities. The other
 * unsaved changes stay; the stored shapes stay hidden in the repository and show again after a restore.
 */
function repositoryDeleted(ids: number[], author?: AppliedOperation['author']) {
  const gone = new Set(ids)
  const removed = new Set(shapes.value.filter((shape) => shape.entityId !== undefined && gone.has(shape.entityId)).map((shape) => shape.id))
  // another person deleted what the own drag holds: the drag ends without an operation and the canvas says who (D4)
  if (author) removedRemotely(removed, author)
  const keepShape = (shape: CanvasShape) => !removed.has(shape.id)
  // what was nested in a deleted shape stays on the canvas, without a container
  const free = (shape: CanvasShape): CanvasShape => (shape.parentShapeId && removed.has(shape.parentShapeId) ? { ...shape, parentShapeId: undefined } : shape)
  const keepEdge = (edge: CanvasEdge) =>
    !(edge.connectionId !== undefined && gone.has(edge.connectionId)) && !removed.has(edge.sourceShapeId) && !removed.has(edge.targetShapeId)
  commit(shapes.value.filter(keepShape).map(free))
  saved.value = saved.value.filter(keepShape).map(free)
  lines.value = withoutShapeLines(lines.value, removed)
  savedLines.value = withoutShapeLines(savedLines.value, removed)
  edges.value = edges.value.filter(keepEdge)
  savedEdges.value = savedEdges.value.filter(keepEdge)
  edits.value = Object.fromEntries(Object.entries(edits.value).filter(([id]) => !gone.has(Number(id))))
  parents.value = Object.fromEntries(Object.entries(parents.value).filter(([id]) => !gone.has(Number(id))))
  pruneEdits()
  if (selectedId.value && removed.has(selectedId.value)) {
    selectedId.value = undefined
  }
  if (selectedEdgeId.value && !edges.value.some((edge) => edge.id === selectedEdgeId.value) && !lines.value.some((line) => line.id === selectedEdgeId.value)) {
    selectedEdgeId.value = undefined
  }
  if (deleting.value !== undefined && gone.has(deleting.value)) deleting.value = undefined
  if (!author) {
    notice.value = undefined
    // a deletion from the repository stays in the history as a gesture that cannot be undone (US-164, design D9)
    undoStack.recordBlocked()
    undoCount.value = undoStack.size()
  }
}

// "Delete from repository" without a connection (US-164, design D10): the deletion is kept with the version of the last preview read on
// this page, or marked to confirm after the merge, and the entity is deletion pending until it is applied, rejected or cancelled.
const previews = new Map<number, EntityDeletionPreview>()
/** the entity whose deletion the dialog asks for after a merge, and the entry of the list "Apply" opened it for */
let confirmingId: number | undefined
let applyingEntry: string | undefined

function keepRepositoryDeletion(entityId: number) {
  const state = offline.snapshot()
  const name = shapes.value.find((shape) => shape.entityId === entityId)?.name ?? edges.value.find((edge) => edge.connectionId === entityId)?.name ?? String(entityId)
  const preview = previews.get(entityId)
  const removed = removeEntity(state, entityId)
  const entry: KeptDeletion = { kind: 'repository', entityId, name, ...(preview ? { version: preview.entity.version } : { toConfirm: true }), ...removed.taken }
  offline.keep(entry, { ...removed.state, kept: state.kept })
  if (!shapes.value.some((shape) => shape.id === selectedId.value)) selectedId.value = undefined
  if (!edges.value.some((edge) => edge.id === selectedEdgeId.value)) selectedEdgeId.value = undefined
  menu.value = undefined
}

function deletedThroughDialog(ids: number[]) {
  repositoryDeleted(ids)
  if (confirmingId !== undefined) {
    offline.confirmedDeletion(confirmingId, true)
    confirmingId = undefined
  }
  if (applyingEntry !== undefined) {
    offline.applied(applyingEntry)
    applyingEntry = undefined
  }
}

watch(deleteOpen, (open) => {
  if (open) return
  // "Cancel" in the dialog that asks after a merge: the deletion is listed as not confirmed
  if (confirmingId !== undefined) offline.confirmedDeletion(confirmingId, false)
  confirmingId = undefined
  applyingEntry = undefined
})

watch(
  () => offline.confirming.value,
  (entry) => {
    if (!entry || deleteOpen.value || !props.canDelete) return
    confirmingId = entry.entityId
    deleting.value = entry.entityId
    deleteOpen.value = true
  },
)

/** The values of the last version of an entity deleted from the repository, to create it anew (D5). */
async function lastVersionOf(entityId: number, metatypeId: string | undefined) {
  const history = await fetchEntityHistory(entityId, { pageSize: 1 }, props.fetchFn)
  const version = await fetchEntityVersion(entityId, history.currentVersion, props.fetchFn)
  const field = (key: string) => version.fields.find((entry) => entry.isSystemField && entry.field === key)?.value ?? undefined
  return {
    metatypeId: metatypeId ?? '',
    name: field('name') ?? version.entityName,
    description: field('description'),
    values: version.fields.filter((entry) => !entry.isSystemField && !entry.restricted && entry.value !== null).map((entry) => ({ propertyDefId: entry.field, value: entry.value as string })),
  }
}

/** "Apply" in the list: the own values of the entry go to the server as one gesture on the current state (D5). */
async function applyEntry(entry: NotAppliedEntry) {
  if (entry.deletion && entry.entityId !== undefined) {
    // a deletion is confirmed again with the current preview
    applyingEntry = entry.id
    deleting.value = entry.entityId
    deleteOpen.value = true
    return
  }
  const submit = props.presence?.submit
  if (!submit || !connected.value || inflight.value || !canEdit.value) return
  inflight.value = true
  failure.value = undefined
  notice.value = undefined
  try {
    const gone = new Set<number>()
    const lastVersions = new Map<number, Awaited<ReturnType<typeof lastVersionOf>>>()
    if (entry.reason === 'deleted' && entry.entityId !== undefined) {
      gone.add(entry.entityId)
      lastVersions.set(entry.entityId, await lastVersionOf(entry.entityId, entry.shapes[0]?.metatypeId))
    }
    const ops = applyPlan(entry, {
      shapes: new Set(saved.value.map((shape) => shape.id)),
      edges: new Set(savedEdges.value.map((edge) => edge.id)),
      lines: new Set(savedLines.value.map((line) => line.id)),
      notes: new Set(savedNotes.value.map((note) => note.id)),
      gone,
      lastVersion: (id) => lastVersions.get(id),
      newId: () => crypto.randomUUID(),
    })
    if (ops.length > 0) {
      for (const batch of inBatches(await withUploads(ops))) {
        const result = await submit(batch)
        if (!result.ok) {
          failure.value = REJECT_KEYS.has(result.code) ? t(`diagrams.collab.reject.${result.code}`, { person: result.person ?? '' }) : t('diagrams.canvas.saveFailed')
          return
        }
      }
    }
    offline.applied(entry.id)
    // the own operations are not echoed to this canvas: the view is read
    const view = await fetchDiagramView(props.view.diagram.id, props.fetchFn)
    if (view) takeView(view, shownState())
  } catch {
    failure.value = t('diagrams.canvas.saveFailed')
  } finally {
    inflight.value = false
  }
}

function removeSelected() {
  if (!canEdit.value) {
    return
  }
  if (selectedEdgeId.value) {
    removeEdge(selectedEdgeId.value)
  } else if (selectedId.value) {
    if (!removeShape(selectedId.value)) {
      menu.value = undefined
      return
    }
  } else {
    return
  }
  selectedId.value = undefined
  selectedEdgeId.value = undefined
  menu.value = undefined
  notice.value = undefined
}

// Assignments (us-075-lane-assignments D6): the search, "Create new", "×" and the fields of the details panel

/** The entries of the context menu of the selected lane or pool: "Assign organizational unit" or "Set participant", and "Assign role". */
const assignEntries = computed<{ part: Part; label: string }[]>(() => {
  const shape = selectedShape.value
  const ids = organization.value?.ids
  if (!canEdit.value || !shape || !ids || menu.value?.edge) return []
  const element = notationElementOf(props.view, shape.metatypeId)
  const own = lanePart(shape)
  const entries: { part: Part; label: string }[] = []
  // replacing a saved organizational unit removes its connection, which needs entity:delete (design D6)
  const replaces = shownAssignments(savedOf(shape.id), assignmentEdits.value, shape.id, 'orgUnit').some((entry) => !entry.pending)
  if ((element === 'bpmn:Lane' || element === 'bpmn:Pool') && ids.orgUnit && ids.belongsTo && own !== 'orgUnit' && (!replaces || props.canDelete)) {
    entries.push({ part: 'orgUnit', label: element === 'bpmn:Pool' ? t('diagrams.assignments.setParticipant') : t('diagrams.assignments.assignOrgUnit') })
  }
  if (element === 'bpmn:Lane' && ids.role && ids.performsRole && own !== 'role') {
    entries.push({ part: 'role', label: t('diagrams.assignments.assignRole') })
  }
  // "Realized by…" of a data store (design D8 of us-083-bpmn-data-objects): needs the package type "Realized By"
  if (isStoreShape(shape) && ids.realizedBy) {
    entries.push({ part: 'realizer', label: t('diagrams.dataObjects.realizedByAction') })
  }
  return entries
})

/** The fields of the details panel for the selected task: "Required role", and "Responsible person" on a user task; a part that is unset gives no field. */
const assignmentFields = computed<AssignmentField[]>(() => {
  const shape = selectedShape.value
  const ids = organization.value?.ids
  if (!shape || !ids || shape.editing) return []
  const element = notationElementOf(props.view, shape.metatypeId)
  if (!element || !TASK_ELEMENTS.includes(element)) return []
  const shown = shownOf(shape)
  const fields: AssignmentField[] = []
  if (ids.role && ids.performsRole) {
    fields.push({ part: 'role', label: t('diagrams.assignments.requiredRole'), items: shown.filter((entry) => entry.part === 'role'), mayAdd: canEdit.value, removable, several: false })
  }
  if (element === 'bpmn:UserTask' && ids.person && ids.responsible) {
    fields.push({ part: 'person', label: t('diagrams.assignments.responsiblePerson'), items: shown.filter((entry) => entry.part === 'person'), mayAdd: canEdit.value, removable, several: severalPersons(shown) })
  }
  return fields
})

const assignTypes = computed(() => (assigning.value && assigning.value.part !== 'realizer' ? (organization.value?.types(assigning.value.part) ?? []) : []))
const assignedIds = computed(() => {
  const ask = assigning.value
  return ask ? shownAssignments(savedOf(ask.shapeId), assignmentEdits.value, ask.shapeId, ask.part).flatMap((entry) => (entry.entityId !== undefined ? [entry.entityId] : [])) : []
})

function openAssign(part: Part, shapeId = selectedId.value) {
  const shape = shapes.value.find((entry) => entry.id === shapeId)
  if (!canEdit.value || !shape || !organization.value) return
  const pool = notationElementOf(props.view, shape.metatypeId) === 'bpmn:Pool'
  const title =
    part === 'orgUnit'
      ? pool
        ? t('diagrams.assignments.setParticipant')
        : t('diagrams.assignments.assignOrgUnit')
      : part === 'role'
        ? t('diagrams.assignments.assignRole')
        : part === 'person'
          ? t('diagrams.assignments.addPerson')
          : t('diagrams.dataObjects.realizedByAction')
  assigning.value = { shapeId: shape.id, part, title }
  assignOpen.value = true
  menu.value = undefined
}

function assignmentNotice(block: 'connections' | 'entities' | 'removals'): void {
  notice.value = t(`diagrams.assignments.limit.${block}`)
}

function assignPicked(target: { entityId: number; name: string }) {
  const ask = assigning.value
  if (!ask || refusePending(target.entityId, target.name)) return
  const saved = savedOf(ask.shapeId)
  const replacing = ask.part === 'orgUnit'
  const block = assignmentBlock(assignmentEdits.value, heldCounts(), false)
  if (block) return assignmentNotice(block)
  const next = replacing ? replaceOrgUnit(assignmentEdits.value, saved, ask.shapeId, target) : addAssignment(assignmentEdits.value, saved, ask.shapeId, ask.part, target)
  if (next.removed.length > CANVAS_LIMITS.removedConnections) return assignmentNotice('removals')
  notice.value = undefined
  assignmentEdits.value = next
}

function assignCreated(created: { metatypeId: string; name: string }) {
  const ask = assigning.value
  if (!ask) return
  const saved = savedOf(ask.shapeId)
  const block = assignmentBlock(assignmentEdits.value, heldCounts(), true)
  if (block) return assignmentNotice(block)
  let next = assignmentEdits.value
  if (ask.part === 'orgUnit') {
    for (const shown of shownAssignments(saved, next, ask.shapeId, 'orgUnit')) next = removeAssignment(next, ask.shapeId, shown)
  }
  next = addCreated(next, saved, ask.shapeId, { part: ask.part, metatypeId: created.metatypeId, name: created.name })
  if (next.removed.length > CANVAS_LIMITS.removedConnections) return assignmentNotice('removals')
  notice.value = undefined
  assignmentEdits.value = next
}

function unassign(shapeId: string, assignment: ShownAssignment) {
  if (!canEdit.value) return
  if (!assignment.pending && removalBlocked(assignmentEdits.value)) return assignmentNotice('removals')
  assignmentEdits.value = removeAssignment(assignmentEdits.value, shapeId, assignment)
}

/**
 * A shape entered or left lanes and pools of organizational units and roles (design D8): it is assigned to the lanes it
 * entered and the assignments to the lanes it left are removed with the move. Returns false when the move needs
 * `entity:delete` for a saved assignment and the caller lacks it.
 */
function reconcileAssignments(ids: string[], before: Map<string, ReturnType<typeof lanesAbove>>): boolean {
  let next = assignmentEdits.value
  for (const id of ids) {
    const outcome = containmentChange(next, savedOf(id), id, before.get(id) ?? [], lanesAbove(id), props.canDelete === true)
    if ('blocked' in outcome) return false
    next = outcome.edits
  }
  if (next !== assignmentEdits.value) {
    if (next.removed.length > CANVAS_LIMITS.removedConnections || next.added.length + heldCounts().connections > CANVAS_LIMITS.newConnections) {
      assignmentNotice(next.removed.length > CANVAS_LIMITS.removedConnections ? 'removals' : 'connections')
      return false
    }
    assignmentEdits.value = next
  }
  return true
}

/** Whether removing the shapes from the diagram needs `entity:delete` for a saved assignment that a lane stands for, and the caller lacks it. */
function removalRefused(gone: Set<string>): boolean {
  if (props.canDelete === true) return false
  return [...gone].some((id) => {
    const left = lanesAbove(id).filter((lane) => !gone.has(lane.shapeId))
    return removalNeeded(savedOf(id), assignmentEdits.value, id, left)
  })
}

/** Only the edge or line goes: the connection stays in the repository, the hierarchy stays as it is. */
function removeEdge(id: string) {
  edges.value = edges.value.filter((edge) => edge.id !== id)
  lines.value = lines.value.filter((line) => line.id !== id)
  pruneEdits()
}

/** Removes a shape; the shapes nested in a container leave the diagram with it, so that is asked first. Returns whether it was removed. */
function removeShape(id: string): boolean {
  if (removalRefused(new Set([id, ...descendantsOf(shapes.value, id).map((shape) => shape.id)]))) {
    notice.value = t('diagrams.assignments.removalNeedsDelete')
    return false
  }
  const nestedCount = descendantsOf(shapes.value, id).length
  if (nestedCount > 0) {
    removeAsk.value = { ids: [id], name: shapes.value.find((shape) => shape.id === id)?.name ?? '', count: nestedCount }
    removeOpen.value = true
    return false
  }
  dropShape(id)
  return true
}

/** "Remove from diagram" of a conflict (design D5 of us-074-diagram-viewpoint-change): the removal of the canvas. */
function removeConflict(item: ConflictItem) {
  if (!canEdit.value) {
    return
  }
  if (item.kind === 'edge') {
    removeEdge(item.id)
  } else if (!removeShape(item.id)) {
    return
  }
  selectedId.value = undefined
  selectedEdgeId.value = undefined
  notice.value = undefined
}

/** "Remove all conflicts": every conflicting shape and edge; the allowed shapes nested in a conflicting container are asked about. */
function removeAllConflicts() {
  if (!canEdit.value) {
    return
  }
  const conflicting = shapes.value.filter(isConflict).map((shape) => shape.id)
  const gone = new Set(conflicting)
  conflicting.forEach((id) => descendantsOf(shapes.value, id).forEach((shape) => gone.add(shape.id)))
  const nested = gone.size - conflicting.length
  if (nested > 0) {
    removeAsk.value = { ids: conflicting, name: t('diagrams.viewpointChange.allName'), count: nested, all: true }
    removeOpen.value = true
    return
  }
  conflicting.forEach(dropShape)
  edges.value.filter(isConflict).forEach((edge) => removeEdge(edge.id))
  selectedId.value = undefined
  selectedEdgeId.value = undefined
  notice.value = undefined
}

function selectConflict(item: ConflictItem) {
  // the person needs the panel to see the conflict: a collapsed panel expands (design D7)
  if (inFrame.value) revealProperties()
  if (item.kind === 'shape') {
    selectShape(item.id)
  } else {
    selectEdge(item.id)
  }
}

/** The viewpoint of the diagram was changed (and saved at once): the page reads the view of the new viewpoint. */
function viewpointChanged(next: DiagramView) {
  emit('saved', next)
}

function dragStop(event: NodeDragEvent) {
  snapToGrid.value = false
  const gesture = ownDrag.value
  if (gesture?.cancelled) {
    // the drag was cancelled: the shape returns to its confirmed place and nothing is sent
    ownDrag.value = undefined
    setNodes(nodes.value)
    return
  }
  const shape = shapes.value.find((entry) => entry.id === event.node.id)
  if (!shape) {
    ownDrag.value = undefined
    if (gesture) props.presence?.dragEnded()
    return
  }
  // the canvas names the position of a nested shape relative to its container; the computed one is absolute
  // px cannot hold the grid exactly: the drop is snapped in pt (design D3)
  const x = limitPosition(snap(pxToPt(event.node.computedPosition.x)))
  const y = limitPosition(snap(pxToPt(event.node.computedPosition.y)))
  if (gesture?.sent) {
    const box = drawnShapes(shapes.value).find((entry) => entry.id === shape.id)
    if (box) props.presence?.dragMoved([{ id: shape.id, x, y, width: box.width, height: box.height }], true)
  }
  settle(x !== shape.x || y !== shape.y ? moveTree(shapes.value, shape.id, round(x - shape.x), round(y - shape.y)) : shapes.value, shape.id)
  if (gesture) finishGesture()
}

function round(value: number): number {
  return Math.round(value * 100) / 100
}

/**
 * A shape was dropped: the shape whose box holds its center is its container (none outside every shape; a collapsed
 * sub-process counts with its drawn box of 90 x 60 pt). A new container asks "New parent?" when the setting asks and the
 * entity has another parent; where the center stays in the container the shape had, that container grows to hold the
 * shape. A lane is put among the lanes of its container, which restacks them without a question (design D1 of
 * us-074-bpmn-pools-and-lanes). `list` is the shapes with the move applied; the result is set once, stacked.
 */
function settle(list: CanvasShape[], id: string) {
  const original = shapes.value
  const subtree = [id, ...descendantsOf(list, id).map((entry) => entry.id)]
  const before = new Map(subtree.map((shapeId) => [shapeId, lanesAbove(shapeId, list)]))
  settleShape(list, id)
  if (!reconcileAssignments(subtree, before)) {
    // moving out of a lane removes its assignment, which the caller may not: the move is undone
    parentOpen.value = false
    parentAsk.value = undefined
    shapes.value = original
    if (!notice.value) notice.value = t('diagrams.assignments.moveNeedsDelete')
  }
}

function settleShape(list: CanvasShape[], id: string) {
  const shape = list.find((entry) => entry.id === id)
  if (!shape || shape.editing) {
    commit(list)
    return
  }
  const own = new Set([id, ...descendantsOf(list, id).map((entry) => entry.id)])
  const size = shape.collapsed ? COLLAPSED_SIZE : shape
  const center = { x: shape.x + size.width / 2, y: shape.y + size.height / 2 }
  if (isLaneShape(shape)) {
    const drop = laneDrop(list, id, center, mappings.value, droppable(list))
    if (drop.container && drop.index !== undefined) {
      const same = drop.container.id === shape.parentShapeId
      if (!same && nestBlock(list, id, drop.container.id) === 'depth') {
        notice.value = t('diagrams.nesting.tooDeep', { count: CANVAS_LIMITS.nesting })
        commit(list)
        return
      }
      notice.value = undefined
      commit(placeLane(list, id, drop.container.id, drop.index, mappings.value))
      if (!same) askParent(id, shapes.value.find((entry) => entry.id === drop.container!.id))
      return
    }
  }
  const container = containerAt(list, center, own, droppable(list))
  if ((container?.id ?? undefined) === shape.parentShapeId) {
    commit(list)
    return
  }
  const block = container ? nestBlock(list, id, container.id) : undefined
  if (block === 'depth') {
    notice.value = t('diagrams.nesting.tooDeep', { count: CANVAS_LIMITS.nesting })
    commit(list)
    return
  }
  notice.value = undefined
  commit(nestShape(list, id, container?.id))
  askParent(id, container ? shapes.value.find((entry) => entry.id === container.id) : undefined)
}

/** Collapses or expands a sub-process (design D3): an unsaved change; a selection inside it moves to the sub-process. */
function toggleCollapsed(id: string) {
  if (!canEdit.value) {
    return
  }
  const next = shapes.value.map((shape) => (shape.id === id ? { ...shape, collapsed: shape.collapsed ? undefined : true, error: undefined } : shape))
  const hidden = hiddenShapes(next)
  if (selectedId.value && hidden.has(selectedId.value)) {
    selectedId.value = id
  }
  if (selectedEdgeId.value) {
    const edge = edges.value.find((entry) => entry.id === selectedEdgeId.value)
    if (edge && (hidden.has(edge.sourceShapeId) || hidden.has(edge.targetShapeId))) selectedEdgeId.value = undefined
  }
  commit(next)
  menu.value = undefined
}

/** Switches the pool between horizontal and vertical lanes (design D5): an unsaved change. */
function switchOrientation(id: string, vertical: boolean) {
  if (!canEdit.value) {
    return
  }
  commit(setOrientation(shapes.value, id, vertical, mappings.value))
  menu.value = undefined
}

/**
 * "Insert lane" before or after a lane (design D6): a new element of the lane's type, a sibling in the same container, with
 * the default extent of the viewpoint along the lanes; its name is entered next and the lanes are stacked.
 */
function insertLane(id: string, side: 'before' | 'after') {
  const lane = shapes.value.find((shape) => shape.id === id)
  const container = lane?.parentShapeId ? shapes.value.find((shape) => shape.id === lane.parentShapeId) : undefined
  const role = laneRoles(shapes.value, mappings.value).get(id)
  if (!canEdit.value || !lane || !container || role?.role !== 'lane' || !room(true)) {
    return
  }
  const size = defaultSize(props.view, lane.metatypeId)
  const fresh = placeNew(props.view, lane.metatypeId, { x: lane.x, y: lane.y })
  const target = parentOfShape(lanePart(container) ? parentContainer(shapes.value, container.id, lanePart) : container)
  const position = lanesIn(shapes.value, mappings.value, container.id).findIndex((entry) => entry.id === id)
  const sized: CanvasShape = {
    ...fresh,
    width: role.vertical ? size.height : size.width,
    height: size.height,
    newEntity: {
      ...fresh.newEntity!,
      parentEntityId: target && 'entityId' in target ? target.entityId : undefined,
      parentNewEntityKey: target && 'key' in target ? target.key : undefined,
    },
  }
  commit(placeLane([...shapes.value, sized], sized.id, container.id, position + (side === 'after' ? 1 : 0), mappings.value))
  reconcileAssignments([sized.id], new Map([[sized.id, []]]))
  selectShape(sized.id)
}

/** The question "New parent?" (US-135): only when the setting asks and the new container's entity is not the parent. */
function askParent(id: string, container: CanvasShape | undefined) {
  if (refusePending(container?.entityId)) return
  const shape = shapes.value.find((entry) => entry.id === id)
  // the parent of an imported entity is locked: the question is not asked (design D7 of us-108-sbb-governance-protection)
  if (!shape || !props.view.askNewParent || (shape.entityId === undefined && !shape.newEntity) || shape.imported) {
    return
  }
  // a data object or data store keeps its entity parent where it lies (design D4 of us-083-bpmn-data-objects): no question
  if (isDataShape(shape)) {
    return
  }
  // a lane of an organizational unit or role is an assignment, not a parent (design D8): no question
  if (container && lanePart(container)) {
    return
  }
  const target = parentOfShape(container)
  if (sameParent(effectiveParent(shape, parents.value), target)) {
    return
  }
  parentAsk.value = { shapeId: id, target, parentName: container?.name }
  parentOpen.value = true
}

/** "Yes": the parent of the entity changes with the next save; the version is the one the editor read. */
function parentConfirmed() {
  const ask = parentAsk.value
  parentOpen.value = false
  parentAsk.value = undefined
  const shape = shapes.value.find((entry) => entry.id === ask?.shapeId)
  if (!ask || !shape) {
    return
  }
  if (shape.newEntity) {
    const target = ask.target
    update(shape.id, (entry) => ({
      ...entry,
      newEntity: {
        ...entry.newEntity!,
        parentEntityId: target && 'entityId' in target ? target.entityId : undefined,
        parentNewEntityKey: target && 'key' in target ? target.key : undefined,
      },
    }))
    return
  }
  const entityId = shape.entityId!
  // the operation names no version (the last writer wins); the request keeps the field for the entity versions of the contract
  const version = edits.value[entityId]?.version ?? parents.value[entityId]?.version ?? 0
  const original: ParentTarget = shape.parentEntityId ? { entityId: shape.parentEntityId } : null
  const { [entityId]: _previous, ...rest } = parents.value
  // the parent of the view again: nothing to save
  parents.value = sameParent(ask.target, original) ? rest : { ...rest, [entityId]: { version, parent: ask.target } }
}

function parentDeclined() {
  parentOpen.value = false
  parentAsk.value = undefined
}

function select(event: NodeMouseEvent) {
  if (linkingNote.value) {
    const note = linkingNote.value
    linkingNote.value = undefined
    void sendNotes([{ kind: 'note.link', target: note, shapeId: event.node.id } as unknown as WireOperation])
    return
  }
  if (commentMode.value) {
    const box = presenceBounds(event.node.id)
    commentAt({ kind: 'shape', targetId: event.node.id, x: box ? box.x + box.width : 0, y: box?.y ?? 0 })
    return
  }
  selectShape(event.node.id)
  menu.value = undefined
}

function contextMenu(event: NodeMouseEvent) {
  if (!props.interactive) return
  // the menu opens for readers too: "Show details" and "Show lineage" need no write permission (us-066-lineage-view D2)
  if (!(event.event instanceof MouseEvent)) {
    return
  }
  event.event.preventDefault()
  selectShape(event.node.id)
  menu.value = { x: event.event.clientX, y: event.event.clientY, edge: false }
}

function edgeMenu(id: string, event: MouseEvent) {
  if (!props.interactive) return
  selectEdge(id)
  const at = toFlow(event.clientX, event.clientY)
  menu.value = { x: event.clientX, y: event.clientY, edge: true, at: { x: at.x / ptToPx(1), y: at.y / ptToPx(1) } }
}

function focusIn(event: FocusEvent) {
  if (!selectable.value) return
  const id = (event.target as HTMLElement | null)?.closest<HTMLElement>('.vue-flow__node')?.dataset.id
  if (id) {
    selectShape(id)
  }
}

/** The entity or connection that "Show details" opens: the selected shape or edge, when it is saved. */
const menuEntityId = computed(() => selectedShape.value?.entityId ?? selectedEdge.value?.connectionId)

/** The element that opened the menu, so that the focus returns to it when the modal closes. */
function menuOpener(): HTMLElement | null {
  const target = selectedShape.value ? `shape-${selectedShape.value.id}` : selectedEdge.value ? `edge-hit-${selectedEdge.value.id}` : undefined
  return target ? (surface.value?.querySelector<HTMLElement>(`[data-testid="${target}"]`) ?? null) : null
}

function showDetails() {
  const shape = selectedShape.value
  const edge = selectedEdge.value
  const opener = menuOpener()
  menu.value = undefined
  if (shape?.entityId !== undefined) {
    entityDetails.open({ entityId: shape.entityId, name: shape.name }, { opener })
  } else if (edge?.connectionId !== undefined) {
    entityDetails.open({ entityId: edge.connectionId, name: edgeLabel(edge, shapes.value), connection: true }, { opener })
  }
}

function showLineage() {
  const entityId = selectedShape.value?.entityId
  menu.value = undefined
  if (entityId !== undefined) void router.push({ path: '/lineage', query: { start: String(entityId) } })
}

/** The panel of the n-connections opens on the indicator of an edge (US-067). */
function closeNPanel() {
  if (inFrame.value) surface.value?.focus()
  else nPanel.value = undefined
}

function openNPanel(id: string) {
  if (!selectable.value) return
  selectEdge(id)
  nPanel.value = id
  panelOpen.value = false
  if (inFrame.value) revealProperties()
}

function nAdd(entry: Omit<AddedNConnection, 'key'>) {
  const next = addNConnection(nEdits.value, entry)
  if (next) nEdits.value = next
  else notice.value = t('diagrams.nConnections.limit', { count: 500 })
}

function nRemove(entry: RemovedNConnection) {
  const next = removeNConnection(nEdits.value, entry)
  if (next) nEdits.value = next
  else notice.value = t('diagrams.nConnections.limit', { count: 500 })
}

const nPanelEdge = computed(() => (nPanel.value !== undefined && selectedEdgeId.value === nPanel.value ? edges.value.find((edge) => edge.id === nPanel.value) : undefined))
watch(selectedEdgeId, (id) => {
  if (id !== nPanel.value) nPanel.value = undefined
})
// the changes of an edge that left the layout are dropped
const edgeConnectionIds = computed(() => new Set(edges.value.flatMap((edge) => (edge.connectionId !== undefined ? [edge.connectionId] : []))))
watch(edgeConnectionIds, (ids) => {
  nEdits.value = pruneNConnections(nEdits.value, ids)
})

/** Whether the grid can be shown: with the stencil list, that is for persons who may edit (design D2). */
const gridAvailable = computed(() => stencilsShown.value)
const gridShown = computed(() => gridAvailable.value && gridPrefs.shown)
function toggleGrid() {
  setGridShown(!gridPrefs.shown)
}

/** Whether the key goes to a field: an input, a text area, a selection list or an editable element. */
function typesText(target: EventTarget | null): boolean {
  if (!(target instanceof HTMLElement)) return false
  return target instanceof HTMLInputElement || target instanceof HTMLTextAreaElement || target instanceof HTMLSelectElement || target.isContentEditable || target.closest('[contenteditable]:not([contenteditable="false"])') !== null
}

function keydown(event: KeyboardEvent) {
  if (props.reader && event.key === 'Enter' && event.target instanceof Element && event.target.closest('.vue-flow__node, [data-testid^="edge-hit-"]')) {
    event.preventDefault()
    openSelected()
    return
  }
  if (!props.interactive) return
  if (event.key === 'Escape' && (linkingNote.value || commentMode.value)) {
    linkingNote.value = undefined
    commentMode.value = false
    return
  }
  // G shows or hides the grid, but not while text is typed or with a modifier of another shortcut (US-121, design D2)
  if (event.key.toLowerCase() === 'g' && !event.ctrlKey && !event.altKey && !event.metaKey && gridAvailable.value && !typesText(event.target)) {
    event.preventDefault()
    if (!event.repeat) toggleGrid()
    return
  }
  // Shift+F10 and the context menu key open the menu of the selected shape or edge at the element (us-066-lineage-view D2)
  if ((event.key === 'ContextMenu' || (event.shiftKey && event.key === 'F10')) && (selectedId.value || selectedEdgeId.value)) {
    event.preventDefault()
    const box = (event.target instanceof Element ? event.target : (surface.value as HTMLElement)).getBoundingClientRect()
    menu.value = { x: box.left, y: box.bottom, edge: selectedId.value === undefined }
    return
  }
  if (event.key === 'Escape') {
    menu.value = undefined
    // in the properties panel Escape on the canvas leaves the panel as it is
    if (!inFrame.value) panelOpen.value = false
  }
  if (event.key === 'Delete' && event.ctrlKey && props.canDelete && (selectedId.value || selectedEdgeId.value) && !(event.target instanceof HTMLInputElement)) {
    event.preventDefault()
    startRepositoryDelete()
    return
  }
  if (!canEdit.value || (!selectedId.value && !selectedEdgeId.value) || event.target instanceof HTMLInputElement) {
    return
  }
  const arrow = event.key === 'ArrowLeft' || event.key === 'ArrowRight' || event.key === 'ArrowUp' || event.key === 'ArrowDown' ? event.key : undefined
  const selected = selectedId.value ? shapes.value.find((shape) => shape.id === selectedId.value) : undefined
  if (arrow && selected) {
    event.preventDefault()
    // a lane within its container is not moved: stacking would put it back (design D1)
    if (bpmn.value && laneRoles(shapes.value, mappings.value).get(selected.id)?.role === 'lane') {
      return
    }
    // to the next grid line, with Shift to the next stronger one (US-121, design D4)
    const { dx, dy } = nextLineMove(selected, arrow, event.shiftKey)
    commit(growContainers(moveTree(shapes.value, selected.id, dx, dy)))
  } else if (event.key === 'Delete') {
    event.preventDefault()
    removeSelected()
  }
}

/** Only a stencil of the list of this canvas is taken: its drag carries the ID of the canvas, so that the diagram on the other side of the work area refuses it. */
function dragOver(event: DragEvent) {
  if (canEdit.value && stencilsShown.value && event.dataTransfer?.types.includes(STENCIL_TYPE)) {
    event.preventDefault()
    event.dataTransfer.dropEffect = 'move'
  }
}

function drop(event: DragEvent) {
  const metatypeId = event.dataTransfer?.getData(STENCIL_TYPE)
  if (!canEdit.value || !stencilsShown.value || !metatypeId) {
    return
  }
  event.preventDefault()
  const point = screenToFlowCoordinate({ x: event.clientX, y: event.clientY })
  openPopup(metatypeId, { x: pxToPt(point.x), y: pxToPt(point.y) })
}

/** A field of the entity or connection of the selected shape or edge was changed in the details panel. */
function changed(change: FieldChange, version: number) {
  const shape = selectedShape.value
  const edge = selectedEdge.value
  if (!canEdit.value || (!shape && !edge)) {
    return
  }
  const entityId = shape ? shape.entityId : edge?.connectionId
  const key = shape ? shape.newEntity?.key : edge?.newConnection?.key
  fieldErrors.value = new Map([...fieldErrors.value].filter(([name]) => !name.startsWith(`${entityId ?? key}|`)))
  if (entityId === undefined) {
    if (shape) update(shape.id, (entry) => applyNewEntityEdit(entry, change))
    else if (edge) updateEdge(edge.id, (entry) => applyNewConnectionEdit(entry, change))
    return
  }
  if (change.value !== undefined && editBlocked(edits.value, entityId)) {
    notice.value = t('diagrams.details.tooManyChanges', { count: CANVAS_LIMITS.entityUpdates })
    return
  }
  notice.value = undefined
  edits.value = applyEdit(edits.value, entityId, version, change)
  // a text is sent when the typing pauses, not with every key
  schedule(TYPING_PAUSE_MS)
  if (change.field === 'name') {
    // the shapes and edges of the entity show the name entered, and the saved one again when it is back
    const name =
      change.value ?? saved.value.find((entry) => entry.entityId === entityId)?.name ?? savedEdges.value.find((entry) => entry.connectionId === entityId)?.name ?? shape?.name ?? edge?.name ?? ''
    shapes.value = shapes.value.map((entry) => (entry.entityId === entityId ? { ...entry, name } : entry))
    edges.value = edges.value.map((entry) => (entry.connectionId === entityId ? { ...entry, name } : entry))
  }
}

/** The panel read an entity or connection: the shapes and edges show its name and which mandatory values it misses. */
function loaded(details: DiagramEntityDetails | undefined) {
  if (!details) {
    return
  }
  const refresh = (entry: CanvasShape): CanvasShape =>
    entry.entityId === details.id && !edits.value[details.id]
      ? { ...entry, name: details.name, missingMandatory: [...details.missingMandatory] }
      : entry
  const refreshEdge = (entry: CanvasEdge): CanvasEdge =>
    entry.connectionId === details.id && !edits.value[details.id]
      ? { ...entry, name: details.name, missingMandatory: [...details.missingMandatory] }
      : entry
  descriptions.value = { ...descriptions.value, [details.id]: details.description }
  shapes.value = shapes.value.map(refresh)
  saved.value = saved.value.map(refresh)
  edges.value = edges.value.map(refreshEdge)
  savedEdges.value = savedEdges.value.map(refreshEdge)
}

// ---- operations through the session (design D2, D9, D11, D13 of us-162-diagram-co-editing) ----
// The canvas keeps its editing model. After a gesture, the candidate layout (what the old save wrote) is compared with the state the
// server confirmed (`saved`), and the difference is sent as operations: nothing but "what changed" is written, so concurrent
// changes of other attributes stay. The server's `applied` of the others is merged into both the shown and the confirmed state.

const undoStack = createUndoStack()
const undoCount = ref(0)
const inflight = ref(false)
/** the targets of changes that were not saved because the connection was lost (AC10) */
const lostNames = ref<string[]>([])
/** pending inputs of incomplete entities: by entity ID or new entity key, the required values missing and the fields with an input */
const incomplete = ref<Record<string, { missing: string[]; fields: string[] }>>({})
const liveVersion = ref(props.version)
/** the person could edit and can not any more (design D10): the canvas says so */
const lostWrite = ref(false)
watch(
  () => props.presence?.state.canEdit,
  (can, was) => {
    if (can === false && was === true) {
      lostWrite.value = true
      cancelGesture()
    }
    if (can === true) lostWrite.value = false
  },
)
// the pop-up closes when it cannot be used any more: write access withdrawn, a comparison, the diagram deleted, a viewpoint without the type
watch([stencilsShown, lostWrite, () => props.presence?.state.status], () => {
  const status = props.presence?.state.status
  if (popup.value && (!stencilsShown.value || lostWrite.value || status === 'withdrawn' || status === 'deleted')) closePopup('none')
})
watch(
  () => props.view.viewpoint.allowedMetatypes,
  () => {
    if (popup.value && !popupType.value) {
      closePopup('none')
      notice.value = t('diagrams.stencils.typeGone')
    }
  },
)

let attempted = ''
/** the layouts submitted so far, for the specs */
const sentLog: DiagramViewWrite[] = []
/** Centres the canvas on a box in pt (the comparison of a state, US-166, design D6 of us-166-diagram-checkpoints). */
function centreOn(box: { x: number; y: number; width: number; height: number }) {
  void setCenter((box.x + box.width / 2) * PX_PER_PT, (box.y + box.height / 2) * PX_PER_PT, { zoom: viewport.value.zoom, duration: reducedMotion.value ? 0 : 200 })
}

// ---- the jump from the log (US-172, design D8 of us-172-message-log) ----
// A shape or an edge of the entity counts as drawn when it is not hidden in a collapsed sub-process (selecting it would expand the
// sub-process for everyone); a comparing canvas (not interactive) is not registered as drawing anything.
const shapesOfEntity = (entityId: number) => shapes.value.filter((shape) => shape.entityId === entityId && !hiddenIds.value.has(shape.id))
const edgeOfEntity = (entityId: number) => visibleEdges.value.find((edge) => edge.connectionId === entityId)

function drawsEntity(entityId: number): boolean {
  if (!props.interactive || props.panelsInProperties !== true) return false
  return shapesOfEntity(entityId).length > 0 || edgeOfEntity(entityId) !== undefined
}

/** Selects the first shape of the entity, else its edge, and moves it into view; the box of an edge is the box of its path. */
function showEntity(entityId: number): boolean {
  if (!drawsEntity(entityId)) return false
  const shape = shapesOfEntity(entityId)[0]
  if (shape) {
    selectShape(shape.id)
    centreOn(shape)
    return true
  }
  const edge = edgeOfEntity(entityId)
  const route = edge ? edgeRoute(edge, drawnShapes(shownShapes.value)) : undefined
  if (!edge || !route) return false
  selectEdge(edge.id)
  centreOn(routeBounds(route))
  return true
}

let unregisterCanvas: (() => void) | undefined
onMounted(() => {
  unregisterCanvas = registerCanvas({ id: flowId, inView: () => pageInView.value && props.interactive, active: () => pageActive.value, draws: drawsEntity, show: showEntity })
})
onBeforeUnmount(() => unregisterCanvas?.())
// `ownsPanels`: whether the properties panel shows this canvas, so that its page does not leave the session in the background (US-173, design D7)
defineExpose({ sentRequests: () => sentLog, centreOn, ownsPanels: () => ownsSelection(flowId) })
let again = false
let typing: ReturnType<typeof setTimeout> | undefined

const submitFn = computed(() => (canEdit.value ? props.presence?.submit : undefined))
const connected = computed(() => props.presence?.state.status === 'live')

function currentRequest(): DiagramViewWrite {
  return writeRequest(shapes.value, edits.value, edges.value, lines.value, parents.value, assignmentEdits.value, organization.value?.ids ?? {}, nEdits.value)
}

/** The confirmed state as the request that would write it. */
function confirmedRequest(): DiagramViewWrite {
  return writeRequest(saved.value, {}, savedEdges.value, savedLines.value, {}, NO_ASSIGNMENT_EDITS, {}, NO_N_EDITS)
}

/** The request without the inputs of incomplete entities: those stay on the page until the last required value is filled. */
function candidate(): DiagramViewWrite {
  return heldBack(currentRequest(), incomplete.value)
}

function heldBack(request: DiagramViewWrite, pending: Record<string, { missing: string[]; fields: string[] }>): DiagramViewWrite {
  const keys = new Set(Object.entries(pending).filter(([, entry]) => entry.missing.length > 0).map(([key]) => key))
  if (keys.size === 0) return request
  const held = new Set(request.shapes.filter((shape) => shape.newEntityKey && keys.has(shape.newEntityKey)).map((shape) => shape.id))
  let grown = true
  while (grown) {
    grown = false
    for (const shape of request.shapes) {
      if (!held.has(shape.id) && shape.parentShapeId && held.has(shape.parentShapeId)) {
        held.add(shape.id)
        grown = true
      }
    }
  }
  const heldConnections = new Set(
    (request.newConnections ?? [])
      .filter((c) => keys.has(c.key) || (c.sourceShapeId && held.has(c.sourceShapeId)) || (c.targetNewEntityKey && keys.has(c.targetNewEntityKey)))
      .map((c) => c.key),
  )
  return {
    ...request,
    shapes: request.shapes.filter((shape) => !held.has(shape.id)),
    newEntities: (request.newEntities ?? []).filter((entity) => !keys.has(entity.key) && !(entity.parentNewEntityKey && keys.has(entity.parentNewEntityKey))),
    edges: (request.edges ?? []).filter((edge) => !held.has(edge.sourceShapeId) && !held.has(edge.targetShapeId) && !(edge.newConnectionKey && heldConnections.has(edge.newConnectionKey))),
    newConnections: (request.newConnections ?? []).filter((c) => !heldConnections.has(c.key)),
    hierarchyLines: (request.hierarchyLines ?? []).filter((line) => !held.has(line.parentShapeId) && !held.has(line.childShapeId)),
    entityUpdates: (request.entityUpdates ?? []).filter((update) => !keys.has(String(update.entityId))),
    parentChanges: (request.parentChanges ?? []).filter((change) => !(change.parentNewEntityKey && keys.has(change.parentNewEntityKey))),
  }
}

/** The number of inputs held back and their names ("Process: Name, Owner"), for the leave dialog. */
const pendingInputs = computed(() => {
  const entries: string[] = []
  for (const [key, entry] of Object.entries(incomplete.value)) {
    if (entry.missing.length === 0 || entry.fields.length === 0) continue
    const shape = shapes.value.find((item) => String(item.entityId ?? item.newEntity?.key) === key)
    const edge = edges.value.find((item) => String(item.connectionId ?? item.newConnection?.key) === key)
    const name = shape?.name || edge?.name
    if (name === undefined && !shape && !edge) continue
    entries.push(...entry.fields.map((field) => `${name || t('diagrams.collab.unnamed')}: ${field}`))
  }
  return entries
})
watch(pendingInputs, (entries) => emit('pending', entries.length, entries), { immediate: true })

function completeness(owner: string, missing: string[], fields: string[]) {
  const before = incomplete.value[owner]
  if (before && before.missing.join('|') === missing.join('|') && before.fields.join('|') === fields.join('|')) return
  const { [owner]: _removed, ...rest } = incomplete.value
  incomplete.value = missing.length === 0 && fields.length === 0 ? rest : { ...rest, [owner]: { missing, fields } }
}

function schedule(delay = 0) {
  if (typing) clearTimeout(typing)
  if (delay === 0) {
    typing = undefined
    void flush()
    return
  }
  typing = setTimeout(() => {
    typing = undefined
    void flush()
  }, delay)
}

/** The values larger than a frame are uploaded and sent as `valueRef`: first those over 16,384 bytes, then the largest until the message fits. */
async function withUploads(ops: WireOperation[]): Promise<WireOperation[]> {
  const list = ops.map((op) => ({ ...(op as unknown as Record<string, unknown>) }))
  const frame = () => utf8Bytes(JSON.stringify({ type: 'ops', clientSeq: 1, ops: list }))
  const values = list
    .filter((op) => op.kind === 'entity.set' && typeof op.value === 'string' && String(op.attribute).startsWith('value:') && /^[0-9]+$/.test(String(op.target)))
    .sort((a, b) => utf8Bytes(String(b.value)) - utf8Bytes(String(a.value)))
  for (const op of values) {
    const text = String(op.value)
    if (utf8Bytes(text) <= INLINE_VALUE_BYTES && frame() <= MAX_FRAME_BYTES) break
    const outcome = await uploadCollaborationValue(props.view.diagram.id, Number(op.target), String(op.attribute).slice('value:'.length), text, props.fetchFn)
    if (!outcome.ok) throw new Error(String(outcome.rejection.status))
    delete op.value
    op.valueRef = outcome.value.token
  }
  return list as unknown as WireOperation[]
}

async function flush() {
  if (offline.active.value) {
    // without a connection the changes are counted and kept on the device instead of being sent (US-164, design D1)
    await nextTick()
    offline.gesture()
    finishDrop()
    return
  }
  const submit = submitFn.value
  if (!submit || offline.blocksLive.value) {
    finishDrop()
    return
  }
  if (inflight.value) {
    again = true
    return
  }
  await nextTick()
  // a second flush may have started while this one waited: it takes the changes of both
  if (inflight.value) {
    again = true
    return
  }
  const next = candidate()
  // a drop that has been made by now is part of this candidate: its end follows the operations of this flush
  const covers = dropPending
  const key = JSON.stringify(next)
  if (key === attempted) {
    if (covers) finishDrop()
    return
  }
  let ops = operationsBetween(confirmedRequest(), next)
  if (ops.length === 0) {
    attempted = key
    if (covers) finishDrop()
    return
  }
  inflight.value = true
  failure.value = undefined
  rejected.value = false
  sentLog.push(next)
  const sent = { shapes: shapes.value, edges: edges.value, lines: lines.value, edits: edits.value, parents: parents.value, assignments: assignmentEdits.value, n: nEdits.value }
  const created: Record<string, number> = {}
  // what a gesture removes is kept with its undo entry, so that the undo can bring it back while offline (US-164, design D9)
  const confirmedBefore = { shapes: saved.value, edges: savedEdges.value, lines: savedLines.value }
  try {
    ops = await withUploads(ops)
    let first = true
    for (const batch of inBatches(ops)) {
      const answer = submit(batch)
      // the operations of a drop are on their way: the others show the drop until the `applied` of it, so the end follows now (D1)
      if (covers) finishDrop()
      const result = await answer
      if (!result.ok) {
        if (!first) emit('reload')
        refused(result, batch, next)
        return
      }
      first = false
      Object.assign(created, result.created)
      liveVersion.value = result.diagramVersion
      const gone = (kind: string) => new Set(batch.filter((op) => (op as unknown as { kind: string }).kind === kind).map((op) => String((op as unknown as { target: string }).target)))
      const [goneShapes, goneEdges, goneLines] = [gone('shape.remove'), gone('edge.remove'), gone('line.remove')]
      const removed = goneShapes.size + goneEdges.size + goneLines.size === 0 ? undefined : { shapes: confirmedBefore.shapes.filter((shape) => goneShapes.has(shape.id)), edges: confirmedBefore.edges.filter((edge) => goneEdges.has(edge.id)), lines: confirmedBefore.lines.filter((line) => goneLines.has(line.id)) }
      undoStack.record(batch, result, removed)
      undoCount.value = undoStack.size()
    }
    accepted(next, key, sent, created)
  } catch {
    failure.value = t('diagrams.collab.uploadFailed')
    attempted = key
  } finally {
    inflight.value = false
    if (again) {
      again = false
      schedule()
    } else if (covers) {
      finishDrop()
    }
  }
}

/** The server confirmed the candidate: it is the new baseline, the entities created get their IDs, the sent edits are done. */
function accepted(next: DiagramViewWrite, key: string, sent: { shapes: CanvasShape[]; edges: CanvasEdge[]; lines: CanvasLine[]; edits: EntityEdits; parents: ParentChanges; assignments: AssignmentEdits; n: NConnectionEdits }, created: Record<string, number>) {
  attempted = key
  blockedByConflicts.value = false
  const shapeIds = new Set(next.shapes.map((shape) => shape.id))
  const edgeIds = new Set((next.edges ?? []).map((edge) => edge.id))
  const lineIds = new Set((next.hierarchyLines ?? []).map((line) => line.id))
  const bind = (shape: CanvasShape): CanvasShape => {
    const id = shape.newEntity ? created[shape.newEntity.key] : undefined
    return id === undefined ? shape : { ...shape, entityId: id, newEntity: undefined, error: undefined }
  }
  const bindEdge = (edge: CanvasEdge): CanvasEdge => {
    const id = edge.newConnection ? created[edge.newConnection.key] : undefined
    return id === undefined ? edge : { ...edge, connectionId: id, newConnection: undefined, error: undefined }
  }
  // a parent chosen while the entity was being created is sent as a parent change of the numbered entity
  const lateParents: ParentChanges = {}
  for (const shape of shapes.value) {
    const id = shape.newEntity ? created[shape.newEntity.key] : undefined
    const was = sent.shapes.find((entry) => entry.id === shape.id)?.newEntity
    if (id === undefined || !shape.newEntity || !was) continue
    if (shape.newEntity.parentEntityId !== was.parentEntityId || shape.newEntity.parentNewEntityKey !== was.parentNewEntityKey) {
      const key = shape.newEntity.parentNewEntityKey
      const parent: ParentTarget = shape.newEntity.parentEntityId !== undefined ? { entityId: shape.newEntity.parentEntityId } : key && created[key] !== undefined ? { entityId: created[key]! } : null
      lateParents[id] = { version: 1, parent }
    }
  }
  const moved = new Map((next.parentChanges ?? []).map((change) => [change.entityId, change.parentEntityId ?? null]))
  const reparent = (shape: CanvasShape): CanvasShape => (shape.entityId !== undefined && moved.has(shape.entityId) ? { ...shape, parentEntityId: moved.get(shape.entityId) } : shape)
  saved.value = sent.shapes.filter((shape) => shapeIds.has(shape.id)).map(bind).map(reparent)
  savedEdges.value = sent.edges.filter((edge) => edgeIds.has(edge.id)).map(bindEdge)
  savedLines.value = sent.lines.filter((line) => lineIds.has(line.id))
  shapes.value = shapes.value.map(bind).map(reparent)
  edges.value = edges.value.map(bindEdge)
  const updated = new Set((next.entityUpdates ?? []).map((update) => update.entityId))
  let cleared = false
  const keptEdits = { ...edits.value }
  for (const id of updated) {
    if (edits.value[id] === sent.edits[id]) {
      delete keptEdits[id]
      cleared = true
    }
  }
  edits.value = keptEdits
  const keptParents = { ...parents.value }
  for (const change of next.parentChanges ?? []) {
    if (parents.value[change.entityId] === sent.parents[change.entityId]) delete keptParents[change.entityId]
  }
  parents.value = { ...keptParents, ...lateParents }
  if ((assignmentEdits.value === sent.assignments && assignmentsEdited(sent.assignments)) || (nEdits.value === sent.n && nConnectionsEdited(sent.n))) {
    // an assignment or n-connection has new connection IDs: they come with a background read of the view (D5)
    ownRefresh = { assignments: sent.assignments, n: sent.n }
    requestRead()
  }
  if (Object.keys(created).length > 0 || cleared) reloadToken.value += 1
  // a drawn connection can be the one an entity lacked (US-069, design D6 of us-069-capture-entity-in-catalog)
  if ((next.newConnections ?? []).length > 0 && shapes.value.some((shape) => shape.missingMandatory.length > 0)) requestRead()
}

const REJECT_KEYS = new Set(['forbidden', 'deleted', 'duplicate', 'rate-limited', 'undo-superseded', 'not-undoable', 'entity-version-conflict', 'entity-blocked', 'diagram-conflicts', 'value-ref-invalid', 'limit', 'internal'])

/** The target of a rejected operation: the shape (or edge) it names, for the mark. */
function markRejected(result: Extract<SubmitResult, { ok: false }>, batch: WireOperation[]) {
  const op = (result.index !== null ? batch[result.index] : undefined) as unknown as Record<string, unknown> | undefined
  const target = result.target ?? (op?.target as string | undefined)
  const entityId = op?.kind?.toString().startsWith('entity.') ? Number(op.target) : undefined
  const shapeId = op?.kind?.toString().startsWith('shape.') ? target : undefined
  shapes.value = shapes.value.map((shape) =>
    (target !== undefined && shape.id === target) || (shapeId !== undefined && shape.id === shapeId) || (entityId !== undefined && shape.entityId === entityId) || (target !== undefined && shape.newEntity?.key === target)
      ? { ...shape, error: result.message }
      : shape,
  )
  edges.value = edges.value.map((edge) => (target !== undefined && (edge.id === target || edge.newConnection?.key === target) ? { ...edge, error: result.message } : edge))
}

/** A message was refused: the changes revert locally (as the rejected marks always did) and the reason is shown. */
function refused(result: Extract<SubmitResult, { ok: false }>, batch: WireOperation[], next: DiagramViewWrite) {
  if (result.code === 'connection-lost') {
    // an editor keeps the changes: they are counted and merged on reconnect (US-164)
    if (props.presence?.state.offlineEditing) {
      attempted = ''
      return
    }
    lostNames.value = [...new Set(batch.map((op) => String((op as unknown as Record<string, unknown>).target)).map((target) => shapes.value.find((shape) => shape.id === target || String(shape.entityId) === target)?.name ?? target))]
    attempted = ''
    return
  }
  if (result.code === 'diagram-conflicts') {
    // the layout still holds shapes or edges of a type the viewpoint does not allow: the one named is marked, the list opens
    flagged.value = new Set([...flagged.value, ...(result.target ? [result.target] : [])])
    blockedByConflicts.value = true
    attempted = JSON.stringify(next)
    return
  }
  if (result.code === 'invalid') {
    // an input the server does not accept (a value outside the limits): the marks stay at the target and the input is kept
    markRejected(result, batch)
    rejected.value = true
    // the person needs the field of the shown subject: a collapsed panel expands (design D7)
    if (inFrame.value && panelsShown.value && (selectedShape.value ?? selectedEdge.value)?.error) revealProperties()
    attempted = JSON.stringify(next)
    return
  }
  const reason = REJECT_KEYS.has(result.code) ? t(`diagrams.collab.reject.${result.code}`, { person: result.person ?? '' }) : t('diagrams.canvas.saveFailed')
  const names = new Set<string>()
  for (const shape of shapes.value) if (shape.error) names.add(shape.name)
  failure.value = reason
  markRejected(result, batch)
  // the changes revert: a flush that waited meanwhile has nothing left to send
  again = false
  window.setTimeout(() => {
    if (!inflight.value) revertLocal()
  }, 0)
  attempted = ''
}

/** Back to the confirmed state: the unconfirmed changes are dropped. */
function revertLocal() {
  const marked = new Map(shapes.value.filter((shape) => shape.error).map((shape) => [shape.id, shape.error]))
  shapes.value = saved.value.map((shape) => ({ ...shape, error: marked.get(shape.id) }))
  edges.value = savedEdges.value.map((edge) => ({ ...edge }))
  lines.value = savedLines.value.map((line) => ({ ...line }))
  edits.value = {}
  parents.value = {}
  assignmentEdits.value = NO_ASSIGNMENT_EDITS
  nEdits.value = NO_N_EDITS
  incomplete.value = {}
  reloadToken.value += 1
}

// ---- sticky notes and comment threads (US-165) ----

/**
 * Whether notes can be changed now: the person may edit, and either the session is open or the canvas is kept offline, where the changes
 * are counted and replayed per note after the reconnect (US-165, design D1).
 */
const notesEditable = computed(() => canEdit.value && (offline.active.value ? mayKeepOffline.value : connected.value))

/** Sends operations on notes as one gesture; what the server accepted is applied to the notes and kept for undo. Offline they are kept. */
async function sendNotes(ops: WireOperation[]): Promise<boolean> {
  if (offline.active.value) return keepNotes(ops)
  const submit = props.presence?.submit
  if (!submit || !notesEditable.value || inflight.value || offline.blocksLive.value) return false
  inflight.value = true
  failure.value = undefined
  notice.value = undefined
  try {
    const result = await submit(ops)
    if (result.ok) {
      liveVersion.value = result.diagramVersion
      undoStack.record(ops, result, undefined, (id) => shapes.value.some((shape) => shape.id === id))
      undoCount.value = undoStack.size()
      for (const op of ops) {
        notes.value = applyOperation(notes.value, op as unknown as Record<string, unknown>)
        savedNotes.value = applyOperation(savedNotes.value, op as unknown as Record<string, unknown>)
      }
      return true
    }
    if (result.code !== 'connection-lost') {
      failure.value = REJECT_KEYS.has(result.code) ? t(`diagrams.collab.reject.${result.code}`, { person: result.person ?? '' }) : t('diagrams.notes.failed')
    }
    return false
  } finally {
    inflight.value = false
  }
}

/** Offline: the operations change the shown notes only; the replay sends them as one group per note (design D1, D4). */
function keepNotes(ops: WireOperation[]): boolean {
  if (!notesEditable.value) return false
  failure.value = undefined
  notice.value = undefined
  for (const op of ops) notes.value = applyOperation(notes.value, op as unknown as Record<string, unknown>)
  offline.gesture()
  return true
}

function noteAdd() {
  const width = surface.value?.clientWidth ?? 0
  const height = surface.value?.clientHeight ?? 0
  const scale = PX_PER_PT * viewport.value.zoom
  const x = Math.round(((width / 2 - viewport.value.x) / scale - NOTE_DEFAULT_SIZE.width / 2) * 100) / 100
  const y = Math.round(((height / 2 - viewport.value.y) / scale - NOTE_DEFAULT_SIZE.height / 2) * 100) / 100
  const limit = NOTE_LIMITS.position
  void sendNotes([addOperation(crypto.randomUUID(), t('diagrams.notes.newText'), { x: Math.max(-limit, Math.min(limit, x)), y: Math.max(-limit, Math.min(limit, y)), ...NOTE_DEFAULT_SIZE })])
}

const noteChange = (id: string, patch: Record<string, unknown>) => void sendNotes([{ kind: 'note.set', target: id, ...patch } as unknown as WireOperation])
const noteRemove = (id: string) => void sendNotes([{ kind: 'note.remove', target: id } as unknown as WireOperation])
const noteUnlink = (id: string, shapeId: string) => void sendNotes([{ kind: 'note.unlink', target: id, shapeId } as unknown as WireOperation])

/** The middle between the centres of the end shapes of an edge, in pt. */
function edgePlace(edgeId: string): { x: number; y: number } | undefined {
  const edge = edges.value.find((entry) => entry.id === edgeId)
  const source = edge && presenceBounds(edge.sourceShapeId)
  const target = edge && presenceBounds(edge.targetShapeId)
  if (!source || !target) return undefined
  return { x: Math.round(((source.x + source.width / 2 + target.x + target.width / 2) / 2) * 100) / 100, y: Math.round(((source.y + source.height / 2 + target.y + target.height / 2) / 2) * 100) / 100 }
}

/** Where the marker of a thread is drawn: at its shape or edge while it is on the canvas, else at the stored position. */
function threadPlace(thread: ThreadSummary): { x: number; y: number } | undefined {
  if (thread.detached || !thread.anchor.targetId) return undefined
  if (thread.anchor.kind === 'shape') {
    const box = presenceBounds(thread.anchor.targetId)
    return box ? { x: box.x + box.width, y: box.y } : undefined
  }
  return edgePlace(thread.anchor.targetId)
}

function commentAt(anchor: ThreadAnchor) {
  commentMode.value = false
  emit('comment-at', anchor)
}

function paneClick(event: MouseEvent) {
  if (commentMode.value) {
    const point = screenToFlowCoordinate({ x: event.clientX, y: event.clientY })
    commentAt({ kind: 'position', x: Math.max(-NOTE_LIMITS.position, Math.min(NOTE_LIMITS.position, pxToPt(point.x))), y: Math.max(-NOTE_LIMITS.position, Math.min(NOTE_LIMITS.position, pxToPt(point.y))) })
    return
  }
  if (linkingNote.value) {
    linkingNote.value = undefined
    return
  }
  selectShape(undefined)
}

/** "Undo": the inverse of the last own gesture is sent as one batch (design D9). */
async function undo() {
  const submit = submitFn.value
  const entry = undoStack.peek()
  if (entry && (entry.blocked || entry.offline || offline.active.value)) return undoOffline(entry)
  if (!submit || !entry || inflight.value) return
  inflight.value = true
  notice.value = undefined
  failure.value = undefined
  try {
    const result = await submit(entry.inverse)
    undoStack.drop()
    undoCount.value = undoStack.size()
    if (result.ok) {
      liveVersion.value = result.diagramVersion
      reloadToken.value += 1
    } else if (result.code === 'undo-superseded' || result.code === 'not-undoable' || result.code === 'entity-blocked') {
      notice.value = t('diagrams.collab.notUndone', { person: result.person ?? t('diagrams.collab.someone') })
    } else if (result.code !== 'connection-lost') {
      failure.value = REJECT_KEYS.has(result.code) ? t(`diagrams.collab.reject.${result.code}`, { person: result.person ?? '' }) : t('diagrams.canvas.saveFailed')
    }
  } finally {
    inflight.value = false
    if (again) {
      again = false
      schedule()
    }
  }
}

/**
 * "Undo" while offline (US-164, design D9): an offline entry restores the shown state before its gesture; a confirmed entry applies its
 * inverse to the shown state; a creation undone is kept as `entity.delete` with `undoOf`; a deletion from the repository stays not undoable.
 */
function undoOffline(entry: UndoEntry) {
  notice.value = undefined
  failure.value = undefined
  const drop = () => {
    undoStack.drop()
    undoCount.value = undoStack.size()
  }
  if (entry.blocked) {
    drop()
    notice.value = t('diagrams.collab.reject.not-undoable')
    return
  }
  const before = offline.snapshot()
  let next: ShownState
  if (entry.offline) {
    next = entry.offline
  } else {
    const result = applyInverse(before, entry)
    if (!result.ok) {
      drop()
      notice.value = t('diagrams.collab.reject.not-undoable')
      return
    }
    next = { ...result.state, kept: result.kept ? [...before.kept, result.kept] : before.kept }
  }
  offline.restoreSnapshot(next)
  if (!offline.changed(false)) {
    // the undo would pass the limit of 5,000: nothing changes and the entry stays
    offline.restoreSnapshot(before)
    notice.value = t('diagrams.offline.limit', { limit: MAX_KEPT_OPERATIONS })
    return
  }
  drop()
}

/** Ctrl+Z / Cmd+Z undoes the last own gesture; in a text field the key stays with the field. */
function undoKey(event: KeyboardEvent) {
  // with two canvases side by side only the one of the active side undoes
  if (!pageInView.value || !pageActive.value) return
  if (event.key.toLowerCase() !== 'z' || !(event.ctrlKey || event.metaKey) || event.shiftKey || event.altKey) return
  const target = event.target
  if (target instanceof HTMLElement && (target.isContentEditable || ['INPUT', 'TEXTAREA', 'SELECT'].includes(target.tagName))) return
  if (!props.interactive || !canEdit.value) return
  event.preventDefault()
  void undo()
}

const undoTitle = computed(() => t(/Mac|iPhone|iPad/.test(navigator.platform) ? 'diagrams.collab.undoTitleMac' : 'diagrams.collab.undoTitle'))

/** The attributes of a shape that `shape.set` writes. */
const SHAPE_ATTRIBUTES = ['x', 'y', 'width', 'height', 'parentShapeId', 'collapsed', 'orientation'] as const

function outline(shapeId: string, author: AppliedOperation['author']) {
  const colour = props.presence?.state.participants.find((participant) => participant.participantId === author.participantId)?.colour ?? 1
  outlines.value = { ...outlines.value, [shapeId]: colour }
  setTimeout(() => {
    const { [shapeId]: _gone, ...rest } = outlines.value
    outlines.value = rest
  }, 1500)
}

/** The element is gone because another person removed it: an own drag of it ends without an operation, and the canvas says who (D4). */
function removedRemotely(shapeIds: Set<string>, author: AppliedOperation['author']) {
  const gesture = ownDrag.value
  if (!gesture || !shapeIds.has(gesture.id)) return
  cancelGesture()
  notice.value = t('diagrams.collab.removedElement', { person: author.displayName })
}

/**
 * A change of another participant (or the echo of an undo): merged into the confirmed state, and into the shown state where nothing
 * differs. `scope` limits a replay of buffered changes to the elements a background read brought (D5).
 */
function appliedOperation(operation: AppliedOperation, scope?: ReadScope) {
  // while the replay runs the changes of others wait until the view is read (US-164, design D4)
  if (!scope && offline.buffering(operation)) return
  if (!scope) liveVersion.value = operation.diagramVersion
  const own = operation.author.participantId !== null && operation.author.participantId === props.presence?.state.participants[0]?.participantId
  const op = operation.op as Record<string, unknown>
  if (own && op.undoOf === undefined) return
  if (!scope && reading.active()) buffered.push(operation)
  const target = String(op.target)
  if (!scope && touchesNotes(op)) {
    notes.value = applyOperation(notes.value, op)
    savedNotes.value = applyOperation(savedNotes.value, op)
  }
  const inScope = (kind: 'shape' | 'edge' | 'line' | 'entity', id: string | number) => !scope || scope[kind].has(String(id))
  switch (op.kind) {
    case 'shape.set': {
      if (!inScope('shape', target)) return
      const apply = (list: CanvasShape[], keep: boolean) =>
        list.map((shape) => {
          if (shape.id !== target) return shape
          const next: Record<string, unknown> = { ...shape }
          for (const attribute of SHAPE_ATTRIBUTES) {
            if (!(attribute in op)) continue
            const baseline = saved.value.find((entry) => entry.id === target)?.[attribute]
            if (keep && (shape as unknown as Record<string, unknown>)[attribute] !== baseline) continue
            const value = op[attribute]
            next[attribute] = value === null ? undefined : value
          }
          return next as unknown as CanvasShape
        })
      // during an own drag of the shape (or its container) only the confirmed state changes: the shape stays under the pointer (D4)
      if (!ownDrag.value?.ids.has(target)) shapes.value = apply(shapes.value, true)
      saved.value = apply(saved.value, false)
      outline(target, operation.author)
      return
    }
    case 'shape.remove':
      if (!inScope('shape', target)) return
      removedRemotely(new Set([target]), operation.author)
      shapes.value = shapes.value.filter((shape) => shape.id !== target)
      saved.value = saved.value.filter((shape) => shape.id !== target)
      edges.value = edges.value.filter((edge) => edge.sourceShapeId !== target && edge.targetShapeId !== target)
      savedEdges.value = savedEdges.value.filter((edge) => edge.sourceShapeId !== target && edge.targetShapeId !== target)
      if (selectedId.value === target) selectedId.value = undefined
      return
    case 'edge.remove':
      if (!inScope('edge', target)) return
      edges.value = edges.value.filter((edge) => edge.id !== target)
      savedEdges.value = savedEdges.value.filter((edge) => edge.id !== target)
      return
    case 'edge.set': {
      if (!inScope('edge', target)) return
      // only the attributes the operation names change (design D1 of us-122-connection-routing)
      const change: Partial<Pick<CanvasEdge, 'points' | 'routing'>> = {}
      if (Array.isArray(op.points)) change.points = op.points as { x: number; y: number }[]
      if (op.routing === 'straight' || op.routing === 'curved' || op.routing === 'orthogonal') change.routing = op.routing
      const apply = (list: CanvasEdge[]) => list.map((edge) => (edge.id === target ? { ...edge, ...change } : edge))
      edges.value = apply(edges.value)
      savedEdges.value = apply(savedEdges.value)
      return
    }
    case 'line.remove':
      if (!inScope('line', target)) return
      lines.value = lines.value.filter((line) => line.id !== target)
      savedLines.value = savedLines.value.filter((line) => line.id !== target)
      return
    case 'line.add': {
      if (!inScope('line', target) || typeof op.parentShapeId !== 'string' || typeof op.childShapeId !== 'string') return
      const line: CanvasLine = { id: target, parentShapeId: op.parentShapeId, childShapeId: op.childShapeId }
      if (!lines.value.some((entry) => entry.id === target)) lines.value = [...lines.value, line]
      if (!savedLines.value.some((entry) => entry.id === target)) savedLines.value = [...savedLines.value, line]
      return
    }
    case 'entity.parent': {
      const entityId = Number(target)
      if (typeof op.parentNewEntityKey === 'string') {
        // the new parent is an entity created in the same message: its display data comes with a read
        requestRead()
        return
      }
      if (!inScope('entity', entityId)) return
      const parent = typeof op.parentEntityId === 'number' ? op.parentEntityId : null
      const apply = (list: CanvasShape[], keep: boolean) =>
        list.map((shape) => (shape.entityId === entityId && !(keep && parents.value[entityId]) ? { ...shape, parentEntityId: parent } : shape))
      shapes.value = apply(shapes.value, true)
      saved.value = apply(saved.value, false)
      return
    }
    case 'entity.delete': {
      if (!Array.isArray(op.deleted)) return
      const ids = (op.deleted as unknown[]).filter((id): id is number => typeof id === 'number' && inScope('entity', id))
      if (ids.length > 0) repositoryDeleted(ids, operation.author)
      return
    }
    case 'entity.set':
      if (op.attribute === 'name' && typeof op.value === 'string') {
        const entityId = Number(target)
        const rename = <T extends { entityId?: number; connectionId?: number; name: string }>(list: T[]) =>
          list.map((entry) => ((entry.entityId ?? entry.connectionId) === entityId && edits.value[entityId]?.name === undefined ? { ...entry, name: op.value as string } : entry))
        shapes.value = rename(shapes.value)
        saved.value = rename(saved.value)
        edges.value = rename(edges.value)
        savedEdges.value = rename(savedEdges.value)
      }
      reloadToken.value += 1
      return
    case 'shape.add':
      // a shape the canvas shows already (a read brought it) needs no read
      if (scope || shapes.value.some((shape) => shape.id === target) || saved.value.some((shape) => shape.id === target)) return
      requestRead()
      return
    case 'edge.add':
      if (scope || edges.value.some((edge) => edge.id === target) || savedEdges.value.some((edge) => edge.id === target)) return
      requestRead()
      return
    default:
      // an entity or connection that appears, or a kind this canvas does not merge: the display data comes with a background read
      if (!scope) requestRead()
  }
}

// ---- the background read (design D5 of us-163-live-shape-movement) ----
// An element that appears needs display data the operation does not carry. The first such `applied` schedules one read of the view 250 ms
// later; those that come before it joins it, one after its start schedules the next. The canvas keeps what it shows and takes the new
// elements and the display data; the `applied` messages from the scheduling to the merge are replayed on the new elements. The session
// keeps its position: nothing is skipped and no `resync` follows.

/** The IDs of what a read brought, as the scope of the replay of buffered changes. */
interface ReadScope {
  shape: Set<string>
  edge: Set<string>
  line: Set<string>
  entity: Set<string>
}

const READ_DELAY_MS = 250
const buffered: AppliedOperation[] = []
let readTimer: ReturnType<typeof setTimeout> | undefined
let readRunning = false
let readQueued = false
/** the assignments and n-connections the last own message sent: their new connection IDs come with the next read */
let ownRefresh: { assignments: AssignmentEdits; n: NConnectionEdits } | undefined
const reading = { active: () => readTimer !== undefined || readRunning || readQueued }

function requestRead() {
  if (readTimer !== undefined) return
  readTimer = setTimeout(startRead, READ_DELAY_MS)
}

function startRead() {
  readTimer = undefined
  if (readRunning) {
    readQueued = true
    return
  }
  void backgroundRead()
}

async function backgroundRead() {
  readRunning = true
  try {
    const read = await fetchDiagramView(props.view.diagram.id, props.fetchFn)
    if (!read) throw new Error('no view')
    mergeRead(read)
  } catch {
    // the canvas cannot be brought up to date this way: the page reads the view again
    buffered.length = 0
    emit('reload')
  } finally {
    readRunning = false
    if (readQueued) {
      readQueued = false
      startRead()
    } else if (readTimer === undefined) {
      buffered.length = 0
    }
  }
}

/** Shapes parents first: a shape the read brought may be the container of one the canvas shows. */
function parentsFirst(list: CanvasShape[]): CanvasShape[] {
  const byId = new Map(list.map((shape) => [shape.id, shape]))
  const done = new Set<string>()
  const out: CanvasShape[] = []
  const place = (shape: CanvasShape, depth = 0) => {
    if (done.has(shape.id)) return
    done.add(shape.id)
    const parent = shape.parentShapeId ? byId.get(shape.parentShapeId) : undefined
    if (parent && depth < CANVAS_LIMITS.nesting + 1) place(parent, depth + 1)
    out.push(shape)
  }
  list.forEach((shape) => place(shape))
  return out
}

const SHAPE_DISPLAY = ['name', 'metatypeId', 'childCount', 'missingMandatory', 'conflict', 'imported', 'collection'] as const
const EDGE_DISPLAY = ['name', 'metatypeId', 'missingMandatory', 'conflict', 'imported'] as const

/**
 * Takes the new shapes, edges and lines from the read and the display data of the shown ones where no own unconfirmed change
 * stands. Geometry, parent and points stay as they are: their `applied` has reached the canvas.
 */
function mergeRead(read: DiagramView) {
  const sameValue = (a: unknown, b: unknown) => JSON.stringify(a) === JSON.stringify(b)
  const readShapes = isBpmnView(read) ? layoutLanes(read.shapes.map(fromView), read.viewpoint.effectiveMappings) : read.shapes.map(fromView)
  const readEdges = read.edges.map(fromViewEdge)
  const readLines = read.hierarchyLines.map(fromViewLine)
  const shapeKnown = new Set([...shapes.value, ...saved.value].map((shape) => shape.id))
  const edgeKnown = new Set([...edges.value, ...savedEdges.value].map((edge) => edge.id))
  const lineKnown = new Set([...lines.value, ...savedLines.value].map((line) => line.id))
  const freshShapes = readShapes.filter((shape) => !shapeKnown.has(shape.id))
  const reachable = new Set([...shapeKnown, ...freshShapes.map((shape) => shape.id)])
  const freshEdges = readEdges.filter((edge) => !edgeKnown.has(edge.id) && reachable.has(edge.sourceShapeId) && reachable.has(edge.targetShapeId))
  const freshLines = readLines.filter((line) => !lineKnown.has(line.id) && reachable.has(line.parentShapeId) && reachable.has(line.childShapeId))

  // the display data of what the canvas shows; an own unconfirmed change of the same field stays
  const byShape = new Map(readShapes.map((shape) => [shape.id, shape]))
  const refreshShapes = (list: CanvasShape[], confirmed?: CanvasShape[]) =>
    list.map((shape) => {
      const fresh = byShape.get(shape.id)
      if (!fresh || shape.entityId === undefined || edits.value[shape.entityId] !== undefined) return shape
      const base = confirmed?.find((entry) => entry.id === shape.id)
      const next = { ...shape } as Record<string, unknown>
      for (const field of SHAPE_DISPLAY) {
        if (confirmed && base && !sameValue(base[field], shape[field])) continue
        if (fresh[field] === undefined) delete next[field]
        else next[field] = fresh[field]
      }
      return next as unknown as CanvasShape
    })
  const byEdge = new Map(readEdges.map((edge) => [edge.id, edge]))
  const nOwn = (edge: CanvasEdge) => nEdits.value.added.some((entry) => entry.edgeConnectionId === edge.connectionId) || nEdits.value.removed.some((entry) => entry.edgeConnectionId === edge.connectionId)
  const refreshEdges = (list: CanvasEdge[], confirmed?: CanvasEdge[]) =>
    list.map((edge) => {
      const fresh = byEdge.get(edge.id)
      if (!fresh || edge.connectionId === undefined || edits.value[edge.connectionId] !== undefined) return edge
      const base = confirmed?.find((entry) => entry.id === edge.id)
      const next = { ...edge } as Record<string, unknown>
      for (const field of EDGE_DISPLAY) {
        if (confirmed && base && !sameValue(base[field], edge[field])) continue
        if (fresh[field] === undefined) delete next[field]
        else next[field] = fresh[field]
      }
      if (!nOwn(edge) || (ownRefresh && nEdits.value === ownRefresh.n)) {
        if (fresh.nConnections === undefined) delete next.nConnections
        else next.nConnections = fresh.nConnections
      }
      return next as unknown as CanvasEdge
    })

  const arrange = (list: CanvasShape[]) => parentsFirst(isBpmnView(read) ? layoutLanes(list, read.viewpoint.effectiveMappings) : list)
  const confirmedShapes = saved.value
  const confirmedEdges = savedEdges.value
  shapes.value = arrange([...refreshShapes(shapes.value, confirmedShapes), ...freshShapes])
  saved.value = arrange([...refreshShapes(saved.value), ...freshShapes])
  edges.value = [...refreshEdges(edges.value, confirmedEdges), ...freshEdges]
  savedEdges.value = [...refreshEdges(savedEdges.value), ...freshEdges]
  lines.value = [...lines.value, ...freshLines]
  savedLines.value = [...savedLines.value, ...freshLines]

  // the assignments of the shapes: the saved ones come from the read, where no own change of the shape is open
  const resetAssignments = ownRefresh !== undefined && assignmentEdits.value === ownRefresh.assignments
  if (resetAssignments) assignmentEdits.value = NO_ASSIGNMENT_EDITS
  const assignments = new Map(savedByShape.value)
  for (const [id, list] of assignmentsOf(read)) {
    if (resetAssignments || !hasPendingAssignments(assignmentEdits.value, id)) assignments.set(id, list)
  }
  savedByShape.value = assignments
  if (ownRefresh !== undefined && nEdits.value === ownRefresh.n) nEdits.value = NO_N_EDITS
  ownRefresh = undefined
  if (read.diagram.version > liveVersion.value) liveVersion.value = read.diagram.version

  // what happened after the read (a later change or removal of a new element) is applied to the new elements
  const scope: ReadScope = {
    shape: new Set(freshShapes.map((shape) => shape.id)),
    edge: new Set(freshEdges.map((edge) => edge.id)),
    line: new Set(freshLines.map((line) => line.id)),
    entity: new Set([...freshShapes.flatMap((shape) => (shape.entityId === undefined ? [] : [String(shape.entityId)])), ...freshEdges.flatMap((edge) => (edge.connectionId === undefined ? [] : [String(edge.connectionId)]))]),
  }
  const after = buffered.filter((operation) => operation.serverSeq > read.operationSeq)
  buffered.splice(0, buffered.length, ...(readTimer !== undefined || readQueued ? after : []))
  const replay = ['shape.set', 'shape.remove', 'edge.set', 'edge.remove', 'line.remove', 'entity.parent', 'entity.delete', 'entity.set']
  for (const operation of after) {
    if (replay.includes(String(operation.op.kind))) appliedOperation(operation, scope)
  }
}

/** A restore was applied (US-166, design D5 of us-166-diagram-checkpoints): nothing made before it can be undone, and the view is read again. */
function restoredByOthers() {
  undoStack.clear()
  undoStack.recordBlocked()
  undoCount.value = undoStack.size()
  resynced()
}

function resynced() {
  // after an offline phase the replay brings the canvas up to date; it does not read the view over the page (US-164, design D4)
  if (offline.onResync()) return
  emit('reload')
}

function removeConfirmed() {
  const ask = removeAsk.value
  removeOpen.value = false
  removeAsk.value = undefined
  if (!ask) {
    return
  }
  ask.ids.forEach(dropShape)
  if (ask.all) {
    edges.value.filter(isConflict).forEach((edge) => removeEdge(edge.id))
  }
  selectedId.value = undefined
  selectedEdgeId.value = undefined
  notice.value = undefined
}

function closeMenu() {
  menu.value = undefined
}

function zoom(action: () => Promise<unknown>) {
  void action().catch(() => undefined)
}

onMounted(() => document.addEventListener('click', closeMenu))
onMounted(() => document.addEventListener('keydown', undoKey))
onMounted(() => {
  document.addEventListener('keydown', gestureKey)
  window.addEventListener('blur', cancelGesture)
  // reduced motion: remote geometry is shown without a transition (AC8)
  const query = typeof window.matchMedia === 'function' ? window.matchMedia('(prefers-reduced-motion: reduce)') : undefined
  reducedMotion.value = query?.matches === true
  query?.addEventListener?.('change', motionChanged)
  motionQuery = query
})
onMounted(() => {
  if (props.presence?.handlers) {
    props.presence.handlers.applied = appliedOperation
    props.presence.handlers.resync = resynced
    props.presence.handlers.restored = restoredByOthers
  }
  // the changes kept on the device by an earlier page or tab (US-164 AC5)
  if (props.interactive && props.presence && mayKeepOffline.value) void offline.open()
})
let motionQuery: MediaQueryList | undefined
function motionChanged(event: MediaQueryListEvent) {
  reducedMotion.value = event.matches
}
onBeforeUnmount(() => {
  document.removeEventListener('keydown', undoKey)
  document.removeEventListener('keydown', gestureKey)
  window.removeEventListener('blur', cancelGesture)
  motionQuery?.removeEventListener?.('change', motionChanged)
  clearTimeout(readTimer)
  dragTimers.forEach((entry) => clearTimeout(entry.timer))
  dragTimers.clear()
  if (typing) clearTimeout(typing)
  if (props.presence?.handlers) {
    props.presence.handlers.applied = undefined
    props.presence.handlers.resync = undefined
    props.presence.handlers.restored = undefined
  }
})
// every change of the candidate is sent; after a lost connection the view is read again and the lost changes are named
watch(
  () => (submitFn.value ? JSON.stringify(candidate()) : ''),
  () => {
    if (!typing) schedule()
  },
  { flush: 'post' },
)
watch(connected, (live) => {
  if (live && offline.holding.value) void offline.whenLive()
  else if (live && lostNames.value.length > 0) emit('reload')
})
watch(
  () => props.presence?.state.status,
  (status) => {
    if (status === 'withdrawn' || status === 'deleted') void offline.accessEnded(status)
  },
)
onMounted(() => {
  // the width of list and canvas and the size of the surface, for the layout of the list and the place of the pop-up
  if (typeof ResizeObserver === 'undefined') return
  const measure = (entries: ResizeObserverEntry[]) => {
    for (const entry of entries) {
      const { width, height } = entry.contentRect
      if (width <= 0) continue
      if (entry.target === stage.value) stageWidth.value = width
      else surfaceSize.value = { width, height }
    }
  }
  sizes = new ResizeObserver(measure)
  if (stage.value) sizes.observe(stage.value)
  if (surface.value) sizes.observe(surface.value)
})
let sizes: ResizeObserver | undefined
onMounted(async () => {
  // the organization model of the instance: without it (or in a diagram of another notation) no assignment is offered
  if (!props.interactive || !bpmn.value) return
  try {
    const [model, metatypes] = await Promise.all([fetchOrganizationModel(props.fetchFn), fetchMetatypes(props.fetchFn)])
    organization.value = organizationContext(model, metatypes)
  } catch {
    organization.value = undefined
  }
})
onBeforeUnmount(() => {
  sizes?.disconnect()
  document.removeEventListener('click', closeMenu)
  // leaving the page: the selection becomes the entity of the shape, or the diagram
  releaseCanvas(flowId)
})

/** The panel was closed with Escape: beside the canvas it closes, in the properties panel the focus returns to the canvas. */
function closePanel() {
  if (inFrame.value) surface.value?.focus()
  else panelOpen.value = false
}

/** "Details" of the menu: shows the panel of the selection, expanding a collapsed properties panel. */
function showPanel() {
  if (inFrame.value) {
    // the panel of the n-connections has no close button there: "Details" leads back to the entity
    nPanel.value = undefined
    revealProperties()
  }
  panelOpen.value = true
  publishSubject()
}
</script>

<template>
  <div class="flex flex-col gap-3" data-testid="diagram-canvas">
    <div class="flex flex-wrap items-center gap-2" role="toolbar" :aria-label="t('diagrams.canvas.toolbar')">
      <template v-if="canEdit">
        <UButton data-testid="canvas-add-existing" size="xs" color="neutral" variant="outline" icon="i-lucide-search" :label="t('diagrams.canvas.addExisting')" @click="adding = true" />
        <UButton data-testid="canvas-add-connected" size="xs" color="neutral" variant="outline" icon="i-lucide-git-commit-horizontal" :disabled="!selectedShape || selectedShape.editing" :label="t('diagrams.canvas.addConnected')" @click="openConnected" />
        <UButton data-testid="canvas-remove" size="xs" color="neutral" variant="outline" icon="i-lucide-square-minus" :disabled="!selectedId && !selectedEdgeId" :label="t('diagrams.canvas.remove')" @click="removeSelected" />
        <div v-if="selectedEdge" role="group" class="flex items-center gap-1" :aria-label="t('diagrams.routing.group')" data-testid="canvas-routing">
          <UButton
            v-for="entry in ROUTINGS"
            :key="entry.routing"
            :data-testid="`canvas-routing-${entry.routing}`"
            size="xs"
            color="neutral"
            :variant="selectedEdge.routing === entry.routing ? 'solid' : 'outline'"
            :icon="entry.icon"
            :aria-pressed="selectedEdge.routing === entry.routing"
            :label="t(`diagrams.routing.${entry.routing}`)"
            @click="setRouting(entry.routing)"
          />
        </div>
        <UButton
          data-testid="canvas-change-viewpoint"
          size="xs"
          color="neutral"
          variant="outline"
          icon="i-lucide-replace"
          :disabled="dirty"
          :aria-describedby="dirty ? `${flowId}-viewpoint-hint` : undefined"
          :label="t('diagrams.viewpointChange.action')"
          @click="changeOpen = true"
        />
        <span v-if="dirty" :id="`${flowId}-viewpoint-hint`" class="text-xs text-muted" data-testid="canvas-change-viewpoint-hint">{{ t('diagrams.viewpointChange.saveFirst') }}</span>
      </template>
      <div class="ms-auto flex flex-wrap items-center gap-2">
        <UButton
          v-if="flowWarnings.size > 0"
          data-testid="canvas-bpmn-warnings"
          size="xs"
          color="warning"
          variant="subtle"
          icon="i-lucide-triangle-alert"
          :label="t('diagrams.bpmn.warnings', flowWarnings.size)"
          @click="selectFirstWarning"
        />
        <UBadge v-if="offline.merging.value" data-testid="canvas-merging" color="info" variant="subtle" role="status" :label="t('diagrams.offline.merging', { count: offline.mergingCount.value }, offline.mergingCount.value)" />
        <template v-else-if="offline.active.value">
          <UBadge data-testid="canvas-offline" color="warning" variant="subtle" role="status" :label="offlineLabel" />
          <UButton v-if="offline.sessionEnded.value" data-testid="canvas-login-again" size="xs" color="neutral" variant="outline" icon="i-lucide-log-in" :label="t('diagrams.offline.loginAgain')" @click="loginAgain" />
        </template>
        <UBadge v-else-if="presence && presence.state.status === 'reconnecting'" data-testid="canvas-reconnecting" color="warning" variant="subtle" role="status" :label="t('diagrams.collab.reconnecting')" />
        <UBadge v-else-if="!canEdit" data-testid="canvas-read-only" color="neutral" variant="subtle" :label="t('diagrams.canvas.readOnly')" />
        <UButton
          v-if="gridAvailable"
          data-testid="canvas-grid-toggle"
          size="xs"
          color="neutral"
          :variant="gridShown ? 'solid' : 'outline'"
          icon="i-lucide-grid-3x3"
          :aria-pressed="gridShown"
          :title="t('diagrams.canvas.gridTitle')"
          :label="t('diagrams.canvas.grid')"
          @click="toggleGrid"
        />
        <UButton size="xs" color="neutral" variant="ghost" icon="i-lucide-zoom-in" :aria-label="t('diagrams.canvas.zoomIn')" data-testid="canvas-zoom-in" @click="zoom(zoomIn)" />
        <UButton size="xs" color="neutral" variant="ghost" icon="i-lucide-zoom-out" :aria-label="t('diagrams.canvas.zoomOut')" data-testid="canvas-zoom-out" @click="zoom(zoomOut)" />
        <UButton size="xs" color="neutral" variant="ghost" icon="i-lucide-maximize" :aria-label="t('diagrams.canvas.fitView')" data-testid="canvas-fit-view" @click="zoom(fitView)" />
        <UButton v-if="interactive && notesEditable" data-testid="canvas-add-note" size="xs" color="neutral" variant="outline" icon="i-lucide-sticky-note" :disabled="inflight || notes.length >= NOTE_LIMITS.notes" :label="t('diagrams.notes.add')" @click="noteAdd" />
        <UButton v-if="interactive && threads" data-testid="canvas-comment" size="xs" color="neutral" :variant="commentMode ? 'solid' : 'outline'" icon="i-lucide-message-square-plus" :aria-pressed="commentMode" :label="t('diagrams.threads.comment')" @click="commentMode = !commentMode" />
        <UButton
          v-if="canEdit"
          data-testid="canvas-undo"
          size="sm"
          color="neutral"
          variant="outline"
          icon="i-lucide-undo-2"
          :title="undoTitle"
          :disabled="undoCount === 0 || inflight"
          :label="t('diagrams.collab.undo')"
          @click="undo"
        />
      </div>
    </div>

    <UAlert v-if="linkingNote" data-testid="canvas-note-linking" color="info" variant="subtle" role="status" :description="t('diagrams.notes.linking')" />
    <UAlert v-if="commentMode" data-testid="canvas-commenting" color="info" variant="subtle" role="status" :description="t('diagrams.threads.commentHint')" />
    <UAlert v-if="notice" data-testid="canvas-notice" color="warning" variant="subtle" :description="notice" />
    <UAlert v-if="offer.length > 0" data-testid="canvas-offer" color="info" variant="subtle">
      <template #description>
        <div class="flex flex-wrap items-center gap-2">
          <span data-testid="canvas-offer-text" role="status">{{ t('diagrams.connections.offer', offer.length) }}</span>
          <UButton data-testid="offer-show-all" size="xs" color="neutral" variant="outline" :label="t('diagrams.connections.showAll')" @click="showOffered()" />
          <UButton data-testid="offer-choose" size="xs" color="neutral" variant="outline" :label="t('diagrams.connections.choose')" @click="offerOpen = true" />
          <UButton data-testid="offer-dismiss" size="xs" color="neutral" variant="ghost" :label="t('diagrams.connections.dismiss')" @click="offer = []" />
        </div>
      </template>
    </UAlert>
    <UAlert v-if="blockedByConflicts && conflictItems.length > 0" data-testid="canvas-conflicts-blocked" color="warning" variant="subtle" :description="t('diagrams.viewpointChange.blocked')" />
    <ConflictsPanel v-if="interactive" :items="conflictItems" :editable="canEdit" :selected-id="selectedId ?? selectedEdgeId" @select="selectConflict" @remove="removeConflict" @remove-all="removeAllConflicts" />
    <UAlert v-if="failure" data-testid="canvas-failure" color="error" variant="subtle" :description="failure" />
    <UAlert v-if="lostWrite" data-testid="canvas-no-access" color="warning" variant="subtle" role="status" :description="t('diagrams.collab.noAccess')" />
    <UAlert v-if="offline.lost.value" data-testid="canvas-offline-lost" color="warning" variant="subtle" role="status" :description="offlineLostText" />
    <UAlert v-if="offline.writeState.value === 'memory' || offline.writeState.value === 'failed'" data-testid="canvas-offline-cannot-keep" color="warning" variant="subtle" role="status" :description="t('diagrams.offline.cannotKeep')" />
    <UAlert v-if="offline.summary.value" data-testid="canvas-merged" color="info" variant="subtle" role="status">
      <template #description>
        <div class="flex flex-wrap items-center gap-2">
          <span>{{ t('diagrams.offline.merged', { saved: offline.summary.value.saved, notApplied: offline.summary.value.notApplied }, offline.summary.value.saved) }}</span>
          <UButton v-if="offline.list.value.length > 0" data-testid="canvas-merged-show" size="xs" color="neutral" variant="outline" :label="t('diagrams.offline.showList')" @click="showNotApplied" />
        </div>
      </template>
    </UAlert>
    <ChangesNotAppliedPanel v-if="interactive" :entries="offline.list.value" :busy="inflight || !canEdit" @apply="applyEntry" @discard="(entry) => offline.discard(entry.id)" />
    <UAlert v-if="lostNames.length > 0" data-testid="canvas-lost" color="warning" variant="subtle" role="status" :description="t('diagrams.collab.lost', { count: lostNames.length, names: lostNames.join(', ') })" />
    <UAlert v-if="rejected" data-testid="canvas-rejected" color="error" variant="subtle" :description="t('diagrams.canvas.rejected')" />
    <p :id="`${flowId}-hint`" class="sr-only">
      {{ canEdit ? `${t('diagrams.canvas.hint')} ${t('diagrams.canvas.hintEdges')}` : t(reader ? 'diagrams.canvas.hintReader' : 'diagrams.canvas.hintReadOnly') }}
      {{ canDelete ? t('diagrams.canvas.hintDelete') : '' }}
    </p>
    <!-- the canvas is 32 rem high at least and fills the height of the work area above that (US-170, design D7 of us-170-main-window) -->
    <div class="flex min-h-0 flex-1 flex-col gap-3 @3xl:flex-row">
      <div class="flex min-w-0 flex-1 flex-col">
        <div ref="stage" class="relative flex min-h-0 flex-1">
        <StencilList
          v-if="stencilsShown"
          ref="stencilList"
          :groups="stencilTypes"
          :space="stageWidth"
          :drag-type="STENCIL_TYPE"
          :disabled="!canEdit"
          :controls="flowId"
          @choose="chooseStencil"
        />
        <div
          ref="surface"
          tabindex="-1"
          class="relative min-h-[32rem] min-w-0 flex-1 overflow-hidden rounded-md border border-accented outline-none"
          :class="stencilsShown ? 'rounded-s-none' : ''"
          role="region"
          :aria-label="t('diagrams.canvas.labelNamed', { name: props.view.diagram.name })"
          :aria-describedby="`${flowId}-hint`"
          data-testid="canvas-surface"
          @keydown="keydown"
          @focusin="focusIn"
          @pointermove="presencePointer"
          @pointerleave="presence?.pointerLeft()"
          @dragover="dragOver"
          @drop="drop"
        >
          <CanvasGrid v-if="gridShown" :viewport="viewport" />
          <VueFlow
            :id="flowId"
            class="absolute! inset-0"
            :nodes="nodes"
            :nodes-draggable="canEdit"
            :nodes-connectable="canEdit"
            :elements-selectable="selectable"
            :nodes-focusable="selectable"
            :edges-focusable="interactive"
            :connection-mode="ConnectionMode.Loose"
            :delete-key-code="null"
            disable-keyboard-a11y
            :zoom-on-double-click="false"
            :min-zoom="0.1"
            :max-zoom="4"
            :fit-view-on-init="view.shapes.length > 0"
            @node-drag-start="dragStart"
            @node-drag="dragging"
            @node-drag-stop="dragStop"
            @node-click="select"
            @node-double-click="openShape"
            @node-context-menu="contextMenu"
            @pane-click="paneClick"
            @connect="connect"
          >
            <template #node-entity="nodeProps">
              <EntityShape :id="nodeProps.id" :data="nodeProps.data" :selected="nodeProps.selected" />
            </template>
            <template #zoom-pane>
              <ConnectionEdges :edges="edgeDraws" :editable="canEdit" :interactive="selectable" :to-flow="toFlow" :zoom="viewport.zoom" :menu-open="menu !== undefined" :placing="placing" :dragging="bendDraft !== undefined" @indicator="openNPanel" @open="openEdge" @select="selectEdge" @context-menu="edgeMenu" @bend-added="bendAdded" @bend-drag="bendDragged" @bend-drop="bendDropped" @bend-cancel="bendDraft = undefined" @bend-removed="bendRemoved" @bend-nudged="bendNudged" @bend-menu="bendMenu" />
            </template>
          </VueFlow>
          <NoteLayer
            v-if="interactive || ((showNotes || reader) && notes.length > 0)"
            :notes="notes"
            :viewport="viewport"
            :bounds="presenceBounds"
            :editable="notesEditable"
            :linking="linkingNote"
            :busy="inflight"
            @change="noteChange"
            @remove="noteRemove"
            @link-start="(id: string) => (linkingNote = id)"
            @link-cancel="linkingNote = undefined"
            @unlink="noteUnlink"
          />
          <ThreadMarkers v-if="interactive && threads" :threads="threads.list.value" :viewport="viewport" :place="threadPlace" :selected="openThreadId" @open="(id: string) => emit('open-thread', id)" />
          <CollabPresenceLayer
            v-if="presence"
            :participants="presence.state.participants"
            :pointers="presence.state.pointers"
            :selections="presence.state.selections"
            :viewport="viewport"
            :bounds="presenceBounds"
          />
          <slot name="overlay" :viewport="viewport" />
          <StencilPopup
            v-if="popup && popupType && stencilsShown"
            :key="popup.key"
            :diagram-id="view.diagram.id"
            :fetch-fn="fetchFn"
            :type="popupType"
            :anchor="popupAnchor"
            :bounds="surfaceSize"
            :disabled="!canEdit"
            :known="knownEntities"
            :shapes-of="(entityId: number) => shapes.filter((shape) => shape.entityId === entityId).map((shape) => shape.id)"
            :unconfirmed="unconfirmedShapes"
            @create="createNamed"
            @existing="placeEntity"
            @show="showFromPopup"
            @cancel="closePopup('stencil')"
          />
        </div>
        </div>
      </div>
      <Teleport :to="propertiesHost ?? 'body'" :disabled="!inFrame">
        <NConnectionPanel
          v-if="selectable && nPanelEdge"
          v-show="panelsShown"
          :diagram-id="view.diagram.id"
          :edge-connection-id="nPanelEdge.connectionId"
          :metatype-id="nPanelEdge.metatypeId"
          :title="edgeLabel(nPanelEdge, shapes)"
          :metatype-name="view.viewpoint.allowedRelations.find((type) => type.id === nPanelEdge!.metatypeId)?.name ?? ''"
          :counts="nPanelEdge.nConnections ?? []"
          :can-add="canEdit"
          :can-remove="canDelete === true"
          :edits="nEdits"
          :read="reader?.connections"
          :fetch-fn="fetchFn"
          @add="nAdd"
          @remove="nRemove"
          @undo-add="(key: string) => (nEdits = dropAddedNConnection(nEdits, key))"
          @undo-remove="(id: number) => (nEdits = keepNConnection(nEdits, id))"
          :closable="!inFrame"
          @close="closeNPanel"
        />
        <EntityDetailsPanel
          v-if="interactive && panelOpen && subject && !selectedShape?.editing && !nPanelEdge"
          v-show="panelsShown"
          :diagram-id="view.diagram.id"
          :shape="subject"
          :editable="canEdit"
          :edit="subject.entityId !== undefined ? edits[subject.entityId] : undefined"
          :errors="fieldErrors"
          :reload-token="reloadToken"
          :assignment-fields="assignmentFields"
          :fetch-fn="fetchFn"
          @assign="(part) => openAssign(part)"
          @unassign="(assignment) => selectedId && unassign(selectedId, assignment)"
          @change="changed"
          :closable="!inFrame"
          @close="closePanel"
          @loaded="loaded"
          @completeness="completeness"
        />
      </Teleport>
    </div>

    <!-- placed at window coordinates, so it goes to the body: the work area is a container and holds `position: fixed` (design D1 of us-170-main-window) -->
    <Teleport to="body">
      <div v-if="interactive && menu" role="menu" class="fixed z-50 min-w-48 rounded-md border border-accented bg-default p-1 shadow-lg" :style="{ left: `${menu.x}px`, top: `${menu.y}px` }" data-testid="canvas-menu">
        <button v-if="canEdit && menu.bend !== undefined" type="button" role="menuitem" class="w-full rounded-sm px-2 py-1.5 text-start text-sm hover:bg-elevated" data-testid="canvas-menu-remove-bend" @click="removeBendFromMenu">
          {{ t('diagrams.canvas.removeBend') }}
        </button>
        <button v-if="canEdit && menu.edge && menu.bend === undefined && selectedEdge" type="button" role="menuitem" class="w-full rounded-sm px-2 py-1.5 text-start text-sm hover:bg-elevated" data-testid="canvas-menu-add-bend" @click="addBendFromMenu">
          {{ t('diagrams.canvas.addBend') }}
        </button>
        <template v-if="canEdit && menu.edge && menu.bend === undefined && selectedEdge">
          <button
            v-for="entry in ROUTINGS"
            :key="entry.routing"
            type="button"
            role="menuitemradio"
            :aria-checked="selectedEdge.routing === entry.routing"
            class="flex w-full items-center gap-2 rounded-sm px-2 py-1.5 text-start text-sm hover:bg-elevated"
            :class="selectedEdge.routing === entry.routing ? 'font-semibold' : ''"
            :data-testid="`canvas-menu-routing-${entry.routing}`"
            @click="setRouting(entry.routing)"
          >
            <UIcon :name="entry.icon" class="size-4" aria-hidden="true" />
            {{ t(`diagrams.routing.${entry.routing}`) }}
          </button>
        </template>
        <button v-if="canEdit" type="button" role="menuitem" class="w-full rounded-sm px-2 py-1.5 text-start text-sm hover:bg-elevated" data-testid="canvas-menu-remove" @click="removeSelected">
          {{ t('diagrams.canvas.remove') }}
        </button>
        <button type="button" role="menuitem" class="w-full rounded-sm px-2 py-1.5 text-start text-sm hover:bg-elevated" data-testid="canvas-menu-details" @click="showPanel">
          {{ t('diagrams.canvas.details') }}
        </button>
        <button v-if="menuEntityId !== undefined" type="button" role="menuitem" class="w-full rounded-sm px-2 py-1.5 text-start text-sm hover:bg-elevated" data-testid="canvas-menu-show-details" @click="showDetails">
          {{ t('diagrams.canvas.showDetails') }}
        </button>
        <button v-if="menu.edge && canEdit && selectedEdge" type="button" role="menuitem" class="w-full rounded-sm px-2 py-1.5 text-start text-sm hover:bg-elevated" data-testid="canvas-menu-nconnections" @click="openNPanel(selectedEdge.id); menu = undefined">
          {{ t('diagrams.nConnections.open') }}
        </button>
        <button v-if="!menu.edge && selectedShape?.entityId !== undefined" type="button" role="menuitem" class="w-full rounded-sm px-2 py-1.5 text-start text-sm hover:bg-elevated" data-testid="canvas-menu-lineage" @click="showLineage">
          {{ t('diagrams.canvas.showLineage') }}
        </button>
        <button v-if="canEdit && !menu.edge" type="button" role="menuitem" class="w-full rounded-sm px-2 py-1.5 text-start text-sm hover:bg-elevated" data-testid="canvas-menu-connected" @click="openConnected">
          {{ t('diagrams.canvas.addConnected') }}
        </button>
        <button v-if="canEdit && !menu.edge && selectedShape?.entityId !== undefined && (selectedShape.childCount ?? 0) > 0 && mayContain(selectedShape)" type="button" role="menuitem" class="w-full rounded-sm px-2 py-1.5 text-start text-sm hover:bg-elevated" data-testid="canvas-menu-children" @click="showChildren(selectedId)">
          {{ t('diagrams.nesting.showChildren') }}
        </button>
        <button
          v-for="entry in assignEntries"
          :key="entry.part"
          type="button"
          role="menuitem"
          class="w-full rounded-sm px-2 py-1.5 text-start text-sm hover:bg-elevated"
          :data-testid="`canvas-menu-assign-${entry.part}`"
          @click="openAssign(entry.part)"
        >
          {{ entry.label }}
        </button>
        <button v-if="canEdit && !menu.edge && selectedShape && selectedSymbol === 'sub-process'" type="button" role="menuitem" class="w-full rounded-sm px-2 py-1.5 text-start text-sm hover:bg-elevated" data-testid="canvas-menu-collapse" @click="selectedId && toggleCollapsed(selectedId)">
          {{ selectedShape.collapsed ? t('diagrams.bpmn.expand') : t('diagrams.bpmn.collapse') }}
        </button>
        <button v-if="canEdit && !menu.edge && selectedShape && selectedSymbol === 'pool'" type="button" role="menuitem" class="w-full rounded-sm px-2 py-1.5 text-start text-sm hover:bg-elevated" data-testid="canvas-menu-orientation" @click="selectedId && switchOrientation(selectedId, selectedShape.orientation !== 'vertical')">
          {{ selectedShape.orientation === 'vertical' ? t('diagrams.bpmn.switchHorizontal') : t('diagrams.bpmn.switchVertical') }}
        </button>
        <button v-if="canDelete && deletableEntityId !== undefined" type="button" role="menuitem" class="w-full rounded-sm px-2 py-1.5 text-start text-sm text-error hover:bg-elevated" data-testid="canvas-menu-delete-repository" @click="startRepositoryDelete">
          {{ t('diagrams.repositoryDelete.action') }}
        </button>
      </div>
    </Teleport>

    <DeleteFromRepositoryDialog
      v-if="canDelete"
      v-model:open="deleteOpen"
      :entity-id="deleting"
      :fetch-fn="fetchFn"
      :submit="connected ? submitFn : undefined"
      :offline="offline.active.value"
      :cached="deleting !== undefined ? previews.get(deleting) : undefined"
      @preview="(preview: EntityDeletionPreview) => previews.set(preview.entity.id, preview)"
      @keep="keepRepositoryDeletion"
      @deleted="deletedThroughDialog"
    />
    <AssignmentDialog
      v-if="canEdit"
      v-model:open="assignOpen"
      :diagram-id="view.diagram.id"
      :part="assigning?.part ?? 'role'"
      :title="assigning?.title ?? ''"
      :types="assignTypes"
      :allow-create="assigning?.part !== 'realizer'"
      :assigned="assignedIds"
      :fetch-fn="fetchFn"
      @pick="assignPicked"
      @create="assignCreated"
    />
    <AddExistingDialog v-if="canEdit" v-model:open="adding" :diagram-id="view.diagram.id" :fetch-fn="fetchFn" :known="knownEntities" @pick="addExisting" />
    <ConnectionTypeDialog v-if="canEdit" v-model:open="typeOpen" :options="typeChoice?.options ?? []" @pick="(option) => typeChoice && drawConnection(typeChoice.source, typeChoice.target, option)" />
    <ConnectedElementDialog v-if="canEdit" v-model:open="connectedOpen" :options="connectedList" :loading="connectedLoading" :failed="connectedFailed" @add="addConnected" />
    <ConnectionOfferDialog v-if="canEdit" v-model:open="offerOpen" :offers="offered" @add="showOffered" />
    <ChildrenQuestionDialog
      v-if="canEdit"
      v-model:open="childrenOpen"
      :name="shapes.find((shape) => shape.id === childrenAsk)?.name ?? ''"
      :count="shapes.find((shape) => shape.id === childrenAsk)?.childCount ?? 0"
      @show="showChildren(childrenAsk)"
      @only="childrenAsk = undefined"
    />
    <NewParentDialog
      v-if="canEdit"
      v-model:open="parentOpen"
      :name="shapes.find((shape) => shape.id === parentAsk?.shapeId)?.name ?? ''"
      :parent="parentAsk?.parentName"
      @yes="parentConfirmed"
      @no="parentDeclined"
    />
    <ViewpointChangeDialog v-if="canEdit" v-model:open="changeOpen" :view="{ ...view, diagram: { ...view.diagram, version: liveVersion } }" :fetch-fn="fetchFn" @changed="viewpointChanged" @stale="emit('reload')" />
    <RemoveContainerDialog v-if="canEdit" v-model:open="removeOpen" :name="removeAsk?.name ?? ''" :count="removeAsk?.count ?? 0" @confirm="removeConfirmed" />
  </div>
</template>

<style>
/* a shape under a remote drag moves between the received positions in 60 ms (US-163, D3); the class is left out with reduced motion */
.vue-flow__node.oea-remote-drag {
  transition:
    transform 60ms linear,
    width 60ms linear,
    height 60ms linear;
}
</style>
