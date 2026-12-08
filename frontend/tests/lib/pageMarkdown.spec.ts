import { LOGOS, pageNeeds, parsePage, tableOfContents, type Block } from '@/lib/pageMarkdown'

describe('pageMarkdown', () => {
  it('parses headings with anchors', () => {
    const blocks = parsePage('## Overview {#overview}\n[↑]')
    expect(blocks).toHaveLength(1)
    expect(blocks[0]).toMatchObject({ kind: 'heading', level: 2, anchor: 'overview', top: true })
  })

  it('parses paragraphs, lists, bold, italic, links', () => {
    const blocks = parsePage('A **b** *c* [d](/help#x)\n\n- one\n- two')
    expect(blocks).toHaveLength(2)
    expect(blocks[0]).toEqual({
      kind: 'paragraph',
      inline: [
        { kind: 'text', text: 'A ' },
        { kind: 'strong', children: [{ kind: 'text', text: 'b' }] },
        { kind: 'text', text: ' ' },
        { kind: 'em', children: [{ kind: 'text', text: 'c' }] },
        { kind: 'text', text: ' ' },
        { kind: 'link', href: '/help#x', children: [{ kind: 'text', text: 'd' }] },
      ],
    })
    expect(blocks[1]).toMatchObject({ kind: 'list' })
    expect((blocks[1] as Extract<Block, { kind: 'list' }>).items).toHaveLength(2)
  })

  it('keeps unsafe input as text', () => {
    for (const source of ['<script>x</script>', '[x](javascript:alert(1))', '[x](data:text/html,1)']) {
      const [block] = parsePage(source)
      expect(block.kind).toBe('paragraph')
      const inline = (block as Extract<Block, { kind: 'paragraph' }>).inline
      expect(inline.some(i => i.kind === 'link')).toBe(false)
      expect(inline.map(i => (i.kind === 'text' ? i.text : '')).join('')).toBe(source)
    }
  })

  it('links only to this site, anchors, https and mail', () => {
    const inlineOf = (source: string) => (parsePage(source)[0] as Extract<Block, { kind: 'paragraph' }>).inline
    for (const href of ['http://a.b', '//a.b', '/\\a.b']) {
      const inline = inlineOf(`[x](${href})`)
      expect(inline.some(i => i.kind === 'link')).toBe(false)
      expect(inline.map(i => (i.kind === 'text' ? i.text : '')).join('')).toBe(`[x](${href})`)
    }
    for (const href of ['https://a.b', '/help#x', '#x', 'mailto:a@b.c']) {
      expect(inlineOf(`[x](${href})`)).toEqual([{ kind: 'link', href, children: [{ kind: 'text', text: 'x' }] }])
    }
  })

  it('reads values and conditions', () => {
    const [block] = parsePage('Run by {operatorName}{if mailProvider} via {mailProvider}{end}.')
    expect((block as Extract<Block, { kind: 'paragraph' }>).inline).toEqual([
      { kind: 'text', text: 'Run by ' },
      { kind: 'value', name: 'operatorName' },
      { kind: 'if', name: 'mailProvider', children: [{ kind: 'text', text: ' via ' }, { kind: 'value', name: 'mailProvider' }] },
      { kind: 'text', text: '.' },
    ])
  })

  it('lists what a page needs', () => {
    expect(pageNeeds('## A {#a}\n{operatorName} {if mailProvider}{mailProvider}{end}\n## B {#b}'))
      .toEqual({ anchors: ['a', 'b'], values: ['operatorName', 'mailProvider'] })
  })

  it('an unknown logo or value is text', () => {
    expect(parsePage('![acme]')).toEqual([{ kind: 'paragraph', inline: [{ kind: 'text', text: '![acme]' }] }])
    expect(parsePage('{nope}')).toEqual([{ kind: 'paragraph', inline: [{ kind: 'text', text: '{nope}' }] }])
  })

  it('reads a known logo line and the table of contents', () => {
    // One added to LOGOS is read like this one.
    LOGOS.acme = { src: '/acme.svg', alt: 'Acme' }
    const blocks = parsePage('[toc]\n\n## One {#one}\n\n![acme] Thanks')
    expect(blocks[0]).toEqual({ kind: 'toc' })
    expect(blocks[2]).toEqual({ kind: 'logo', name: 'acme', inline: [{ kind: 'text', text: 'Thanks' }] })
    expect(tableOfContents(blocks)).toEqual([{ anchor: 'one', text: 'One' }])
    expect(pageNeeds('![acme] {operatorName}')).toEqual({ anchors: [], values: ['operatorName'] })
    delete LOGOS.acme
  })

  it("shows TMDB's logo, which the privacy policy all Log apps share names", () => {
    expect(parsePage('![tmdb] Thanks')[0]).toEqual({ kind: 'logo', name: 'tmdb', inline: [{ kind: 'text', text: 'Thanks' }] })
  })
})
