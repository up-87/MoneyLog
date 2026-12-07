import { createAuth } from '@up-87/loglib'
import { useI18n } from 'vue-i18n'
import { mustAccept as mustAcceptTerms } from './useTerms'

export { EmailVerificationRequired, type EmailVerification, type Role } from '@up-87/loglib'

const sharedAuth = createAuth({
  refreshLock: 'moneylog-auth-refresh',
  mustAcceptTerms,
  deleteBody: (password: string, everywhere = false) => everywhere ? { password, everywhere } : { password },
})

export function useAuth() {
  const { t, locale } = useI18n()
  return sharedAuth(t, locale)
}