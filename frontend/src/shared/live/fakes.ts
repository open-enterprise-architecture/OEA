// Fakes of the browser APIs of the leader election, shared by the specs of the live views.

/** A `LockManager` for exclusive locks: queue, `ifAvailable` and `steal`, shared by all tabs of a test. */
export class FakeLocks {
  private readonly held = new Map<string, { abort: (error: Error) => void }>()
  private readonly queue = new Map<string, Array<() => void>>()

  readonly manager = {
    request: (name: string, options: LockOptions, callback: (lock: Lock | null) => Promise<unknown>) =>
      this.request(name, options, callback),
  } as unknown as LockManager

  waiting(name: string): number {
    return this.queue.get(name)?.length ?? 0
  }

  holder(name: string): boolean {
    return this.held.has(name)
  }

  private request(name: string, options: LockOptions, callback: (lock: Lock | null) => Promise<unknown>): Promise<unknown> {
    return new Promise((resolve, reject) => {
      const grant = () => {
        let aborted = false
        const entry = {
          abort: (error: Error) => {
            aborted = true
            reject(error)
          },
        }
        this.held.set(name, entry)
        const settle = () => {
          if (aborted) {
            return
          }
          if (this.held.get(name) === entry) {
            this.held.delete(name)
            this.queue.get(name)?.shift()?.()
          }
          resolve(undefined)
        }
        callback({ name, mode: 'exclusive' } as Lock).then(settle, settle)
      }
      if (options.steal) {
        this.held.get(name)?.abort(new DOMException('stolen', 'AbortError'))
        this.held.delete(name)
        grant()
      } else if (!this.held.has(name)) {
        grant()
      } else if (options.ifAvailable) {
        callback(null).then(() => resolve(undefined))
      } else {
        const list = this.queue.get(name) ?? []
        list.push(grant)
        this.queue.set(name, list)
        options.signal?.addEventListener('abort', () => {
          const index = list.indexOf(grant)
          if (index >= 0) {
            list.splice(index, 1)
            reject(new DOMException('aborted', 'AbortError'))
          }
        })
      }
    })
  }
}

/** `BroadcastChannel`s that deliver to every other channel of the same name, asynchronously. */
export class FakeChannels {
  private readonly open = new Map<string, Set<FakeChannel>>()

  readonly factory = (name: string): BroadcastChannel => {
    const channel = new FakeChannel(name, this)
    const set = this.open.get(name) ?? new Set()
    set.add(channel)
    this.open.set(name, set)
    return channel as unknown as BroadcastChannel
  }

  deliver(from: FakeChannel, data: unknown) {
    for (const channel of this.open.get(from.name) ?? []) {
      if (channel !== from) {
        queueMicrotask(() => channel.onmessage?.({ data } as MessageEvent))
      }
    }
  }

  remove(channel: FakeChannel) {
    this.open.get(channel.name)?.delete(channel)
  }
}

class FakeChannel {
  onmessage: ((message: MessageEvent) => void) | null = null

  readonly name: string
  private readonly owner: FakeChannels

  constructor(name: string, owner: FakeChannels) {
    this.name = name
    this.owner = owner
  }

  postMessage(data: unknown) {
    this.owner.deliver(this, data)
  }

  close() {
    this.owner.remove(this)
  }
}
