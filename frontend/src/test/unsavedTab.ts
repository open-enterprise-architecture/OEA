import { TAB_CONTEXT, type UnsavedHandle } from '../shared/workspace/tabContext'

/** A tab as in the work area that keeps what a page registers as unsaved input (design D6 of us-173-work-area-tabs). */
export function unsavedTab() {
  const handles: UnsavedHandle[] = []
  const tab = { register: (handle: UnsavedHandle) => (handles.push(handle), () => handles.splice(handles.indexOf(handle), 1)), setTitle: () => undefined }
  return {
    provide: { [TAB_CONTEXT as symbol]: tab },
    /** whether the tab holds an input that is not saved */
    dirty: () => handles.some((handle) => handle.dirty()),
    /** the names the question to the person shows */
    names: () => handles.filter((handle) => handle.dirty()).flatMap((handle) => handle.names()),
  }
}
