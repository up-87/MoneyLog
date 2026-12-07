import { mount } from '@vue/test-utils'
import ConfirmDialog from '@/components/common/ConfirmDialog.vue'

function mountDialog() {
  return mount(ConfirmDialog, {
    props: {
      title: 'Delete media entry?',
      description: 'Arrival will be permanently deleted.',
      confirmLabel: 'Delete permanently',
      cancelLabel: 'Cancel',
    },
    attachTo: document.body,
  })
}

describe('ConfirmDialog', () => {
  it('is an accessible modal and emits explicit confirmation', async () => {
    const wrapper = mountDialog()
    const dialog = wrapper.get('[role="dialog"]')

    expect(dialog.attributes('aria-modal')).toBe('true')
    expect(dialog.text()).toContain('Arrival')
    await wrapper.findAll('button')[1].trigger('click')
    expect(wrapper.emitted('confirm')).toHaveLength(1)
    wrapper.unmount()
  })

  it('cancels from Escape or the backdrop without using browser confirmation', async () => {
    const confirm = vi.spyOn(window, 'confirm')
    const wrapper = mountDialog()

    window.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }))
    expect(wrapper.emitted('cancel')).toHaveLength(1)
    await wrapper.get('.fixed').trigger('mousedown')
    expect(wrapper.emitted('cancel')).toHaveLength(2)
    expect(confirm).not.toHaveBeenCalled()
    wrapper.unmount()
    confirm.mockRestore()
  })

  it('forwards the slot, error and busy state to the shared dialog', () => {
    const wrapper = mount(ConfirmDialog, {
      props: { title: 'Title', description: 'Description', confirmLabel: 'Confirm', cancelLabel: 'Cancel', busy: true, error: 'Failed' },
      slots: { default: '<input aria-label="Reason">' },
    })
    expect(wrapper.get('input').attributes('aria-label')).toBe('Reason')
    expect(wrapper.text()).toContain('Failed')
    expect(wrapper.findAll('button').every(button => button.attributes('disabled') !== undefined)).toBe(true)
    wrapper.unmount()
  })
})
