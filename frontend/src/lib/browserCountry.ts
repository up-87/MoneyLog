import { timeZoneCountry } from './timeZoneCountry'

/**
 * The country of the device's time zone, e.g. DE for Europe/Berlin; else the first region the
 * browser's languages name, e.g. DE for de-DE, as a bare "de" names none and English is often set
 * far from England.
 */
export function browserCountry() {
  try {
    const country = timeZoneCountry(Intl.DateTimeFormat().resolvedOptions().timeZone)
    if (country) return country
  } catch {
    // No time zone known; the languages may still say.
  }
  for (const language of navigator.languages ?? [navigator.language]) {
    try {
      const region = new Intl.Locale(language).region
      if (region) return region
    } catch {
      // Not a language tag; the next one may be.
    }
  }
  return undefined
}
