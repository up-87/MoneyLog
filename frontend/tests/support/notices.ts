import { useNotice } from '@/composables/useNotice'

/** The confirmations shown so far, e.g. "Saved.", which appear at the bottom of the window. */
export function noticeTexts() {
  return useNotice().notices.value.map(notice => notice.text)
}
