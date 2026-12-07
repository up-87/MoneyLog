/** ISO 3166 country codes; their names come from the browser, in the reader's language. */
const CODES = 'AD AE AF AG AI AL AM AO AQ AR AS AT AU AW AX AZ BA BB BD BE BF BG BH BI BJ BL BM BN BO BQ BR BS BT BV BW BY BZ CA CC CD CF CG CH CI CK CL CM CN CO CR CU CV CW CX CY CZ DE DJ DK DM DO DZ EC EE EG EH ER ES ET FI FJ FK FM FO FR GA GB GD GE GF GG GH GI GL GM GN GP GQ GR GS GT GU GW GY HK HM HN HR HT HU ID IE IL IM IN IO IQ IR IS IT JE JM JO JP KE KG KH KI KM KN KP KR KW KY KZ LA LB LC LI LK LR LS LT LU LV LY MA MC MD ME MF MG MH MK ML MM MN MO MP MQ MR MS MT MU MV MW MX MY MZ NA NC NE NF NG NI NL NO NP NR NU NZ OM PA PE PF PG PH PK PL PM PN PR PS PT PW PY QA RE RO RS RU RW SA SB SC SD SE SG SH SI SJ SK SL SM SN SO SR SS ST SV SX SY SZ TC TD TF TG TH TJ TK TL TM TN TO TR TT TV TW TZ UA UG UM US UY UZ VA VC VE VG VI VN VU WF WS YE YT ZA ZM ZW'.split(' ')

export function countryName(code: string, locale: string) {
  try {
    return new Intl.DisplayNames([locale], { type: 'region' }).of(code.toUpperCase()) ?? code
  } catch {
    return code
  }
}

/** What people type that neither the name nor the code contains. */
const ALIASES: Record<string, string> = { US: 'USA', GB: 'UK' }

const searchable = (text: string) => text.normalize('NFD').replace(/\p{M}/gu, '').toLocaleLowerCase()

/** The countries a typed text means, by name, code or common short form; names starting with it come first. */
export function filterCountries<T extends { code: string; name: string }>(options: T[], query: string) {
  const search = searchable(query.trim())
  if (!search) return options
  const rank = ({ code, name }: T) => {
    const shortForms = [code, ALIASES[code] ?? ''].map(searchable)
    if (shortForms.includes(search)) return 0
    const words = searchable(name)
    if (words.startsWith(search)) return 1
    return words.includes(search) ? 2 : 3
  }
  return options
    .map(option => ({ option, rank: rank(option) }))
    .filter(({ rank }) => rank < 3)
    .sort((left, right) => left.rank - right.rank)
    .map(({ option }) => option)
}

/** Every country by name, for choosing one. */
export function countryOptions(locale: string) {
  return CODES
    .map(code => ({ code, name: countryName(code, locale) }))
    .sort((left, right) => left.name.localeCompare(right.name, locale))
}
