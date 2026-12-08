import { parsePage as parseSharedPage, pageNeeds as sharedPageNeeds } from '@up-87/loglib'
import tmdbLogo from '../assets/tmdb-logo.svg'

export { VALUE_NAMES, tableOfContents, type PageValues, type Inline, type Block } from '@up-87/loglib'

/** The logos a page may show with `![name] text`: TMDB's, which the privacy policy all Log apps share names. */
export const LOGOS: Record<string, { src: string; alt: string }> = {
  tmdb: { src: tmdbLogo, alt: 'The Movie Database (TMDB)' },
}

export const parsePage = (source: string) => parseSharedPage(source, LOGOS)
export const pageNeeds = (source: string) => sharedPageNeeds(source, LOGOS)
