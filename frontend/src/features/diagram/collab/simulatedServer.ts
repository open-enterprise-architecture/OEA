import { applyInPlace, cloneState, type CollabState } from './apply'
import type { Operation, OperationDraft } from './operations'
import { Participant } from './rebase'

// A server for the stories of the collaboration spike (US-160): it orders the operations of the participants it knows when
// `flush` is called, applies them with the rules of the relay (D2) and delivers them to all participants at once.

export class SimulatedServer {
  readonly state: CollabState
  /** All accepted operations, in the order of their serverSeq. */
  readonly log: Operation[] = []
  /** Every operation a participant sent, accepted or not. */
  readonly sent: Operation[] = []
  readonly participants = new Map<string, Participant>()
  private uplink: Operation[] = []
  private listeners = new Set<() => void>()

  constructor(initial: CollabState) {
    this.state = cloneState(initial)
  }

  connect(clientId: string): Participant {
    const participant = new Participant(clientId, this.state)
    participant.serverSeq = this.log.length
    this.participants.set(clientId, participant)
    return participant
  }

  /** The participant sends an operation: shown at once to it, queued for the server. */
  submit(clientId: string, draft: OperationDraft): Operation {
    const operation = this.participants.get(clientId)!.submit(draft)
    this.sent.push(operation)
    this.uplink.push(operation)
    this.notify()
    return operation
  }

  /** The server orders the queued operations and delivers the results. */
  flush(): void {
    for (const operation of this.uplink.splice(0)) {
      const reason = applyInPlace(this.state, operation)
      if (reason) {
        this.participants.get(operation.clientId)?.receiveDropped(operation.clientSeq, reason)
      } else {
        this.log.push(operation)
        const message = { serverSeq: this.log.length, op: operation }
        for (const participant of this.participants.values()) participant.receiveApplied(message)
      }
    }
    this.notify()
  }

  onChange(listener: () => void): () => void {
    this.listeners.add(listener)
    return () => this.listeners.delete(listener)
  }

  private notify(): void {
    for (const listener of this.listeners) listener()
  }
}
