export { formatDate, formatDateInput, parseDateInput, type DatePrecision } from '@up-87/loglib'

/** Today in the user's own time zone, as the API takes dates. */
export function todayIso(today = new Date()) {
  return `${today.getFullYear()}-${String(today.getMonth() + 1).padStart(2, '0')}-${String(today.getDate()).padStart(2, '0')}`
}
