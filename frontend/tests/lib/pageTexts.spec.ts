import { bundledPage, EDITABLE_PAGES, loadPage } from '@/lib/pageTexts'

describe('loadPage', () => {
  afterEach(() => vi.unstubAllGlobals())

  it("takes the server's page over the bundled one", async () => {
    vi.stubGlobal('fetch', vi.fn(async (url: string) => url === '/public/translations/de/pages/help'
      ? new Response('# Server', { status: 200 })
      : new Response(null, { status: 404 })))

    expect(await loadPage('help', 'de')).toEqual({ source: '# Server', locale: 'de' })
  })

  it('falls back to the bundled page', async () => {
    const page = await loadPage('help', 'de')

    expect(page.source.startsWith('# Hilfe')).toBe(true)
    expect(page.locale).toBe('de')
  })

  it('falls back to English for a language without the page', async () => {
    const page = await loadPage('terms', 'fr')

    expect(page.source.startsWith('# Terms of Service')).toBe(true)
    expect(page.locale).toBe('en')
  })
})

describe('the pages every Log app shares', () => {
  it('brings the legal notice and the terms from LogLib, the same in every app', async () => {
    const legal = await bundledPage('legal', 'de')
    expect(legal).toContain('{#datenschutz}')
    for (const app of ['MediaLog', 'MoneyLog', 'MoneyLog']) expect(legal).toContain(app)
    expect(await bundledPage('terms', 'en')).toMatch(/^# Terms of Service/)
    expect(await bundledPage('legal', 'fr')).toBeUndefined()
  })

  it('offers only the pages of its own to edit', () => {
    expect(EDITABLE_PAGES).toEqual(['help', 'terms'])
  })
})
