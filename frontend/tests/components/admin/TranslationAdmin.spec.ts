import { flushPromises, mount } from '@vue/test-utils'
import TranslationAdmin from '@/components/admin/TranslationAdmin.vue'
import ConfirmDialog from '@/components/common/ConfirmDialog.vue'
import { i18n } from '@/i18n'

const apiFetch = vi.hoisted(() => vi.fn())
vi.mock('@/composables/useAuth', () => ({ useAuth: () => ({ apiFetch, apiRequest: vi.fn() }) }))

const languages = [{ code: 'en', bundled: true, flag: true }, { code: 'de', bundled: true, flag: true }, { code: 'fr', bundled: false, flag: false }]
const files = [
  { path: 'i18n/ui.de.json', language: 'de', bundled: true, inVolume: true, changed: true, database: false },
  { path: 'i18n/database.de.json', language: 'de', bundled: false, inVolume: false, changed: false, database: true },
  { path: 'i18n/ui.fr.json', language: 'fr', bundled: false, inVolume: true, changed: false, database: false },
]
const overview = { folder: '/app/data/translations', languages, files }
const entries = (language: string, file: string) => ({
  language, file,
  entries: language === 'fr'
    ? [{ key: 'save', english: 'Save', bundled: null, value: 'Enregistrer' }, { key: 'cancel', english: 'Cancel', bundled: null, value: null }]
    : [{ key: 'save', english: 'Save', bundled: 'Speichern', value: 'Speichern' }, { key: 'cancel', english: 'Cancel', bundled: null, value: null }],
})

describe('TranslationAdmin', () => {
  beforeEach(() => {
    i18n.global.locale.value = 'en'
    apiFetch.mockReset()
    apiFetch.mockImplementation(async (url: string, options?: RequestInit) => {
      if (url === '/api/admin/translations') return overview
      if (url === '/api/admin/translations/languages' && options?.method === 'POST') return { code: 'it', bundled: false, flag: false }
      const match = url.match(/^\/api\/admin\/translations\/languages\/([a-z]+)\/([a-z]+)$/)
      if (match) return entries(match[1]!, match[2]!)
      if (url === '/api/admin/translations/languages/fr' && options?.method === 'DELETE') return overview
      return overview
    })
  })

  it('shows a language’s texts beside the English ones, and saves only those changed', async () => {
    const wrapper = mount(TranslationAdmin, { global: { plugins: [i18n] } })
    await flushPromises()

    expect(wrapper.get('[data-translation-folder]').text()).toBe('/app/data/translations')
    expect((wrapper.get('[data-translation-language]').element as HTMLSelectElement).value).toBe('de')
    expect(wrapper.get('[data-translation-progress]').text()).toBe('1 of 2 translated')

    await wrapper.get('[data-translation-missing]').setValue(true)
    expect(wrapper.findAll('[data-translation-key]').map(item => item.attributes('data-translation-key'))).toEqual(['cancel'])
    await wrapper.get('[data-translation-key="cancel"] [data-translation-value]').setValue('Abbrechen')
    await wrapper.get('[data-save-translations]').trigger('click')
    await flushPromises()

    expect(apiFetch).toHaveBeenCalledWith('/api/admin/translations/languages/de/ui', expect.objectContaining({ method: 'PUT', body: '{"entries":{"cancel":"Abbrechen"}}' }))
  })

  it('compares with a language chosen, never the one edited, and English where it has no text', async () => {
    const wrapper = mount(TranslationAdmin, { global: { plugins: [i18n] } })
    await flushPromises()

    const offered = () => wrapper.findAll('[data-translation-compare] option').map(option => option.attributes('value'))
    expect(offered()).toEqual(['en', 'fr'])
    expect(wrapper.get('[data-translation-key="save"] [data-translation-compared]').text()).toBe('Save')

    await wrapper.get('[data-translation-compare]').setValue('fr')
    await flushPromises()
    expect(wrapper.get('[data-translation-key="save"] [data-translation-compared]').text()).toBe('Enregistrer')
    expect(wrapper.get('[data-translation-key="cancel"] [data-translation-compared]').text()).toBe('Cancel')

    // Editing the language compared with compares with English instead.
    await wrapper.get('[data-translation-language]').setValue('fr')
    await flushPromises()
    expect(offered()).toEqual(['en', 'de'])
    expect((wrapper.get('[data-translation-compare]').element as HTMLSelectElement).value).toBe('en')
  })

  it('keeps the files, the export and reading the folder anew on a tab of their own', async () => {
    const wrapper = mount(TranslationAdmin, { global: { plugins: [i18n] } })
    await flushPromises()

    expect(wrapper.find('[data-translation-path]').exists()).toBe(false)
    expect(wrapper.find('[data-export-all]').exists()).toBe(false)
    await wrapper.get('[data-translation-tab="files"]').trigger('click')

    // What concerns every language first, then one language with its files; choosing what to edit is for the texts only.
    expect(wrapper.findAll('[data-translation-files] > div').map(part => Object.keys(part.attributes()).find(name => name.startsWith('data-files-'))))
      .toEqual(['data-files-reload', 'data-files-upload', 'data-files-export-all', 'data-files-language'])
    expect(wrapper.find('[data-translation-compare]').exists()).toBe(false)
    expect(wrapper.find('[data-translation-edit]').exists()).toBe(false)
    expect(wrapper.find('[data-new-language-open]').exists()).toBe(true)
    expect(wrapper.find('[data-delete-language]').exists()).toBe(false)

    // Only the files of the language, the database's names among them.
    expect(wrapper.findAll('[data-translation-path]').map(item => item.attributes('data-translation-path'))).toEqual(['i18n/ui.de.json', 'i18n/database.de.json'])
    expect(wrapper.get('[data-export-language]').text()).toBe('Export Deutsch')
    await wrapper.get('[data-reload-translations]').trigger('click')
    await flushPromises()
    expect(apiFetch).toHaveBeenCalledWith('/api/admin/translations/reload', expect.objectContaining({ method: 'POST' }))
  })

  it('adds a language, and deletes one that was added', async () => {
    const wrapper = mount(TranslationAdmin, { global: { plugins: [i18n] } })
    await flushPromises()

    expect(wrapper.find('[data-new-language-dialog]').exists()).toBe(false)
    await wrapper.get('[data-new-language-open]').trigger('click')
    await wrapper.get('[data-new-language]').setValue('it')
    await wrapper.get('[data-create-language]').trigger('submit')
    await flushPromises()
    expect(apiFetch).toHaveBeenCalledWith('/api/admin/translations/languages', expect.objectContaining({ method: 'POST', body: '{"code":"it"}' }))
    expect(wrapper.find('[data-new-language-dialog]').exists()).toBe(false)

    await wrapper.get('[data-translation-tab="files"]').trigger('click')
    await wrapper.get('[data-files-language-select]').setValue('fr')
    await flushPromises()
    await wrapper.get('[data-delete-language]').trigger('click')
    await wrapper.findComponent(ConfirmDialog).vm.$emit('confirm')
    await flushPromises()
    expect(apiFetch).toHaveBeenCalledWith('/api/admin/translations/languages/fr', expect.objectContaining({ method: 'DELETE' }))
  })

  it('uploads a ZIP of files at once, and shows the language it added', async () => {
    const added = { ...overview, languages: [...languages, { code: 'it', bundled: false, flag: false }] }
    apiFetch.mockImplementation(async (url: string) => {
      if (url === '/api/admin/translations/import') return { written: ['i18n/ui.it.json', 'i18n/database.it.json'], overview: added }
      const match = url.match(/^\/api\/admin\/translations\/languages\/([a-z]+)\/([a-z]+)$/)
      return match ? entries(match[1]!, match[2]!) : overview
    })
    const wrapper = mount(TranslationAdmin, { global: { plugins: [i18n] } })
    await flushPromises()
    await wrapper.get('[data-translation-tab="files"]').trigger('click')

    const input = wrapper.get('[data-upload-archive]')
    Object.defineProperty(input.element, 'files', { value: [new File(['zip'], 'moneylog-translations-it.zip')], configurable: true })
    await input.trigger('change')
    await flushPromises()

    expect(apiFetch).toHaveBeenCalledWith('/api/admin/translations/import', expect.objectContaining({ method: 'POST', body: expect.any(FormData) }))
    expect(wrapper.findAll('[data-files-language-select] option').map(option => option.attributes('value'))).toContain('it')
  })

  it('shows the editor of a page text instead of the texts', async () => {
    const wrapper = mount(TranslationAdmin, { global: { plugins: [i18n] } })
    await flushPromises()

    await wrapper.get('[data-translation-edit]').setValue('page:help')
    await vi.waitFor(() => expect((wrapper.get('[data-page-source]').element as HTMLTextAreaElement).value).toContain('#'))

    expect(wrapper.find('[data-page-source]').exists()).toBe(true)
    expect(wrapper.find('[data-translation-key]').exists()).toBe(false)
    wrapper.unmount()
  })
})
