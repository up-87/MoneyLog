import { reactive } from 'vue'
import { createI18n } from 'vue-i18n'

/**
 * Every language MoneyLog brings has a folder here: `messages.json` with its texts,
 * `translationAdmin.json` with the translation administration's texts, `money.json` with those of the
 * timeline, the overview, the categories and the payees, and `termsAcceptance.json`
 * with those of accepting the terms, which only the pages on them load (see [loadTexts]), `flag.svg` for the
 * language menu, and optionally its `help.md`, which a page loads
 * for the reader's language only, as it does LogLib's legal notice and terms (see `lib/pageTexts.ts`); where one of those is missing, the English
 * one is shown. The server keeps the same texts in its
 * translations folder, where they are changed and where further languages are added: a page takes
 * its texts from there, with these as a stand-in while the server cannot be reached. A text a
 * language lacks is English.
 */
type Messages = Record<string, unknown>

/** A language as the server names it: whether MoneyLog brings it, and whether it has a flag of its own there. */
type ServerLanguage = { code: string; bundled: boolean; flag: boolean }

// Each language's texts are a file of their own, loaded when they are needed (see loadLocale).
const messageFiles = import.meta.glob<Messages>('./*/messages.json', { import: 'default' })
const partFiles = import.meta.glob<Messages>('./*/{translationAdmin,termsAcceptance,money}.json', { import: 'default' })
const flags = import.meta.glob<string>('./*/flag.svg', { eager: true, query: '?url', import: 'default' })

const code = (path: string) => path.split('/')[1]!
const englishFirst = (a: string, b: string) => Number(b === 'en') - Number(a === 'en') || a.localeCompare(b)

/** The languages MoneyLog speaks, English first: every text has it, and it stands in for a missing translation. */
export const supportedLocales: string[] = reactive(Object.keys(messageFiles).map(code).sort(englishFirst))
export type SupportedLocale = string

/** The languages whose flag the server has, laid in its translations folder. */
const serverFlags = reactive(new Set<string>())

/** The flag shown beside [locale] in the language menu. */
export function flagOf(locale: SupportedLocale): string | undefined {
  return flags[`./${locale}/flag.svg`] ?? (serverFlags.has(locale) ? `/public/translations/${locale}/flag` : undefined)
}

/** What [locale] calls itself, e.g. "Deutsch", as a language menu shows it. */
export function ownName(locale: SupportedLocale): string {
  let name = locale
  try {
    name = new Intl.DisplayNames([locale], { type: 'language' }).of(locale) ?? locale
  } catch {
    // A code the browser does not know is shown as it is.
  }
  return name.charAt(0).toLocaleUpperCase(locale) + name.slice(1)
}

const isSupported = (value: string | null): value is SupportedLocale => value !== null && supportedLocales.includes(value)

/** The language chosen before, else the browser's where MoneyLog speaks it, else English. */
function preferredLocale(): SupportedLocale {
  const saved = localStorage.getItem('locale')
  return isSupported(saved) ? saved : supportedLocales.find(locale => navigator.language.toLowerCase().startsWith(locale)) ?? 'en'
}

export const initialLocale: SupportedLocale = preferredLocale()

export const i18n = createI18n({
  legacy: false,
  locale: initialLocale,
  fallbackLocale: 'en',
  messages: {},
})

/** Whether the texts of [locale] are loaded, so choosing it needs no waiting. */
export function hasLocale(locale: SupportedLocale) {
  return i18n.global.availableLocales.includes(locale)
}

/** [over] written over [base], objects key by key. */
function merged(base: Messages, over: Messages): Messages {
  const result: Messages = { ...base }
  for (const [key, value] of Object.entries(over)) {
    const current = result[key]
    result[key] = isObject(current) && isObject(value) ? merged(current, value) : value
  }
  return result
}

function isObject(value: unknown): value is Messages {
  return typeof value === 'object' && value !== null && !Array.isArray(value)
}

async function fromServer<T>(url: string): Promise<T | undefined> {
  try {
    const response = await fetch(url, { headers: { Accept: 'application/json' } })
    return response.ok ? await response.json() as T : undefined
  } catch {
    return undefined
  }
}

/** Texts only some pages need, each a file of its own beside `messages.json`, under its name as a key. */
export type TextPart = 'translationAdmin' | 'termsAcceptance' | 'money'

/** The parts a page has asked for, each while it loads, loaded with every language from then on. */
const loadedParts = new Map<TextPart, Promise<void>>()

/** The texts of [part] in [locale], the server's over those the page brings. */
async function partOf(part: TextPart, locale: SupportedLocale): Promise<Messages> {
  const load = partFiles[`./${locale}/${part}.json`]
  const [own, server] = await Promise.all([load?.(), fromServer<Messages>(`/public/translations/${locale}/texts/${part}`)])
  return { [part]: merged(own ?? {}, server ?? {}) }
}

/** Loads [part] in every language loaded, and in those loaded later; a page that needs it waits for it. */
export function loadTexts(part: TextPart): Promise<void> {
  let loading = loadedParts.get(part)
  if (!loading) {
    loading = Promise.all(i18n.global.availableLocales.map(async locale => i18n.global.mergeLocaleMessage(locale, await partOf(part, locale) as never))).then(() => undefined)
    loadedParts.set(part, loading)
  }
  return loading
}

/** Asks the server which languages MoneyLog speaks, those added in its translations folder among them. */
export async function loadLanguages() {
  const languages = await fromServer<ServerLanguage[]>('/public/translations')
  if (!Array.isArray(languages) || !languages.length) return
  supportedLocales.splice(0, supportedLocales.length, ...languages.map(language => language.code).sort(englishFirst))
  serverFlags.clear()
  languages.filter(language => language.flag).forEach(language => serverFlags.add(language.code))
}

/** Loads the texts of [locale] anew, the server's over those the page brings, e.g. after they were changed. */
export async function reloadLocale(locale: SupportedLocale) {
  const load = messageFiles[`./${locale}/messages.json`]
  const [own, server, ...parts] = await Promise.all([
    load?.(), fromServer<Messages>(`/public/translations/${locale}`), ...[...loadedParts.keys()].map(part => partOf(part, locale)),
  ])
  if (!own && !server) throw new Error(`No texts for ${locale}.`)
  i18n.global.setLocaleMessage(locale, [server ?? {}, ...parts].reduce(merged, own ?? {}) as never)
}

/**
 * Loads the texts of [locale], unless they are there already. A language MoneyLog does not bring may
 * lack texts, so English, which stands in for them, is loaded with it.
 */
export async function loadLocale(locale: SupportedLocale) {
  if (!hasLocale(locale)) await reloadLocale(locale)
  if (!messageFiles[`./${locale}/messages.json`] && !hasLocale('en')) await reloadLocale('en')
}

/** Learns the languages, chooses the one to show and loads its texts, before the app is shown. */
export async function startLocale() {
  await loadLanguages()
  const locale = preferredLocale()
  await loadLocale(locale).catch(() => undefined)
  if (!hasLocale(locale)) await loadLocale('en').catch(() => undefined)
  i18n.global.locale.value = hasLocale(locale) ? locale : 'en'
}
