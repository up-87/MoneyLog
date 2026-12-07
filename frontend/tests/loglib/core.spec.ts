import { createRatingValues, getSystemTheme, getTheme, nextRatingValue, toggleTheme } from '@up-87/loglib'
import { HttpError as SharedHttpError, readResponse as sharedReadResponse, formatDate as sharedFormatDate, reloadOnce as sharedReloadOnce } from '@up-87/loglib'
import { HttpError, readResponse } from '@/lib/httpResponse'
import { formatDate, parseDateInput, todayIso } from '@/lib/dateFormat'
import { reloadOnce } from '@/lib/reloadOnce'
import { useClickOutside, useNotice, useWhilePending, loadPublicPeer } from '@up-87/loglib'
import { useClickOutside as localClickOutside } from '@/composables/useClickOutside'
import { useNotice as localNotice } from '@/composables/useNotice'
import { useWhilePending as localWhilePending } from '@/composables/useWhilePending'
import { loadPublicPeer as localLoadPublicPeer, servicesName } from '@/composables/usePeer'

describe('LogLib adapters', () => {
  it('uses the shared implementations and the same HTTP error class', () => {
    expect(HttpError).toBe(SharedHttpError)
    expect(readResponse).toBe(sharedReadResponse)
    expect(formatDate).toBe(sharedFormatDate)
    expect(reloadOnce).toBe(sharedReloadOnce)
    expect(localClickOutside).toBe(useClickOutside)
    expect(localNotice).toBe(useNotice)
    expect(localWhilePending).toBe(useWhilePending)
    expect(localLoadPublicPeer).toBe(loadPublicPeer)
  })

  it('keeps MoneyLog as the service name with and without a peer', () => {
    const join = (own: string, other: string) => `${own} and ${other}`
    expect(servicesName({ enabled: false, peerName: 'MediaLog' }, join)).toBe('MoneyLog')
    expect(servicesName({ enabled: true }, join)).toBe('MoneyLog')
    expect(servicesName({ enabled: true, peerName: 'MediaLog' }, join)).toBe('MoneyLog and MediaLog')
    expect(servicesName({ enabled: true, peerName: 'MediaLog', members: [
      { name: 'MediaLog', url: '', termsUrl: '', privacyUrl: '' },
      { name: 'PlaceLog', url: '', termsUrl: '', privacyUrl: '' },
    ] }, join)).toBe('MoneyLog, MediaLog and PlaceLog')
  })

  it('retains empty and invalid date handling and local today formatting', () => {
    expect(parseDateInput('  ', 'en')).toBeUndefined()
    expect(parseDateInput('02/29/2025', 'en')).toBeNull()
    expect(parseDateInput('02/29/2024', 'en')).toBe('2024-02-29')
    expect(todayIso(new Date(2026, 0, 2))).toBe('2026-01-02')
  })
})

describe('LogLib theme helpers', () => {
  it('uses a stored theme before the system preference', () => {
    expect(getTheme('good-vibes', false)).toBe('good-vibes')
  })

  it('uses the system preference when no valid theme is stored', () => {
    expect(getTheme(null, false)).toBe('light')
    expect(getTheme('unexpected', true)).toBe('dark')
  })

  it('follows system changes only while no theme has been saved', () => {
    expect(getSystemTheme(null, true)).toBe('dark')
    expect(getSystemTheme('light', true)).toBeUndefined()
  })

  it('toggles between light and dark from every theme', () => {
    expect(toggleTheme('light')).toBe('dark')
    expect(toggleTheme('dark')).toBe('light')
    expect(toggleTheme('good-vibes')).toBe('dark')
  })
})

describe('LogLib rating helpers', () => {
  it('creates stepped values from zero through the maximum', () => {
    expect(createRatingValues(2, 0.5)).toEqual([0, 0.5, 1, 1.5, 2])
  })

  it('rejects rating ranges that cannot be represented in equal steps', () => {
    expect(() => createRatingValues(2, 0)).toThrow(RangeError)
    expect(() => createRatingValues(2, 0.3)).toThrow(RangeError)
  })

  it('moves one step for each supported arrow key and stops at the endpoints', () => {
    const values = createRatingValues(1, 0.5)
    expect(nextRatingValue(0.5, 'ArrowRight', values)).toBe(1)
    expect(nextRatingValue(0.5, 'ArrowUp', values)).toBe(1)
    expect(nextRatingValue(0.5, 'ArrowLeft', values)).toBe(0)
    expect(nextRatingValue(0.5, 'ArrowDown', values)).toBe(0)
    expect(nextRatingValue(1, 'ArrowRight', values)).toBe(1)
    expect(nextRatingValue(0, 'ArrowLeft', values)).toBe(0)
    expect(nextRatingValue(0.5, 'Enter', values)).toBeUndefined()
  })
})