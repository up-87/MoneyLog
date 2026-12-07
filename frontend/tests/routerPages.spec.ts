import { router } from '@/router'

const pages = vi.hoisted(() => ({ load: vi.fn<() => Promise<unknown>>() }))
const reload = vi.hoisted(() => vi.fn())
vi.mock('@/pages', () => ({ pages: {}, routePages: { help: () => pages.load(), legal: () => pages.load() } }))
vi.mock('@/lib/reloadOnce', () => ({ reloadOnce: reload }))

describe('router page loading', () => {
  beforeEach(async () => {
    pages.load.mockReset()
    reload.mockReset()
    pages.load.mockResolvedValue(undefined)
    await router.push('/')
  })

  it('settles on a route only once its page is loaded', async () => {
    let loaded!: () => void
    pages.load.mockReturnValue(new Promise<void>(resolve => { loaded = resolve }))

    const navigation = router.push('/help')
    await Promise.resolve()
    expect(router.currentRoute.value.path).toBe('/')

    loaded()
    await navigation
    expect(router.currentRoute.value.path).toBe('/help')
  })

  it('loads the app anew when the file of a page is gone, and still shows the route', async () => {
    pages.load.mockRejectedValue(new Error('Failed to fetch dynamically imported module'))

    await router.push('/help')

    expect(reload).toHaveBeenCalledOnce()
    expect(router.currentRoute.value.path).toBe('/help')
  })

  it('does not wait for pages that depend on the sign-in', async () => {
    await router.push('/')

    expect(pages.load).not.toHaveBeenCalled()
    expect(router.currentRoute.value.path).toBe('/')
  })
})
