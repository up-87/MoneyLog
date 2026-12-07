import { mount } from '@vue/test-utils'
import DateCalendar from '@/components/common/DateCalendar.vue'
import { i18n } from '@/i18n'

function open(props: { modelValue?: string; min?: string; max?: string; partial?: boolean }) {
  return mount(DateCalendar, { props, global: { plugins: [i18n] }, attachTo: document.body })
}
const panel = () => document.querySelector<HTMLElement>('[data-calendar]')!
const day = (iso: string) => panel().querySelector<HTMLButtonElement>(`[data-calendar-day="${iso}"]`)!

describe('DateCalendar', () => {
  beforeEach(() => {
    i18n.global.locale.value = 'en'
  })

  it('starts the week on Monday and puts the first of the month on its weekday', async () => {
    const wrapper = open({ modelValue: '2024-05-15' })
    await wrapper.vm.$nextTick()
    const weekdays = [...panel().querySelectorAll('[data-calendar-weekday]')].map(weekday => weekday.textContent)
    expect(weekdays).toEqual(['Mon', 'Tue', 'Wed', 'Thu', 'Fri', 'Sat', 'Sun'])
    // May 1, 2024 was a Wednesday: two empty places before it.
    const cells = [...panel().querySelector('[role="grid"]')!.children].slice(7)
    expect(cells.slice(0, 3).map(cell => cell.getAttribute('data-calendar-day'))).toEqual([null, null, '2024-05-01'])
    wrapper.unmount()

    i18n.global.locale.value = 'de'
    const german = open({ modelValue: '2024-05-15' })
    await german.vm.$nextTick()
    expect(panel().querySelector('[data-calendar-weekday]')!.textContent).toBe('Mo')
    german.unmount()
  })

  it('picks a day, moves by month and by keys, and keeps to the days allowed', async () => {
    const wrapper = open({ modelValue: '2024-05-31', max: '2024-06-10' })
    await wrapper.vm.$nextTick()
    day('2024-05-20').click()
    expect(wrapper.emitted('pick')).toEqual([['2024-05-20']])

    panel().querySelector<HTMLElement>('[data-calendar-next]')!.click()
    await wrapper.vm.$nextTick()
    expect(panel().querySelector('[data-calendar-month]')!.textContent).toBe('June 2024')
    // Past the latest day nothing can be picked, nor a later month opened.
    expect(day('2024-06-11').disabled).toBe(true)
    expect(panel().querySelector<HTMLButtonElement>('[data-calendar-next]')!.disabled).toBe(true)

    day('2024-06-10').dispatchEvent(new KeyboardEvent('keydown', { key: 'PageUp', bubbles: true }))
    await wrapper.vm.$nextTick()
    await wrapper.vm.$nextTick()
    expect(panel().querySelector('[data-calendar-month]')!.textContent).toBe('May 2024')
    expect(document.activeElement).toBe(day('2024-05-10'))
    wrapper.unmount()
  })

  it('moves a year at a time with the double arrows and with Shift and Page Up or Down', async () => {
    const wrapper = open({ modelValue: '2024-02-29' })
    await wrapper.vm.$nextTick()
    panel().querySelector<HTMLElement>('[data-calendar-previous-year]')!.click()
    await wrapper.vm.$nextTick()
    // February 2023 has no 29th: its last day.
    expect(panel().querySelector('[data-calendar-month]')!.textContent).toBe('February 2023')
    expect(day('2023-02-28')).not.toBeNull()

    day('2023-02-28').dispatchEvent(new KeyboardEvent('keydown', { key: 'PageDown', shiftKey: true, bubbles: true }))
    await wrapper.vm.$nextTick()
    await wrapper.vm.$nextTick()
    expect(panel().querySelector('[data-calendar-month]')!.textContent).toBe('February 2024')
    expect(document.activeElement).toBe(day('2024-02-28'))
    wrapper.unmount()
  })

  it('goes from the title to the months and the years, and back to the days of the month picked', async () => {
    const wrapper = open({ modelValue: '2024-05-15', min: '1985-03-01', max: '2024-06-10' })
    await wrapper.vm.$nextTick()
    panel().querySelector<HTMLElement>('[data-calendar-month]')!.click()
    await wrapper.vm.$nextTick()
    await wrapper.vm.$nextTick()
    const month = (index: number) => panel().querySelector<HTMLButtonElement>(`[data-calendar-pick-month="${index}"]`)!
    expect(panel().querySelector('[data-calendar-year]')!.textContent).toBe('2024')
    expect(month(4).textContent).toBe('May')
    expect(document.activeElement).toBe(month(4))
    // Months past the latest day cannot be opened.
    expect(month(6).disabled).toBe(true)

    panel().querySelector<HTMLElement>('[data-calendar-year]')!.click()
    await wrapper.vm.$nextTick()
    await wrapper.vm.$nextTick()
    const year = (value: number) => panel().querySelector<HTMLButtonElement>(`[data-calendar-pick-year="${value}"]`)!
    expect(panel().querySelector('[data-calendar-years]')!.textContent).toBe('2016–2027')
    expect(year(2025).disabled).toBe(true)
    for (let page = 0; page < 3; page++) {
      panel().querySelector<HTMLElement>('[data-calendar-previous-years]')!.click()
      await wrapper.vm.$nextTick()
    }
    expect(panel().querySelector('[data-calendar-years]')!.textContent).toBe('1980–1991')
    expect(year(1984).disabled).toBe(true)
    // Before the earliest year there is nothing further back.
    expect(panel().querySelector<HTMLButtonElement>('[data-calendar-previous-years]')!.disabled).toBe(true)

    year(1990).click()
    await wrapper.vm.$nextTick()
    await wrapper.vm.$nextTick()
    expect(panel().querySelector('[data-calendar-year]')!.textContent).toBe('1990')
    month(0).click()
    await wrapper.vm.$nextTick()
    await wrapper.vm.$nextTick()
    expect(panel().querySelector('[data-calendar-month]')!.textContent).toBe('January 1990')
    expect(document.activeElement).toBe(day('1990-01-15'))
    wrapper.unmount()
  })

  it('steps back from the years and the months with Escape before it closes', async () => {
    const wrapper = open({ modelValue: '2024-05-15' })
    await wrapper.vm.$nextTick()
    panel().querySelector<HTMLElement>('[data-calendar-month]')!.click()
    await wrapper.vm.$nextTick()
    panel().querySelector<HTMLElement>('[data-calendar-year]')!.click()
    await wrapper.vm.$nextTick()
    const escape = () => panel().dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }))
    escape()
    await wrapper.vm.$nextTick()
    expect(panel().querySelector('[data-calendar-year]')).not.toBeNull()
    escape()
    await wrapper.vm.$nextTick()
    expect(panel().querySelector('[data-calendar-month]')!.textContent).toBe('May 2024')
    expect(wrapper.emitted('close')).toBeUndefined()
    escape()
    expect(wrapper.emitted('close')).toHaveLength(1)
    wrapper.unmount()
  })

  it('closes on Escape and on a click elsewhere', async () => {
    const wrapper = open({})
    await wrapper.vm.$nextTick()
    panel().dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }))
    document.body.dispatchEvent(new Event('pointerdown', { bubbles: true }))
    expect(wrapper.emitted('close')).toHaveLength(2)
    wrapper.unmount()
  })

  it('offers a whole month or year only when partial dates are allowed', async () => {
    const plain = open({ modelValue: '2024-05-15' })
    await plain.vm.$nextTick()
    expect(panel().querySelector('[data-calendar-whole-month]')).toBeNull()
    plain.unmount()

    const wrapper = open({ modelValue: '2024-05-15', partial: true })
    await wrapper.vm.$nextTick()
    const wholeMonth = panel().querySelector<HTMLElement>('[data-calendar-whole-month]')!
    expect(wholeMonth.textContent).toBe('May 2024')
    wholeMonth.click()
    expect(wrapper.emitted('pickPartial')).toEqual([['2024-05-01', 'MONTH']])

    panel().querySelector<HTMLElement>('[data-calendar-month]')!.click()
    await wrapper.vm.$nextTick()
    expect(panel().querySelector('[data-calendar-whole-month]')).toBeNull()
    panel().querySelector<HTMLElement>('[data-calendar-whole-year]')!.click()
    expect(wrapper.emitted('pickPartial')?.[1]).toEqual(['2024-01-01', 'YEAR'])
    wrapper.unmount()
  })

  it('starts at today for an empty field', async () => {
    const wrapper = open({ modelValue: '' })
    await wrapper.vm.$nextTick()
    const today = new Date()
    expect(panel().querySelector('[data-calendar-month]')!.textContent)
      .toBe(new Intl.DateTimeFormat('en', { month: 'long', year: 'numeric' }).format(today))
    wrapper.unmount()
  })
})
