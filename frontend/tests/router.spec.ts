import type { RouteLocationNormalized } from 'vue-router'
import { router } from '@/router'

const at = (path: string, hash = '') => ({ path, hash }) as RouteLocationNormalized
const scroll = (to: RouteLocationNormalized, from: RouteLocationNormalized) => router.options.scrollBehavior!(to, from, null)

describe('router', () => {
  beforeEach(() => {
    document.body.innerHTML = '<header></header><h1 id="datenschutz">Datenschutz</h1>'
    vi.spyOn(document.querySelector('header')!, 'getBoundingClientRect').mockReturnValue({ height: 64 } as DOMRect)
  })
  afterEach(() => {
    vi.restoreAllMocks()
    document.body.innerHTML = ''
  })

  it('glides to a section of the same page, below the sticky header', async () => {
    expect(await scroll(at('/impressum', '#datenschutz'), at('/impressum'))).toEqual({ el: '#datenschutz', top: 80, behavior: 'smooth' })
    // Back to the top of the page, too.
    expect(await scroll(at('/impressum'), at('/impressum', '#datenschutz'))).toEqual({ top: 0, behavior: 'smooth' })
    // Other changes of the address, e.g. a filter, leave the page where it is.
    expect(await scroll(at('/impressum'), at('/impressum'))).toBe(false)
  })

  it('opens another page at once, at the section it names or at its top', async () => {
    expect(await scroll(at('/impressum', '#datenschutz'), at('/help'))).toEqual({ el: '#datenschutz', top: 80, behavior: 'instant' })
    expect(await scroll(at('/help'), at('/impressum'))).toEqual({ top: 0, behavior: 'instant' })
  })

  it('does not glide for those who asked for less motion', async () => {
    vi.spyOn(window, 'matchMedia').mockReturnValue({ matches: true } as MediaQueryList)

    expect(await scroll(at('/impressum', '#datenschutz'), at('/impressum'))).toMatchObject({ behavior: 'instant' })
  })

  it('names the pages of the money', () => {
    const name = (path: string) => router.resolve(path).name
    expect(name('/timeline')).toBe('timeline')
    expect(name('/overview')).toBe('overview')
    expect(name('/insights')).toBe('insights')
    expect(name('/categories')).toBe('categories')
    expect(name('/payees')).toBe('payees')
  })
})
