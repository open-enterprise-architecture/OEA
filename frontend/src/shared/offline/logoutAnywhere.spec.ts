import { afterEach, describe, expect, it } from 'vitest'
import { answerLogout, confirmLogout, logoutAsk, onLogoutAnywhere, type LogoutStore } from './logout'

// The logout in this or another tab reaches the tabs that keep text of the person (US-179, design D1 and D2 of us-179-offline-document-text).

const wait = (ms = 60) => new Promise((resolve) => setTimeout(resolve, ms))
const empty: LogoutStore = { countOf: async () => 0, removeAllOf: async () => undefined }
const kept = (count: number): LogoutStore => ({ countOf: async () => count, removeAllOf: async () => undefined })
const offs: Array<() => void> = []

afterEach(() => {
  offs.splice(0).forEach((off) => off())
  logoutAsk.open = false
})

describe('onLogoutAnywhere', () => {
  it('calls back with the person when this tab logs out', async () => {
    const heard: Array<number | undefined> = []
    offs.push(onLogoutAnywhere((id) => heard.push(id)))
    expect(await confirmLogout(7, [empty])).toBe(true)
    expect(heard).toEqual([7])
  })

  it('calls back when another tab of the browser logs out', async () => {
    const heard: Array<number | undefined> = []
    offs.push(onLogoutAnywhere((id) => heard.push(id)))
    const other = new BroadcastChannel('oea-offline-logout')
    other.postMessage({ personId: 9 })
    await wait()
    other.close()
    expect(heard).toEqual([9])
  })

  it('tells the other tabs when this one logs out, also after the question', async () => {
    const other = new BroadcastChannel('oea-offline-logout')
    const heard: unknown[] = []
    other.onmessage = (event) => heard.push(event.data)
    const pending = confirmLogout(7, [kept(2)])
    await wait()
    expect(logoutAsk.open).toBe(true)
    // the question is open and "Cancel" has not been answered: nothing is announced
    await wait()
    expect(heard).toEqual([])
    answerLogout(true)
    expect(await pending).toBe(true)
    await wait()
    expect(heard).toHaveLength(1)
    expect(heard[0]).toMatchObject({ personId: 7 })
    other.close()
  })

  it('announces nothing when the person cancels the question', async () => {
    const other = new BroadcastChannel('oea-offline-logout')
    const heard: unknown[] = []
    other.onmessage = (event) => heard.push(event.data)
    const heardHere: Array<number | undefined> = []
    offs.push(onLogoutAnywhere((id) => heardHere.push(id)))
    const pending = confirmLogout(7, [kept(1)])
    await wait()
    answerLogout(false)
    expect(await pending).toBe(false)
    await wait()
    expect(heard).toEqual([])
    expect(heardHere).toEqual([])
    other.close()
  })

  it('stops calling back after the listener is removed', async () => {
    const heard: Array<number | undefined> = []
    const off = onLogoutAnywhere((id) => heard.push(id))
    off()
    await confirmLogout(7, [empty])
    expect(heard).toEqual([])
  })
})
