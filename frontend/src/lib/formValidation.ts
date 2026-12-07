import { installFormValidation as installSharedValidation, validationMessage as sharedMessage } from '@up-87/loglib'
import { i18n } from '../i18n'

type Field = HTMLInputElement | HTMLSelectElement | HTMLTextAreaElement
const translate = (key: string, values?: Record<string, string | number>) => i18n.global.t(key, values ?? {})

export function validationMessage(field: Field): string {
  return sharedMessage(field, translate)
}

export function installFormValidation(doc: Document = document) {
  installSharedValidation(translate, doc)
}
