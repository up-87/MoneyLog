import { browserCountry } from '@/lib/browserCountry'
import { timeZoneCountry } from '@/lib/timeZoneCountry'

describe('the browser\'s country', () => {
  const zone = (timeZone: string) => vi.spyOn(Intl.DateTimeFormat.prototype, 'resolvedOptions')
    .mockReturnValue({ timeZone } as Intl.ResolvedDateTimeFormatOptions)
  const languages = (list: string[]) => vi.spyOn(navigator, 'languages', 'get').mockReturnValue(list)

  afterEach(() => vi.restoreAllMocks())

  it('knows time zones by their current and their old names, and none for UTC', () => {
    expect(timeZoneCountry('Europe/Berlin')).toBe('DE')
    expect(timeZoneCountry('Europe/Vienna')).toBe('AT')
    expect(timeZoneCountry('Asia/Calcutta')).toBe('IN')
    expect(timeZoneCountry('UTC')).toBeUndefined()
  })

  it('takes the time zone before the browser\'s languages, which often name another country', () => {
    zone('Europe/Vienna')
    languages(['en-US', 'de'])
    expect(browserCountry()).toBe('AT')
  })

  it('falls back to the languages when the time zone names no country', () => {
    zone('UTC')
    languages(['de', 'de-CH'])
    expect(browserCountry()).toBe('CH')
  })
})
