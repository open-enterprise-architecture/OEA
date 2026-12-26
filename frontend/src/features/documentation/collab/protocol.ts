/**
 * The messages of the session of a document (contract `DocumentationClientMessage` and `DocumentationServerMessage`,
 * design D1, D4, D5, D7, D8 of us-178-document-co-editing). Updates of the shared text travel as base64 in JSON; the
 * limits count the decoded bytes.
 */

/** Subprotocol of the document session. */
export const DOCUMENT_SUBPROTOCOL = 'oea.documentation.v1'

/** Number of the schema of the editor's nodes and marks; raised with every incompatible change (design D3). */
export const SCHEMA_NUMBER = 1

export const MAX_UPDATE_BYTES = 524_288
export const MAX_FRAME_BYTES = 1_048_576
/** A seed, a merge or a snapshot may fill a frame: 784,896 bytes as Base64 leave 2 KiB for the rest of the message. */
export const MAX_SEED_BYTES = 784_896
export const MAX_CONTENT_CHARACTERS = 100_000
export const MAX_POSITION_BYTES = 256

/** The shared reasons of a rejected message. */
export type RejectReason = 'forbidden' | 'too-large' | 'rate-limited' | 'state-full' | 'stale-epoch' | 'refused' | 'invalid'

export type ClientMessage =
  | { type: 'enter'; chapter: string; write: boolean; schema: number; epoch?: string | null; seq?: number | null }
  | { type: 'leave'; chapter: string }
  | { type: 'update'; chapter: string; epoch: string; client: number; counter: number; data: string }
  | { type: 'seed'; chapter: string; version: number; client: number; counter: number; data: string }
  | { type: 'merge'; chapter: string; epoch: string; version: number; client: number; counter: number; data: string }
  | { type: 'text'; chapter: string; epoch: string; seq: number; content: string }
  | { type: 'snapshot'; chapter: string; epoch: string; seq: number; data: string }
  | { type: 'rename'; chapter: string; title: string; alias: string | null }
  | { type: 'cursor'; chapter: string; anchor: string; head: string }
  | { type: 'pointer'; chapter: string; block: number; position?: string | null; x: number; y: number }

/** A participant of a document: one connection, with the chapter it is in. */
export interface DocumentParticipant {
  participantId: string
  personId: number | null
  displayName: string
  colour: number
  writer: boolean
  chapter: string | null
}

/** An update as stored and relayed. */
export interface UpdateEntry {
  seq: number
  client: number
  counter: number
  data: string
  /** The participant that sent it, if it is still known. */
  participant?: string | null
}

export type ServerMessage =
  | { type: 'state'; chapter: string; epoch: string; schema: number; seq: number; snapshotSeq: number; snapshot: string | null; updates: UpdateEntry[]; writer: boolean; savedSeq: number; savedVersion: number }
  | { type: 'seed-request'; chapter: string; version: number; content: string }
  | ({ type: 'update'; chapter: string; epoch: string } & UpdateEntry)
  | { type: 'ack'; chapter: string; epoch: string; seq: number | null; client: number; counter: number; duplicate?: boolean }
  | { type: 'reject'; chapter: string; epoch: string | null; client: number; counter: number; reason: RejectReason }
  | { type: 'text-request'; chapter: string; epoch: string; seq: number }
  | { type: 'text-rejected'; chapter: string; epoch: string; seq: number; reason: 'superseded' | 'too-long' | 'merge-pending' | 'forbidden' }
  | { type: 'snapshot-request'; chapter: string; epoch: string }
  | { type: 'merge-request'; chapter: string; epoch: string; version: number; base: string; content: string }
  | { type: 'merge-refused'; chapter: string; epoch: string; version: number }
  | { type: 'saved'; chapter: string; epoch: string; version: number; seq: number; participant: string | null; content?: string | null }
  | { type: 'epoch-ended'; chapter: string; epoch: string }
  | { type: 'chapter-closed'; chapter: string; reason: string; person: string | null }
  | { type: 'access'; writable: boolean }
  | { type: 'structure'; version: number; participant: string | null }
  | { type: 'renamed'; chapter: string; title: string; alias: string | null; participant: string | null }
  | { type: 'rename-rejected'; chapter: string; field: 'title' | 'alias'; reason: string }
  | { type: 'end'; reason: string }
  | { type: 'welcome'; participantId: string; participants: DocumentParticipant[] }
  | { type: 'joined'; participant: DocumentParticipant }
  | { type: 'left'; participant: string }
  | { type: 'placed'; participantId: string; chapter: string }
  | { type: 'cursor'; chapter: string; participantId: string; anchor: string; head: string }
  | { type: 'pointer'; chapter: string; participantId: string; block: number; position?: string | null; x: number; y: number }

/** Standard base64 of bytes. */
export function toBase64(bytes: Uint8Array): string {
  let binary = ''
  const chunk = 0x8000
  for (let index = 0; index < bytes.length; index += chunk) {
    binary += String.fromCharCode(...bytes.subarray(index, index + chunk))
  }
  return btoa(binary)
}

export function fromBase64(text: string): Uint8Array {
  const binary = atob(text)
  const bytes = new Uint8Array(binary.length)
  for (let index = 0; index < binary.length; index++) bytes[index] = binary.charCodeAt(index)
  return bytes
}

/** The size of a frame in UTF-8 bytes. */
export function frameBytes(message: unknown): number {
  return new TextEncoder().encode(JSON.stringify(message)).length
}
