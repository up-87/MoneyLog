/** The pages whose text is a Markdown file per language. */
export type PageName = 'help' | 'legal' | 'terms'

export const PAGE_NAMES: readonly PageName[] = ['help', 'legal', 'terms']

/**
 * The pages MoneyLog's own translations may change. The legal notice is LogLib's, the same in every
 * Log app, and changes only there.
 */
export const EDITABLE_PAGES: readonly PageName[] = ['help', 'terms']

// Each language's pages are files of their own, loaded only when a reader needs them: the help
// MoneyLog's, the legal notice and the terms LogLib's.
const pageFiles = import.meta.glob<string>('../i18n/*/help.md', { query: '?raw', import: 'default' })
const sharedFiles = import.meta.glob<string>('/node_modules/@up-87/loglib/texts/*.md', { query: '?raw', import: 'default' })

/** The page as MoneyLog brings it in [locale], if it does. */
export function bundledPage(page: PageName, locale: string): Promise<string | undefined> {
  const file = page === 'help' ? pageFiles[`../i18n/${locale}/help.md`] : sharedFiles[`/node_modules/@up-87/loglib/texts/${page}.${locale}.md`]
  return file?.() ?? Promise.resolve(undefined)
}

/** The page as the server has it in [locale], where the administrator may have changed it. */
async function serverPage(page: PageName, locale: string): Promise<string | undefined> {
  try {
    const response = await fetch(`/public/translations/${locale}/pages/${page}`)
    return response.ok ? await response.text() : undefined
  } catch {
    return undefined
  }
}

/**
 * The page's Markdown in the reader's language: the server's, else the one MoneyLog brings; where the
 * language has neither, the English one, with the language it is in.
 */
export async function loadPage(page: PageName, locale: string): Promise<{ source: string; locale: string }> {
  for (const language of locale === 'en' ? ['en'] : [locale, 'en']) {
    const source = await serverPage(page, language) ?? await bundledPage(page, language)
    if (source !== undefined) return { source, locale: language }
  }
  return { source: '', locale: 'en' }
}
