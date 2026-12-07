import { mount } from '@vue/test-utils'
import LocalizedDateInput from '@/components/common/LocalizedDateInput.vue'
import { i18n } from '@/i18n'

const global = { plugins: [i18n] }

describe('LocalizedDateInput', () => {
  beforeEach(() => {
    i18n.global.locale.value = 'en'
  })

  it('shows and emits German dates while retaining ISO values', async () => {
    const wrapper = mount(LocalizedDateInput, {
      props: { modelValue: '1990-05-12', locale: 'de' },
      global,
    })
    const input = wrapper.get('input')

    expect((input.element as HTMLInputElement).value).toBe('12.05.1990')
    await input.setValue('13.06.1991')
    await input.trigger('change')
    expect(wrapper.emitted('update:modelValue')?.at(-1)).toEqual(['1991-06-13'])
  })

  it('marks impossible dates as invalid without emitting them', async () => {
    const wrapper = mount(LocalizedDateInput, {
      props: { modelValue: undefined, locale: 'en' },
      global,
    })
    const input = wrapper.get('input')

    await input.setValue('02/31/1990')
    await input.trigger('change')
    expect(input.attributes('aria-invalid')).toBe('true')
    expect(wrapper.emitted('update:modelValue')).toBeUndefined()
  })

  it('uses the input locale for the format in the invalid-date message', async () => {
    const wrapper = mount(LocalizedDateInput, { props: { locale: 'de' }, global })
    const input = wrapper.get('input')
    await input.setValue('31.02.1990')
    await input.trigger('change')
    expect((input.element as HTMLInputElement).validationMessage).toContain(i18n.global.t('dateFormat', {}, { locale: 'de' }))
  })

  it('marks a date past the latest allowed as invalid', async () => {
    const wrapper = mount(LocalizedDateInput, { props: { locale: 'en', max: '2024-05-01' }, global })
    const input = wrapper.get('input')
    await input.setValue('05/02/2024')
    await input.trigger('change')
    expect(input.attributes('aria-invalid')).toBe('true')
    expect(wrapper.emitted('update:modelValue')).toBeUndefined()
  })

  it('also takes a date picked from the calendar, which shows the typed one', async () => {
    const wrapper = mount(LocalizedDateInput, { props: { modelValue: '1990-05-12', locale: 'de' }, global, attachTo: document.body })

    await wrapper.get('[data-open-calendar]').trigger('click')
    const calendar = document.querySelector<HTMLElement>('[data-calendar]')!
    expect(calendar.querySelector('[data-calendar-month]')!.textContent).toBe('May 1990')
    expect(calendar.querySelector('[data-calendar-day="1990-05-12"]')!.getAttribute('aria-pressed')).toBe('true')
    calendar.querySelector<HTMLElement>('[data-calendar-day="1990-05-20"]')!.click()
    await wrapper.vm.$nextTick()

    expect(wrapper.emitted('update:modelValue')?.at(-1)).toEqual(['1990-05-20'])
    expect((wrapper.get('input[type="text"]').element as HTMLInputElement).value).toBe('20.05.1990')
    expect(document.querySelector('[data-calendar]')).toBeNull()
    wrapper.unmount()
  })
})
