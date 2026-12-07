<script lang="ts">
import { defineComponent, h, type PropType, type VNode, type VNodeChild } from 'vue'
import { useI18n } from 'vue-i18n'
import { LOGOS, parsePage, tableOfContents, type Block, type Inline, type PageValues } from '../../lib/pageMarkdown'

/**
 * A page's Markdown text as the reader sees it. It is built from text only, never from HTML, so
 * whatever the administrator writes cannot add markup. Values such as who runs MoneyLog come in
 * as `values`; one still missing reads as "not given".
 */
export default defineComponent({
  name: 'PageText',
  props: {
    source: { type: String, required: true },
    values: { type: Object as PropType<PageValues>, default: () => ({}) },
  },
  setup(props) {
    const { t } = useI18n()

    function inline(parts: Inline[]): VNodeChild[] {
      return parts.map((part): VNodeChild => {
        switch (part.kind) {
          case 'text': return part.text
          case 'strong': return h('strong', inline(part.children))
          case 'em': return h('em', inline(part.children))
          case 'link': return h('a', { href: part.href }, inline(part.children))
          case 'break': return h('br')
          case 'if': return props.values[part.name] ? inline(part.children) : null
          case 'value': return value(part.name)
        }
      })
    }

    function value(name: keyof PageValues): VNodeChild {
      const given = props.values[name]
      if (!given) return t('legalNotGiven')
      if (name === 'contactEmail') return h('a', { href: `mailto:${given}` }, given)
      if (name === 'address') {
        return given.split('\n').filter(Boolean).flatMap((line, index) => index ? [h('br'), line] : [line])
      }
      return given
    }

    const topLink = () => h('a', { href: '#', class: 'to-top', 'data-to-top': '' }, `↑ ${t('backToTop')}`)

    function block(item: Block, blocks: Block[]): VNode {
      switch (item.kind) {
        case 'heading': {
          const heading = h(`h${item.level}`, { id: item.anchor }, inline(item.inline))
          return item.top && item.level === 2 ? h('div', { class: 'section-head' }, [heading, topLink()]) : heading
        }
        case 'paragraph': return h('p', inline(item.inline))
        case 'list': return h('ul', item.items.map(entry => h('li', inline(entry))))
        case 'toc': return h('nav', { class: 'toc', 'aria-label': 'Contents' }, [
          h('ol', tableOfContents(blocks).map(entry => h('li', h('a', { href: `#${entry.anchor}` }, entry.text)))),
        ])
        case 'top': return h('div', topLink())
        case 'logo': {
          const logo = LOGOS[item.name]
          return h('p', { class: 'flex items-center gap-4' }, [
            h('img', { src: logo.src, alt: logo.alt, class: 'h-10 w-auto shrink-0', 'data-logo': item.name }),
            ...inline(item.inline),
          ])
        }
      }
    }

    return () => {
      const blocks = parsePage(props.source)
      const result: VNode[] = []
      let section: { anchor: string; children: VNode[] } | undefined
      const close = () => {
        if (section) result.push(h('section', { 'aria-labelledby': section.anchor }, section.children))
        section = undefined
      }
      for (const item of blocks) {
        const node = block(item, blocks)
        if (item.kind === 'heading' && item.level === 2 && item.top && item.anchor) {
          close()
          section = { anchor: item.anchor, children: [node] }
        } else if (section) section.children.push(node)
        else result.push(node)
      }
      close()
      return result
    }
  },
})
</script>
