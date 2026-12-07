import { i18n } from '@/i18n'
import { installFormValidation, validationMessage } from '@/lib/formValidation'

describe('formValidation', () => {
  beforeAll(() => installFormValidation())
  beforeEach(() => {
    document.body.innerHTML = ''
    i18n.global.locale.value = 'de'
  })

  it('names the problem in the app language', () => {
    const input = document.createElement('input')
    input.required = true
    expect(validationMessage(input)).toBe('Bitte fülle dieses Feld aus.')
    input.type = 'email'
    input.value = 'not-an-address'
    expect(validationMessage(input)).toBe('Bitte gib eine gültige E-Mail-Adresse ein.')
    i18n.global.locale.value = 'en'
    const select = document.createElement('select')
    select.required = true
    expect(validationMessage(select)).toBe('Please choose an option.')
  })

  it('uses the current locale on each validation call and preserves custom messages', () => {
    const input = document.createElement('input')
    input.required = true
    expect(validationMessage(input)).toBe('Bitte fülle dieses Feld aus.')
    i18n.global.locale.value = 'en'
    expect(validationMessage(input)).toBe('Please fill in this field.')
    input.value = 'valid'
    input.setCustomValidity('Custom error')
    expect(validationMessage(input)).toBe('Custom error')
  })

  it('shows its own hint instead of the browser bubble and clears it on input', () => {
    const form = document.createElement('form')
    const input = document.createElement('input')
    input.required = true
    form.append(input)
    document.body.append(form)

    const event = new Event('invalid', { cancelable: true })
    input.dispatchEvent(event)

    expect(event.defaultPrevented).toBe(true)
    const tip = document.querySelector('[role="alert"]')!
    expect(tip.textContent).toBe('Bitte fülle dieses Feld aus.')
    expect(input.getAttribute('aria-invalid')).toBe('true')

    input.value = 'x'
    input.dispatchEvent(new Event('input'))
    expect(document.querySelector('[role="alert"]')).toBeNull()
    expect(input.hasAttribute('aria-invalid')).toBe(false)
  })
})
