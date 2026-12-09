/** A section of the main navigation, by the name of its route. */
export type Section = 'home' | 'timeline' | 'overview' | 'insights' | 'manage' | 'admin'

export type MainSection = { name: Section; path: string; label: string }

/**
 * The sections of the main navigation, in the header and in the bar at the bottom of phones: the
 * start page, the timeline of entries, the overview of where the money went, the insights ahead, and the categories
 * with the payees. The administrator, who keeps no money, has the start page and the administration.
 */
export function mainSections(t: (key: string) => string, managing?: boolean): MainSection[] {
  if (managing) {
    return [
      { name: 'home', path: '/', label: t('homeSection') },
      { name: 'admin', path: '/admin', label: t('administration') },
    ]
  }
  return [
    { name: 'home', path: '/', label: t('homeSection') },
    { name: 'timeline', path: '/timeline', label: t('timelineSection') },
    { name: 'overview', path: '/overview', label: t('overviewSection') },
    { name: 'insights', path: '/insights', label: t('insightsSection') },
    { name: 'manage', path: '/categories', label: t('manageSection') },
  ]
}

/** The section a route belongs to: the categories, the payees and the import to managing them. */
export function sectionOf(routeName: string): string {
  return ['categories', 'payees', 'import'].includes(routeName) ? 'manage' : routeName
}
