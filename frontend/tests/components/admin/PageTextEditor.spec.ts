import { flushPromises, mount } from '@vue/test-utils'
import PageTextEditor from '@/components/admin/PageTextEditor.vue'
import { i18n } from '@/i18n'

const apiFetch = vi.hoisted(() => vi.fn())
vi.mock('@/composables/useAuth', () => ({ useAuth: () => ({ apiFetch, apiRequest: vi.fn() }) }))

const pages: Record<string, string> = {
  'help:en': '## A {#a}\n{operatorName}',
  'help:de': '## A {#a}',
  'legal:en': '# Notice {#impressum}\n\n# Rights {#rechte}\n\n# Privacy {#datenschutz}',
}
vi.mock('@/lib/pageTexts', () => ({
  loadPage: vi.fn(async (page: string, locale: string) => ({ source: pages[`${page}:${locale}`] ?? '', locale })),
}))

async function mountEditor() {
  const wrapper = mount(PageTextEditor, { props: { language: 'de', compare: 'en', page: 'help' }, global: { plugins: [i18n] } })
  await flushPromises()
  return wrapper
}

describe('PageTextEditor', () => {
  beforeEach(() => {
    i18n.global.locale.value = 'en'
    apiFetch.mockReset()
    apiFetch.mockResolvedValue({})
  })

  it('shows the page in the language compared with beside the text and only what the text lacks', async () => {
    const wrapper = await mountEditor()

    expect((wrapper.get('[data-page-source]').element as HTMLTextAreaElement).value).toBe('## A {#a}')
    expect(wrapper.get('[data-page-compare]').text()).toContain('{operatorName}')
    expect(wrapper.find('[data-page-need="operatorName"]').exists()).toBe(true)
    expect(wrapper.find('[data-page-need="a"]').exists()).toBe(false)

    await wrapper.get('[data-page-source]').setValue('## A {#a}\n{operatorName}')
    expect(wrapper.find('[data-page-needs]').exists()).toBe(false)
  })

  it('compares with another language, while what is missing stays that of the English page', async () => {
    const wrapper = mount(PageTextEditor, { props: { language: 'en', compare: 'de', page: 'help' }, global: { plugins: [i18n] } })
    await flushPromises()

    expect(wrapper.get('[data-page-compare]').text()).toBe('## A {#a}')
    expect(wrapper.find('[data-page-needs]').exists()).toBe(false)
  })

  it('switches between the text and the one compared with, where they do not fit side by side', async () => {
    const wrapper = await mountEditor()
    const own = () => wrapper.get('[data-page-source]').element.parentElement!.className
    const other = () => wrapper.get('[data-page-compare]').element.parentElement!.className

    expect(own()).toContain('grid')
    expect(other()).toContain('hidden')
    await wrapper.get('[data-page-show-compared]').trigger('click')
    expect(own()).toContain('hidden')
    expect(other()).not.toContain(' hidden')
  })

  it('puts a mark in at the cursor', async () => {
    const wrapper = await mountEditor()
    const area = wrapper.get('[data-page-source]').element as HTMLTextAreaElement
    area.setSelectionRange(9, 9)
    await wrapper.get('[data-page-tool="toc"]').trigger('click')

    expect(area.value).toBe('## A {#a}\n[toc]')
  })

  it('makes a link in a dialog, its text the selection to begin with, to a section of a page', async () => {
    const wrapper = await mountEditor()
    const area = wrapper.get('[data-page-source]').element as HTMLTextAreaElement
    area.setSelectionRange(3, 4)
    await wrapper.get('[data-page-tool="link"]').trigger('click')

    expect((wrapper.get('[data-page-link-text]').element as HTMLInputElement).value).toBe('A')
    expect(wrapper.get('[data-page-link-insert]').attributes('disabled')).toBeDefined()
    await wrapper.get('[data-page-link-target]').setValue('/impressum')
    await flushPromises()
    expect(wrapper.findAll('[data-page-link-anchor] option').map(option => option.attributes('value'))).toEqual(['', 'impressum', 'rechte', 'datenschutz'])
    await wrapper.get('[data-page-link-anchor]').setValue('rechte')
    await wrapper.get('[data-page-link-dialog]').trigger('submit')
    await flushPromises()

    expect(area.value).toBe('## [A](/impressum#rechte) {#a}')
    expect(wrapper.find('[data-page-link-dialog]').exists()).toBe(false)
  })

  it('links to an address typed in instead of a page', async () => {
    const wrapper = await mountEditor()
    const area = wrapper.get('[data-page-source]').element as HTMLTextAreaElement
    area.setSelectionRange(9, 9)
    await wrapper.get('[data-page-tool="link"]').trigger('click')
    await wrapper.get('[data-page-link-text]').setValue('Beispiel')
    await wrapper.get('[data-page-link-to="address"]').setValue(true)
    await wrapper.get('[data-page-link-address]').setValue('https://example.org')
    await wrapper.get('[data-page-link-dialog]').trigger('submit')
    await flushPromises()

    expect(area.value).toBe('## A {#a}[Beispiel](https://example.org)')
  })

  it('puts a value chosen from the known names in at the cursor', async () => {
    const wrapper = await mountEditor()
    const area = wrapper.get('[data-page-source]').element as HTMLTextAreaElement
    area.setSelectionRange(3, 3)
    await wrapper.get('[data-page-tool="value"]').trigger('click')
    const names = wrapper.findAll('[data-page-value]').map(item => item.attributes('data-page-value'))
    expect(names).toEqual(['operatorName', 'address', 'contactEmail', 'hostingProvider', 'mailProvider', 'termsDate', 'services'])
    await wrapper.get('[data-page-value="contactEmail"]').trigger('click')
    await flushPromises()

    expect(area.value).toBe('## {contactEmail}A {#a}')
    expect(wrapper.find('[data-page-values]').exists()).toBe(false)
  })

  it('drops a load overtaken by another language, and saves to the file of the text it shows', async () => {
    let release!: () => void
    const slow = new Promise<void>(resolve => { release = resolve })
    const loadPage = vi.mocked((await import('@/lib/pageTexts')).loadPage)
    loadPage.mockImplementation(async (page: string, locale: string) => {
      if (locale === 'de') await slow
      return { source: pages[`${page}:${locale}`] ?? `${page} in ${locale}`, locale }
    })
    try {
      const wrapper = mount(PageTextEditor, { props: { language: 'de', compare: 'en', page: 'help' }, global: { plugins: [i18n] } })
      await wrapper.setProps({ language: 'fr' })
      await flushPromises()
      release()
      await flushPromises()

      expect((wrapper.get('[data-page-source]').element as HTMLTextAreaElement).value).toBe('help in fr')
      await wrapper.get('[data-page-save]').trigger('click')
      await flushPromises()
      const [url, options] = apiFetch.mock.calls[0]!
      expect(url).toBe('/api/admin/translations/file?path=i18n%2Fhelp.fr.md')
      expect(await (options.body.get('file') as File).text()).toBe('help in fr')
    } finally {
      loadPage.mockImplementation(async (page: string, locale: string) => ({ source: pages[`${page}:${locale}`] ?? '', locale }))
    }
  })

  it('saves the text as the language’s file', async () => {
    const wrapper = await mountEditor()
    await wrapper.get('[data-page-source]').setValue('## A {#a}\nnew')
    await wrapper.get('[data-page-save]').trigger('click')
    await flushPromises()

    const [url, options] = apiFetch.mock.calls[0]!
    expect(url).toBe('/api/admin/translations/file?path=i18n%2Fhelp.de.md')
    expect(options.method).toBe('PUT')
    expect(await (options.body.get('file') as File).text()).toBe('## A {#a}\nnew')
    expect(wrapper.emitted('saved')).toHaveLength(1)
  })
})
