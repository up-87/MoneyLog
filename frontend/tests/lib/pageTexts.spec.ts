import { loadPage } from '@/lib/pageTexts'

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
