import { ref, shallowRef } from 'vue'

/** What was just done and can still be taken back: its text, how to undo it and, if held back, how to do it. */
interface Undoable { id: number; text: string; undo: () => unknown; commit?: () => unknown }

const UNDO_MS = 6000
const pending = shallowRef<Undoable>()
/** Entries deleted but held back while they can still be undone: pages leave them out. */
const hidden = ref(new Set<string>())
let timer: ReturnType<typeof setTimeout> | undefined
let ids = 0

/**
 * One thing at a time that can be taken back for a few seconds, shown in the bar at the bottom: a
 * deletion waits until then ([commit]), a logged entry is removed again ([undo]). A new one does
 * the last for good.
 */
export function useUndo() {
  async function finish() {
    clearTimeout(timer)
    const done = pending.value
    pending.value = undefined
    await done?.commit?.()
  }

  function offer(text: string, undo: () => unknown, commit?: () => unknown) {
    void finish()
    const id = ++ids
    pending.value = { id, text, undo, commit }
    timer = setTimeout(() => { if (pending.value?.id === id) void finish() }, UNDO_MS)
  }

  async function undo() {
    clearTimeout(timer)
    const done = pending.value
    pending.value = undefined
    await done?.undo()
  }

  /** Deletes an entry once it can no longer be undone; until then it is only hidden. */
  function deleteLater(entryId: string, text: string, remove: () => Promise<unknown>) {
    hidden.value = new Set(hidden.value).add(entryId)
    const show = () => {
      const next = new Set(hidden.value)
      next.delete(entryId)
      hidden.value = next
    }
    offer(text, show, () => remove().finally(show))
  }

  return { pending, hidden, offer, undo, finish, deleteLater }
}

/** A short tap of the phone that something was done, where phones can. */
export function buzz() {
  try {
    navigator.vibrate?.(12)
  } catch {
    // Not every browser lets a page vibrate.
  }
}
