import { createTerms } from '@up-87/loglib'
import { useI18n } from 'vue-i18n'
import { i18n } from '../i18n'
import { useAuth } from './useAuth'

/** A published version of the terms, named by the date it comes into force. */
export type { TermsVersion, TermsStatus } from '@up-87/loglib'

const shared = createTerms(i18n.global.locale)
/**
 * Whether the account must accept the terms before going on: the status says so, or the server
 * turned a request away for it (see `apiRequest` in useAuth).
 */
export const mustAccept = shared.mustAccept

/** The account's terms: where it stands, and accepting or closing the notice of a version. */
export function useTerms() {
  const { apiFetch } = useAuth()
  const { locale } = useI18n()

  const terms = shared.useTerms(apiFetch)

  /** Accepts [version] as read in [language], by default the one MoneyLog is shown in. */
  async function accept(version: string, language: string = locale.value) {
    await terms.accept(version, language)
  }
  return { ...terms, accept }
}
