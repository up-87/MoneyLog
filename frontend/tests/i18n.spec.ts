import { pageNeeds } from '@/lib/pageMarkdown'
import { flagOf, i18n, loadLanguages, loadLocale, ownName, reloadLocale, supportedLocales } from '@/i18n'

type Messages = { [key: string]: string | Messages }

function keys(messages: Messages, prefix = ''): string[] {
  return Object.entries(messages).flatMap(([key, value]) =>
    typeof value === 'string' ? [`${prefix}${key}`] : keys(value, `${prefix}${key}.`))
}

const help = import.meta.glob<string>('../src/i18n/*/help.md', { eager: true, query: '?raw', import: 'default' })

describe('translations', () => {
  beforeAll(() => Promise.all(supportedLocales.map(loadLocale)))

  it('speaks a language for each folder, English first', () => {
    expect(supportedLocales[0]).toBe('en')
    expect(supportedLocales).toContain('de')
    expect(ownName('de')).toBe('Deutsch')
    expect(supportedLocales.filter(locale => !flagOf(locale)), 'without a flag').toEqual([])
  })

  it.each(supportedLocales.filter(locale => locale !== 'en'))('has every text of English in %s, and no other', locale => {
    const english = keys(i18n.global.getLocaleMessage('en') as Messages)
    const translated = keys(i18n.global.getLocaleMessage(locale) as Messages)
    expect(english.filter(key => !translated.includes(key)), 'missing').toEqual([])
    expect(translated.filter(key => !english.includes(key)), 'unknown').toEqual([])
  })

  // '@', '{', '}' and '|' are message syntax; a stray one breaks rendering only when the text is shown.
  it.each(supportedLocales)('compiles every %s message', locale => {
    i18n.global.locale.value = locale
    const messages = i18n.global.getLocaleMessage(locale) as Messages
    for (const key of keys(messages)) {
      expect(() => i18n.global.t(key, { count: 2, n: 2 }), key).not.toThrow()
    }
    i18n.global.locale.value = 'en'
  })

  it('takes a language added on the server, with English for what it lacks, and the server texts over the page ones', async () => {
    const fetch = vi.fn(async (url: string) => {
      if (url === '/public/translations') return Response.json([{ code: 'en', bundled: true, flag: false }, { code: 'de', bundled: true, flag: false }, { code: 'fr', bundled: false, flag: true }])
      if (url === '/public/translations/fr') return Response.json({ save: 'Enregistrer' })
      if (url === '/public/translations/de') return Response.json({ save: 'Sichern' })
      return new Response(null, { status: 404 })
    })
    const before = globalThis.fetch
    globalThis.fetch = fetch as never
    try {
      await loadLanguages()
      expect(supportedLocales).toEqual(['en', 'de', 'fr'])
      expect(flagOf('fr')).toBe('/public/translations/fr/flag')
      await loadLocale('fr')
      i18n.global.locale.value = 'fr'
      expect(i18n.global.t('save')).toBe('Enregistrer')
      // What it does not translate is English.
      expect(i18n.global.t('cancel')).toBe('Cancel')
      await reloadLocale('de')
      i18n.global.locale.value = 'de'
      expect(i18n.global.t('save')).toBe('Sichern')
      expect(i18n.global.t('cancel')).toBe('Abbrechen')
    } finally {
      globalThis.fetch = before
      i18n.global.locale.value = 'en'
      supportedLocales.splice(2)
      await reloadLocale('de')
    }
  })

  it('keeps the texts of accepting the terms apart from those every page loads, and loads them again with their language', async () => {
    const own = import.meta.glob<Messages>('../src/i18n/*/messages.json', { eager: true, import: 'default' })
    for (const [path, messages] of Object.entries(own)) expect(messages, path).not.toHaveProperty('termsAcceptance')
    const fetch = vi.fn(async (url: string) => url === '/public/translations/de/texts/termsAcceptance'
      ? Response.json({ accept: 'Annehmen' })
      : new Response(null, { status: 404 }))
    const before = globalThis.fetch
    globalThis.fetch = fetch as never
    try {
      await reloadLocale('de')
      i18n.global.locale.value = 'de'
      expect(i18n.global.t('termsAcceptance.accept')).toBe('Annehmen')
      expect(i18n.global.t('termsAcceptance.signOut')).toBe('Abmelden')
    } finally {
      globalThis.fetch = before
      i18n.global.locale.value = 'en'
      await reloadLocale('de')
    }
  })

  // A link to a section of the help works whichever language the reader chose.
  it('gives the help the same sections in every language', () => {
    const sections = (source: string) => pageNeeds(source).anchors
    const english = sections(help['../src/i18n/en/help.md']!)
    expect(english.length).toBeGreaterThan(5)
    for (const [path, source] of Object.entries(help)) expect(sections(source), path).toEqual(english)
  })
})
