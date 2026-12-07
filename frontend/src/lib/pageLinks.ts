/** The pages a page's text may link to, by their address in MoneyLog. */
export const LINK_TARGETS: readonly string[] = [
  '/',
  '/profile',
  '/settings',
  '/help',
  '/impressum',
  '/nutzungsbedingungen',
]

/** What the editor's buttons put into a text. */
export type Marker =
  | { kind: 'heading'; anchor: string }
  | { kind: 'bold' | 'italic' | 'list' | 'top' | 'toc' }
  | { kind: 'link'; href: string; text?: string }
  | { kind: 'logo'; name: string }
  | { kind: 'value'; name: string }

/**
 * Puts [marker] into [text] where [start] to [end] is selected, around the selection where it has
 * one, and returns the new text with the cursor behind what was put in.
 */
export function insertMarker(text: string, start: number, end: number, marker: Marker): { text: string; cursor: number } {
  const selected = text.slice(start, end)
  let piece: string
  let alone = true
  switch (marker.kind) {
    case 'bold': piece = `**${selected}**`; alone = false; break
    case 'italic': piece = `*${selected}*`; alone = false; break
    case 'link': piece = `[${marker.text || selected || marker.href}](${marker.href})`; alone = false; break
    case 'value': piece = `{${marker.name}}`; alone = false; break
    case 'list': piece = `- ${selected}`; break
    case 'heading': piece = `## ${selected || 'Title'}${marker.anchor ? ` {#${marker.anchor}}` : ''}`; break
    case 'logo': piece = `![${marker.name}] ${selected}`.trimEnd(); break
    case 'top': piece = '[↑]'; break
    case 'toc': piece = '[toc]'; break
  }
  // Marks that stand on their own begin and end a line.
  const before = alone && start > 0 && text[start - 1] !== '\n' ? '\n' : ''
  const after = alone && end < text.length && text[end] !== '\n' ? '\n' : ''
  const inserted = before + piece + after
  return { text: text.slice(0, start) + inserted + text.slice(end), cursor: start + inserted.length }
}
