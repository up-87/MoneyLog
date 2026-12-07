import { mount } from '@vue/test-utils'
import PageText from '@/components/common/PageText.vue'
import { i18n } from '@/i18n'
import de from '@/i18n/de/messages.json'

function mountPage(source: string, values = {}, locale = 'en') {
  i18n.global.locale.value = locale as 'en'
  return mount(PageText, { props: { source, values }, global: { plugins: [i18n] } })
}

describe('PageText', () => {
  afterEach(() => { i18n.global.locale.value = 'en' })

  it('renders the table of contents from the level-2 headings', () => {
    const wrapper = mountPage('[toc]\n\n## One {#one}\n\n## Two {#two}')
    const links = wrapper.findAll('nav.toc[aria-label="Contents"] ol li a')
    expect(links.map(a => a.attributes('href'))).toEqual(['#one', '#two'])
    expect(links.map(a => a.text())).toEqual(['One', 'Two'])
  })

  it("renders a section head with the top link in the reader's language", () => {
    const wrapper = mountPage('## One {#one}\n[↑]\nText\n\n## Two {#two}\n[↑]\nMore', {}, 'de')
    expect(wrapper.findAll('section')).toHaveLength(2)
    expect(wrapper.get('section').attributes('aria-labelledby')).toBe('one')
    const head = wrapper.get('section .section-head')
    expect(head.get('h2').attributes('id')).toBe('one')
    expect(head.get('a.to-top').attributes('href')).toBe('#')
    expect(head.get('a.to-top').attributes('data-to-top')).toBeDefined()
    expect(head.get('a.to-top').text()).toBe(`↑ ${de.backToTop}`)
    expect(wrapper.get('section').text()).toContain('Text')
  })

  it('shows "not given" for an empty value and a mailto link for the contact', () => {
    const empty = mountPage('By {operatorName}')
    expect(empty.text()).toContain('[not given yet]')
    const full = mountPage('Write to {contactEmail}\n\n{address}', { contactEmail: 'a@b.de', address: 'Street 1\nTown' })
    expect(full.get('a').attributes('href')).toBe('mailto:a@b.de')
    expect(full.findAll('br')).toHaveLength(1)
    expect(full.text()).toContain('Street 1')
  })

  it('renders nothing as HTML', () => {
    const wrapper = mountPage('<b>x</b>')
    expect(wrapper.find('b').exists()).toBe(false)
    expect(wrapper.text()).toBe('<b>x</b>')
  })
})
