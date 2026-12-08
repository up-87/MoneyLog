import { useUndo } from '@/composables/useUndo'

describe('useUndo', () => {
  beforeEach(() => vi.useFakeTimers())
  afterEach(() => vi.useRealTimers())

  it('holds a deletion back until its time is up, and hides the entry meanwhile', async () => {
    const { deleteLater, hidden, pending } = useUndo()
    const remove = vi.fn(async () => undefined)
    deleteLater('e1', 'Entry deleted.', remove)
    expect(hidden.value.has('e1')).toBe(true)
    expect(pending.value?.text).toBe('Entry deleted.')
    expect(remove).not.toHaveBeenCalled()
    await vi.advanceTimersByTimeAsync(6000)
    expect(remove).toHaveBeenCalledOnce()
    expect(pending.value).toBeUndefined()
    expect(hidden.value.has('e1')).toBe(false)
  })

  it('takes a deletion back, and a new offer does the last for good', async () => {
    const { deleteLater, undo, offer, hidden } = useUndo()
    const first = vi.fn(async () => undefined)
    deleteLater('e1', 'Deleted', first)
    await undo()
    expect(hidden.value.has('e1')).toBe(false)
    await vi.advanceTimersByTimeAsync(10000)
    expect(first).not.toHaveBeenCalled()

    const second = vi.fn(async () => undefined)
    deleteLater('e2', 'Deleted', second)
    const back = vi.fn()
    offer('Logged', back)
    await vi.advanceTimersByTimeAsync(0)
    expect(second).toHaveBeenCalledOnce()
    await undo()
    expect(back).toHaveBeenCalledOnce()
  })
})
