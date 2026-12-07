import { insertMarker } from '@/lib/pageLinks'

describe('insertMarker', () => {
  it('wraps a selection in emphasis and puts the cursor behind it', () => {
    expect(insertMarker('ab', 0, 2, { kind: 'bold' })).toEqual({ text: '**ab**', cursor: 6 })
    expect(insertMarker('ab', 0, 2, { kind: 'italic' })).toEqual({ text: '*ab*', cursor: 4 })
  })

  it('makes the selection a link', () => {
    expect(insertMarker('ab', 0, 2, { kind: 'link', href: '/help#x' })).toEqual({ text: '[ab](/help#x)', cursor: 13 })
    expect(insertMarker('ab', 0, 2, { kind: 'link', href: '/help', text: 'Hilfe' })).toEqual({ text: '[Hilfe](/help)', cursor: 14 })
  })

  it('writes a heading with its anchor on a line of its own', () => {
    expect(insertMarker('', 0, 0, { kind: 'heading', anchor: 'anchor' })).toEqual({ text: '## Title {#anchor}', cursor: 18 })
    expect(insertMarker('ab', 2, 2, { kind: 'top' })).toEqual({ text: 'ab\n[↑]', cursor: 6 })
  })

  it('puts a value where the cursor is', () => {
    expect(insertMarker('a b', 2, 2, { kind: 'value', name: 'address' })).toEqual({ text: 'a {address}b', cursor: 11 })
  })
})
