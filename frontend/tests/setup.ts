import { useNotice } from '@/composables/useNotice'
import { loadLocale, loadTexts, supportedLocales } from '@/i18n'

// The server's texts and languages are not there in tests: each page keeps to its own.
const serverFetch = globalThis.fetch
globalThis.fetch = ((input: RequestInfo | URL, init?: RequestInit) => String(input).startsWith('/public/translations')
  ? Promise.resolve(new Response(null, { status: 404 }))
  : serverFetch(input, init)) as typeof fetch

// The app loads one language at a time; the tests switch between them without waiting.
await Promise.all(supportedLocales.map(loadLocale))
// The texts only some pages load are there for every test as well.
await loadTexts('translationAdmin')
await loadTexts('termsAcceptance')
await loadTexts('money')

// Confirmations appear in one place for the whole app; each test starts without any.
beforeEach(() => { useNotice().notices.value = [] })
