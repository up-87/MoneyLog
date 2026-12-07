import { reloadOnce } from '@/lib/reloadOnce'

describe('reloadOnce', () => {
  const reload = vi.fn()

  beforeEach(() => {
    reload.mockReset()
    sessionStorage.clear()
    vi.stubGlobal('location', { ...window.location, reload })
  })

  afterEach(() => vi.unstubAllGlobals())

  it('reloads the first time and not again in short order', () => {
    expect(reloadOnce()).toBe(true)
    expect(reloadOnce()).toBe(false)
    expect(reload).toHaveBeenCalledOnce()
  })

  it('reloads again after a pause', () => {
    sessionStorage.setItem('reloaded-at', String(Date.now() - 60_000))

    expect(reloadOnce()).toBe(true)
  })

  it('does not reload when the browser keeps nothing, since it could not stop a loop', () => {
    const blocked = () => { throw new Error('blocked') }
    vi.stubGlobal('sessionStorage', { getItem: blocked, setItem: blocked })

    expect(reloadOnce()).toBe(false)
    expect(reload).not.toHaveBeenCalled()
  })
})
