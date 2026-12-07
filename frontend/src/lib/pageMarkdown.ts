import { parsePage as parseSharedPage, pageNeeds as sharedPageNeeds } from '@up-87/loglib'

export { VALUE_NAMES, tableOfContents, type PageValues, type Inline, type Block } from '@up-87/loglib'

/** The logos a page may show with `![name] text`; MoneyLog brings none yet. */
export const LOGOS: Record<string, { src: string; alt: string }> = {}

export const parsePage = (source: string) => parseSharedPage(source, LOGOS)
export const pageNeeds = (source: string) => sharedPageNeeds(source, LOGOS)