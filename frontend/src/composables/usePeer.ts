import { servicesName as sharedServicesName, type PublicPeer } from '@up-87/loglib'

export { loadPublicPeer, memberNames, type FederationMember, type PublicPeer } from '@up-87/loglib'

/** This app, as the terms name it while it stands alone. */
export const OWN_SERVICE = 'MoneyLog'

/**
 * What the terms cover, for their `{services}`: this app alone, or every app of the federation,
 * joined with the reader's word for "and" ([and]).
 */
export function servicesName(peer: PublicPeer, and: (own: string, other: string) => string): string {
  return sharedServicesName(peer, and, OWN_SERVICE)
}
