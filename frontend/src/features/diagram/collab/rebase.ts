import { applyInPlace, cloneState, type CollabState } from './apply'
import type { AppliedMessage, DropReason, Operation, OperationDraft } from './operations'
import { targetsShape } from './operations'

// The client rebase of a participant (design D3 of us-160-collaboration-spike): the confirmed state at the highest serverSeq
// applied, the pending own operations in clientSeq order, and the displayed state, which is the confirmed state with the
// pending operations applied again after every operation from the server.

/** A pending operation of this participant that did not take effect; reported to the participant. */
export interface DropReport {
  clientSeq: number
  op: Operation
  reason: DropReason
}

export class Participant {
  readonly clientId: string
  /** The highest serverSeq applied to the confirmed state. */
  serverSeq = 0
  /** The reports of operations that did not take effect, in the order they occurred. */
  readonly reports: DropReport[] = []
  private readonly confirmedState: CollabState
  private pendingOps: Operation[] = []
  private nextSeq = 1
  private cache: CollabState | undefined

  constructor(clientId: string, initial: CollabState) {
    this.clientId = clientId
    this.confirmedState = cloneState(initial)
  }

  get confirmed(): CollabState {
    return this.confirmedState
  }

  get pending(): readonly Operation[] {
    return this.pendingOps
  }

  /** The confirmed state with the pending operations applied in order; recomputed lazily after a change. */
  get displayed(): CollabState {
    if (!this.cache) {
      const state = cloneState(this.confirmedState)
      for (const op of this.pendingOps) applyInPlace(state, op)
      this.cache = state
    }
    return this.cache
  }

  /** Numbers an own operation, shows it at once and returns it to be sent to the server. */
  submit(draft: OperationDraft): Operation {
    const op = { ...draft, clientId: this.clientId, clientSeq: this.nextSeq++ } as Operation
    this.pendingOps.push(op)
    if (this.cache) applyInPlace(this.cache, op)
    return op
  }

  /** An accepted operation of the server (own or remote), delivered in serverSeq order. */
  receiveApplied(message: AppliedMessage): void {
    if (message.serverSeq <= this.serverSeq) return
    this.serverSeq = message.serverSeq
    applyInPlace(this.confirmedState, message.op)
    if (message.op.clientId === this.clientId) {
      this.pendingOps = this.pendingOps.filter((pending) => pending.clientSeq !== message.op.clientSeq)
    }
    // a pending operation on a shape the confirmed state has deleted cannot take effect any more: removed and reported at once
    this.pendingOps = this.pendingOps.filter((pending) => {
      if (targetsShape(pending) && pending.kind !== 'shape.add' && this.confirmedState.shapes.get(pending.shapeId)?.deleted) {
        this.reports.push({ clientSeq: pending.clientSeq, op: pending, reason: 'deleted' })
        return false
      }
      return true
    })
    this.cache = undefined
  }

  /** The server dropped an own operation: removed from pending and reported. Nothing pending with that clientSeq is ignored. */
  receiveDropped(clientSeq: number, reason: DropReason): void {
    const op = this.pendingOps.find((pending) => pending.clientSeq === clientSeq)
    if (!op) return
    this.pendingOps = this.pendingOps.filter((pending) => pending !== op)
    this.reports.push({ clientSeq, op, reason })
    this.cache = undefined
  }
}
